#!/usr/bin/env bash
# Local test build. Uses an ephemeral signing key. Uninstall any previous build first.
set -euo pipefail
cd "$(dirname "$0")"
bt=${BUILD_TOOLS:-"${ANDROID_HOME:-}/build-tools/35.0.0"}
sdk=${API_JAR:-"${ANDROID_HOME:-}/platforms/android-35/android.jar"}
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
mkdir -p "$temp/classes" "$temp/dex" "$temp/native"
unzip -q ZabanFlyASR.aar -d "$temp/lib"
cp -r "$temp/lib/jni" "$temp/native/lib"
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -proc:none -source 8 -target 8 -encoding UTF-8 -bootclasspath "$sdk:$bt/core-lambda-stubs.jar" -classpath "$temp/lib/classes.jar" -d "$temp/classes" demo/TestVoice.java
else
  javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$sdk:$bt/core-lambda-stubs.jar" -classpath "$temp/lib/classes.jar" -d "$temp/classes" demo/TestVoice.java
fi
(cd "$temp/classes" && zip -q -r ../demo.jar .)
java -cp "$bt/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 23 --lib "$sdk" --output "$temp/dex" "$temp/lib/classes.jar" "$temp/demo.jar"
"$bt/aapt2" link -I "$sdk" --manifest demo/AndroidManifest.xml -o "$temp/apk.zip"
(cd "$temp/dex" && zip -q "$temp/apk.zip" classes.dex)
mkdir -p "$temp/native/assets"
unzip -p "$temp/lib/classes.jar" 'META-INF/zabanfly-voice/NDK-NOTICE.txt' > "$temp/native/assets/NDK-NOTICE.txt"
cp NOTICE.txt "$temp/native/assets/"
(cd "$temp/native" && zip -q -r "$temp/apk.zip" lib assets)
"$bt/zipalign" -f -P 16 4 "$temp/apk.zip" "$temp/ready.apk"
keytool -genkeypair -keystore "$temp/local.p12" -alias local -keyalg RSA -keysize 2048 -storepass android -keypass android -validity 3650 -dname "CN=ZabanFly Voice Local Testing"
java -jar "$bt/lib/apksigner.jar" sign --ks "$temp/local.p12" --ks-pass pass:android --out ZabanFlyVoiceTest.apk "$temp/ready.apk"
java -jar "$bt/lib/apksigner.jar" verify --verbose ZabanFlyVoiceTest.apk
"$bt/aapt" dump badging ZabanFlyVoiceTest.apk | grep -E 'package:|Permission|permission|sdkVersion|targetSdk|launchable|native-code'
