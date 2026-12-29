# 2.0.0 verification

Tests used the vendored TinyASR C API v10, the JNI adapter and the public Java API on Linux x86_64. No audio recordings or downloaded ASR packs are committed.

| Check | Observed result |
|---|---|
| Catalog | All 38 original compressed files passed byte-length and SHA-256 checks and loaded. All 94 distinct codes including dialect and script variants accepted silence. |
| Store | Import, cancellation, corrupted data rejection, cached reuse, delete, and HTTPS download of en-fa (30,111,631 bytes) passed. Offline mirror copied and verified all 38 packs. |
| Speech | On separate short synthesized English and Persian speech samples, TinyLID selected en and fa. Both file and simulated live input produced text, word times and live partial updates. Some Persian words were imperfect. |
| Long file | Over 30 seconds of repeated English speech fed in chunks. The final word extended past the previous 15-second cutoff. |
| Lifecycle | Invalid codes, invalid audio ranges, overlapping streams and use after close rejected. Repeat close safe. |
| Integration | Gradle 8.14.4 resolved the local Maven coordinate and matched the AAR byte for byte. Kotlin 2.0.21 compiled Example.kt against the packaged classes.jar and transcribed English through the host JNI build. |
| Packaging | Compared APK and AAR resources and native libraries. All three ABIs have 16 KiB ELF LOAD alignment and seven exported JNI methods. APK checked with zipalign and apksigner (v1, v2, v3). |

This is a compatibility and functional smoke test. Recognition accuracy across languages, physical microphone input, Android runtime behavior, memory use, latency and battery consumption still need device testing.

## Repeat on Linux

Use the build environment in the README plus g++, zlib headers and a host-only org.json jar (tested with 20250107). Android supplies its own org.json. Place en.pcm and fa.pcm clips next to the 38 packs. Use clean spoken English and Persian, 6–15 seconds each, mono 16 kHz signed PCM16 little-endian, without WAV headers. Speech checks are skipped if either file is absent.

```sh
JSON_JAR=/absolute/path/to/json.jar NETWORK_TEST=1 ./tests/host.sh /absolute/path/to/packs
python3 tests/check_package.py
```

## Device checklist

1. Install the demo, decline microphone access once, then grant it. Download en-fa or import it from a file.
2. In airplane mode, record separate English and Persian clips in automatic mode. Compare live and final text. Repeat short clips with a fixed language.
3. Try a recording longer than 30 seconds, stop, copy the result, and start another. Test background cancellation during recording.
4. Switch packs, relaunch offline, delete a pack and cancel a fresh download. Verify that the previous verified files survive a failed transfer.
