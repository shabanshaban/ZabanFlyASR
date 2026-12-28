# Verification for 1.0.0

- Matched the compressed size and SHA-256 of all 38 ASR packs to the TelegramMessenger/TinyASR catalog at revision `7a22af6ecb5b28aab96afb92be6b528b079a4d7d`.
- Opened every pack with the Java API and desktop JNI build using `-Xcheck:jni`. Verified all 94 distinct language and variant codes were accepted for silence. Executed the encoder and decoder on a synthetic test signal with the last code in each pack. This verifies execution only.
- Checked rejected languages, short clips, closed sessions, corrupted input, import cancellation, offline reuse and removal. Ran the Java downloader for `en-fa` and verified all 30,111,631 bytes against the expected SHA-256.
- Ran speech samples through the native desktop build in English, Persian, Russian, Spanish, French, German, Turkish, Arabic, Mandarin, Dutch, Vietnamese and Hungarian. The two Persian packs both returned a transcript. Sample audio came from Flite and the public [Piper samples](https://huggingface.co/rhasspy/piper-voices). No audio is included.
- These are smoke tests. Outputs included recognition errors. There is no measured word error rate, parity guarantee with another app, or device-specific performance claim.
- Built and verified the test APK with Android Build Tools 35.0.0. Checked JNI exports, 16 KiB ELF load alignment and matching AAR/APK native libraries for all three ABIs. The UI, microphone, system file picker and Android network flow still require on-device testing.

## Desktop checks

Build an executable with a C++17 compiler and zlib. Supply your own pack and mono 16 kHz signed 16-bit little-endian raw PCM.

```bash
g++ -std=c++17 -O3 -ffast-math -Isrc src/voice.cpp tests/cli.cpp -lz -o /tmp/zf-voice
/tmp/zf-voice /path/en-fa.tzf.gz fa /path/recording.pcm
```

With a full Linux JDK and its JAVA_HOME set, run the catalog tests from the project root. Supply the catalog files in a directory under their original names. NetworkCheck is an optional live download.

```bash
mkdir -p build/check
g++ -std=c++17 -O3 -ffast-math -fPIC -shared -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" src/voice.cpp src/bridge.cpp -lz -o build/check/libzfvoice.so
javac --release 8 -encoding UTF-8 -d build/check android/ir/zabanfly/voice/*.java tests/*.java
java -Xcheck:jni -Djava.library.path=build/check -cp build/check Check /path/to/models
java -cp build/check NetworkCheck en-fa
```
