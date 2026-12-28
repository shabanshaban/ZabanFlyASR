#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Point ANDROID_NDK_HOME at Android NDK r28c}"
tc="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
out="$(mktemp -d)"
trap 'rm -rf -- "$out"' EXIT
mkdir -p "$out/classes" "$out/package"
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -proc:none -source 8 -target 8 -d "$out/classes" -encoding UTF-8 android/ir/zabanfly/voice/*.java
else
  javac --release 8 -d "$out/classes" -encoding UTF-8 android/ir/zabanfly/voice/*.java
fi
cp android/AndroidManifest.xml android/proguard.txt "$out/package/"
touch "$out/package/R.txt"
mkdir -p "$out/classes/META-INF/zabanfly-voice"
cp "$tc/NOTICE" "$out/classes/META-INF/zabanfly-voice/NDK-NOTICE.txt"
if test -f NOTICE.txt; then cp NOTICE.txt "$out/classes/META-INF/zabanfly-voice/"; fi
(cd "$out/classes" && zip -q -r ../package/classes.jar .)
build_abi() {
    local abi="$1" platform="$2"
    mkdir -p "$out/package/jni/$abi"
    "$tc/bin/clang++" --target="${platform}21" -std=c++17 -O3 -ffast-math -fPIC -shared -static-libstdc++ \
        -fvisibility=hidden -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -Wl,-z,relro,-z,now \
        -Wl,-soname,libzfvoice.so -Wl,--no-undefined -Wl,--gc-sections -s \
        src/voice.cpp src/bridge.cpp -lz -o "$out/package/jni/$abi/libzfvoice.so"
    echo "Built $abi"
}
build_abi arm64-v8a aarch64-linux-android & arm=$!
build_abi x86_64 x86_64-linux-android & x64=$!
build_abi armeabi-v7a armv7a-linux-androideabi & arm32=$!
wait "$arm"; wait "$x64"; wait "$arm32"
(cd "$out/package" && zip -q -9 -r ../ZabanFlyASR.aar .)
cp "$out/ZabanFlyASR.aar" ZabanFlyASR.aar
