#!/usr/bin/env python3
"""Prepare a static HTTPS mirror from exactly the Android catalog. Requires Python 3.9+."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import tempfile
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'android/ir/zabanfly/voice/VoiceModels.java'


def catalog():
    source = JAVA.read_text(encoding='utf-8')
    rows = re.findall(r'add\("([a-zA-Z0-9_-]+)",\s*(\d+)L,\s*"([0-9a-f]{64})",([^;]+?)\);', source)
    if not rows or len(rows) != source.count('add("'):
        raise ValueError('Cannot read Android catalog')
    return {key: dict(file=key + '.tzf.gz', bytes=int(size), sha256=sha,
                      languages=re.findall(r'"([^"]+)"', codes))
            for key, size, sha, codes in rows}


def install(dest, item, local):
    final = dest / item['file']
    if final.exists() and final.stat().st_size == item['bytes']:
        if hashlib.sha256(final.read_bytes()).hexdigest() == item['sha256']:
            return
    if local is None:
        url = ('https://huggingface.co/TelegramMessenger/TinyASR/resolve/'
               '0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/' + item['file'])
        stream = urlopen(Request(url, headers={'Accept-Encoding': 'identity'}), timeout=120)
    else:
        stream = (local / item['file']).open('rb')
    h = hashlib.sha256()
    size = 0
    with stream, tempfile.TemporaryDirectory(dir=dest) as temp:
        tmp = Path(temp) / 'model.part'
        with tmp.open('wb') as out:
            while True:
                data = stream.read(65536)
                if not data:
                    break
                size += len(data)
                if size > item['bytes']:
                    raise ValueError('Oversized model')
                h.update(data)
                out.write(data)
        if size != item['bytes'] or h.hexdigest() != item['sha256']:
            raise ValueError('Invalid model ' + item['file'])
        os.replace(tmp, final)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path, help='Dedicated directory to publish')
    parser.add_argument('packs', nargs='+', help='Pack IDs, e.g. en-fa fr-de, or all')
    parser.add_argument('--from-dir', type=Path, help='Read from an existing offline collection')
    args = parser.parse_args()
    items = catalog()
    keys = list(items) if args.packs == ['all'] else list(dict.fromkeys(args.packs))
    if set(keys) - items.keys():
        parser.error('Unknown pack. Choose from ' + ', '.join(items))
    args.output.mkdir(parents=True, exist_ok=True)
    for key in keys:
        print(key, flush=True)
        install(args.output, items[key], args.from_dir)
    for name in ['NOTICE.txt', 'SILERO-LICENSE.txt']:
        shutil.copyfile(ROOT / name, args.output / name)
    shutil.copyfile(ROOT / 'vendor/tinyasr/LICENSE', args.output / 'Apache-2.0.txt')
    data = json.dumps({k: items[k] for k in keys}, ensure_ascii=False, indent=2)
    (args.output / 'catalog.json').write_text(data + '\n', encoding='utf-8')


if __name__ == '__main__':
    main()
