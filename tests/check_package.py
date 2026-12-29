"""Check the Android release layout, resources and ABI alignment using only Python 3."""
from io import BytesIO
from pathlib import Path
from zipfile import ZipFile
import os
import subprocess

ROOT = Path(__file__).resolve().parents[1]
reader = (Path(os.environ['ANDROID_NDK_HOME']) / 'toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf')
with ZipFile(ROOT / 'ZabanFlyASR.aar') as aar, ZipFile(ROOT / 'ZabanFlyASR-2.0.0.apk') as apk:
    assert 'classes.dex' in apk.namelist()
    assert not any(x.endswith('.tzf.gz') for x in apk.namelist())
    with ZipFile(BytesIO(aar.read('classes.jar'))) as jar:
        for name in ['tinylid.bin.gz', 'silero_vad.onnx.gz', 'tinypar.tpar.gz']:
            entry = 'ir/zabanfly/voice/data/' + name
            assert jar.read(entry) == apk.read(entry) == (ROOT / 'vendor/tinyasr/models' / name).read_bytes()
    for name in ['Apache-2.0.txt', 'NDK-NOTICE.txt', 'NOTICE.txt', 'Rust-library.html', 'SILERO-LICENSE.txt']:
        entry = 'assets/zabanfly-asr/' + name
        assert aar.read(entry) == apk.read(entry)
    for abi in ['arm64-v8a', 'armeabi-v7a', 'x86_64']:
        entry = abi + '/libzfvoice.so'
        data = aar.read('jni/' + entry)
        assert data == apk.read('lib/' + entry)
        elf = subprocess.check_output([reader, '-lW', '--dyn-syms', '-'], input=data).decode()
        segments = [line.split()[-1] for line in elf.splitlines() if line.strip().startswith('LOAD ')]
        assert segments and all(int(size, 16) >= 16384 for size in segments)
        assert elf.count('Java_ir_zabanfly_voice_OfflineVoice_') == 7
        print('PASS', abi, '16 KiB ELF layout, JNI bindings and matching packaged code')
