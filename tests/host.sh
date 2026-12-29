#!/usr/bin/env bash
# Usage: JSON_JAR=/path/to/json.jar tests/host.sh /path/to/packs
set -euo pipefail
packs=$(realpath "${1:?Directory with the 38 catalogued language packs}")
cd "$(dirname "$0")/.."
: "${JSON_JAR:?Set JSON_JAR to an org.json jar for JVM testing only}"
tc="${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64"
target=x86_64-unknown-linux-gnu
dir="${ZF_TARGET_DIR:-$PWD/build/rust}/$target"
out=build/host
mkdir -p "$out/ir/zabanfly/voice/data"
cp "$tc/sysroot/usr/include/jni.h" "$out/"
cp vendor/tinyasr/models/*.gz "$out/ir/zabanfly/voice/data/"
CARGO_TARGET_DIR="$dir" cargo build --manifest-path vendor/tinyasr/Cargo.toml \
    --locked --offline --target "$target" --features c-api --release
g++ -std=c++17 -shared -fPIC -O3 -I"$out" -Ivendor/tinyasr/include src/bridge.cpp \
    "$dir/$target/release/libtinyasr.a" -lz -ldl -lm -lpthread -o "$out/libzfvoice.so"
compiler=(javac)
if [[ -n "${ECJ_JAR:-}" ]]; then compiler=(java -jar "$ECJ_JAR" -proc:none); fi
"${compiler[@]}" -source 8 -target 8 -encoding UTF-8 -cp "$JSON_JAR" -d "$out" \
   android/ir/zabanfly/voice/*.java tests/*.java
run=(java -Xcheck:jni -Djava.library.path="$out" -cp "$out:$JSON_JAR")
"${run[@]}" Check "$packs"
if [[ -s "$packs/en.pcm" && -s "$packs/fa.pcm" ]]; then
    "${run[@]}" Speech "$packs"
else
    echo 'Skipped speech checks (supply en.pcm and fa.pcm, mono PCM16LE 16 kHz)'
fi
if [[ "${NETWORK_TEST:-0}" == 1 ]]; then "${run[@]}" NetworkCheck en-fa; fi
