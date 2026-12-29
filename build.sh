#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Point ANDROID_NDK_HOME at Android NDK r28c}"
tc="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
sdk=${API_JAR:-"${ANDROID_HOME:-}/platforms/android-36/android.jar"}
bt=${BUILD_TOOLS:-"${ANDROID_HOME:-}/build-tools/35.0.0"}
out="$(mktemp -d)"
trap 'rm -rf -- "$out"' EXIT
mkdir -p "$out/classes/ir/zabanfly/voice/data" "$out/package"
compiler=(javac)
if [[ -n "${ECJ_JAR:-}" ]]; then compiler=(java -jar "$ECJ_JAR" -proc:none); fi
"${compiler[@]}" -source 8 -target 8 -bootclasspath "$sdk:$bt/core-lambda-stubs.jar" \
    -d "$out/classes" -encoding UTF-8 android/ir/zabanfly/voice/*.java
cp android/AndroidManifest.xml android/proguard.txt "$out/package/"
touch "$out/package/R.txt"
notices="$out/package/assets/zabanfly-asr"
mkdir -p "$notices"
cp "$tc/NOTICE" "$notices/NDK-NOTICE.txt"
cp NOTICE.txt SILERO-LICENSE.txt "$notices/"
cp vendor/tinyasr/LICENSE "$notices/Apache-2.0.txt"
cp "$(rustc --print sysroot)/share/doc/rust/COPYRIGHT-library.html" "$notices/Rust-library.html"
cp vendor/tinyasr/models/*.gz "$out/classes/ir/zabanfly/voice/data/"
(cd "$out/classes" && zip -q -r ../package/classes.jar .)
build_abi() (
    local abi="$1" platform="$2" target="$3"
    local dir="${ZF_TARGET_DIR:-$PWD/build/rust}/$target"
    mkdir -p "$out/package/jni/$abi"
    if [[ "$abi" == armeabi-v7a ]]; then export RUSTFLAGS="-C target-feature=+neon"; fi
    CARGO_TARGET_DIR="$dir" cargo build --manifest-path vendor/tinyasr/Cargo.toml \
        --locked --offline --target "$target" --features c-api --release
    "$tc/bin/clang++" --target="${platform}21" -std=c++17 -O3 -fPIC -shared -static-libstdc++ \
        -fvisibility=hidden -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -Wl,-z,relro,-z,now \
        -Wl,-soname,libzfvoice.so -Wl,--no-undefined -Wl,--gc-sections -s \
        -Ivendor/tinyasr/include src/bridge.cpp "$dir/$target/release/libtinyasr.a" \
        -lz -landroid -llog -ldl -lm -latomic -o "$out/package/jni/$abi/libzfvoice.so"
    echo "Built $abi"
)
build_abi arm64-v8a aarch64-linux-android aarch64-linux-android & arm=$!
build_abi x86_64 x86_64-linux-android x86_64-linux-android & x64=$!
build_abi armeabi-v7a armv7a-linux-androideabi armv7-linux-androideabi & arm32=$!
result=0
for id in "$arm" "$x64" "$arm32"; do wait "$id" || result=1; done
if ((result)); then exit 1; fi
(cd "$out/package" && zip -q -9 -r ../ZabanFlyASR.aar .)
cp "$out/ZabanFlyASR.aar" ZabanFlyASR.aar
