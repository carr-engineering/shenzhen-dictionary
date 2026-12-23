"""Check actual app publications: the stroke pack everywhere, the JVM archive and the web shards with their
HTTP sidecars. Requires Node.js and numpy (uv run --no-project --python 3.14 --with numpy==2.5.5 python ...)."""
import argparse
import csv
import gzip
import hashlib
import json
from pathlib import Path
import struct
import subprocess
import sys
import zipfile

import build


def brotli(blobs):
    # One Node invocation for all shards. Each reference digest is checked below.
    script = """
    const b = require('fs').readFileSync(0), z = require('zlib')
    for (let pos = 0; pos < b.length;) {
        const size = b.readUInt32LE(pos)
        pos += 4
        process.stdout.write(z.brotliDecompressSync(b.subarray(pos, pos + size)))
        pos += size
    }
    """
    data = b''.join(struct.pack('<I', len(b)) + b for b in blobs)
    return subprocess.check_output(['node', '-e', script], input=data)


def read_packages(repo, version, codec, records):
    stem = 'shenzhen-hanzi-animator-bundled-data'
    drawn = build.web_records(codec)
    records = build.with_new(records, drawn)
    source = hashlib.sha256(codec.canonical(records)).hexdigest()
    index = ''.join(sorted(records))
    native = codec.archive(records)
    codec.verify(native, records)
    drawn_source = hashlib.sha256(codec.canonical(drawn)).hexdigest()
    shards = [{} for _ in range(build.WEB_SHARDS)]
    for c, row in drawn.items():
        shards[ord(c) % len(shards)][c] = row
    web = [codec.archive(s) for s in shards]
    pack = build.read_pack(codec, len(records))
    for suffix, ending, kind in [('-jvm', '.jar', 'gzip'), ('-android', '.aar', 'pack'),
                                 ('', '-ios-data.zip', 'pack'), ('', '-web-data.zip', 'http'),
                                 ('-wasm-js', '.klib', 'http')]:
        name = stem + suffix
        path = repo / name / version / (name + '-' + version + ending)
        prefix = 'assets/strokes/' if ending == '.aar' else 'strokes/'
        expected = web if kind == 'http' else [native]
        with zipfile.ZipFile(path) as z:
            manifest = json.loads(z.read(prefix + 'manifest.json'))
            if z.read(prefix + build.PACK) != pack:
                raise ValueError(f'{path}: stale {build.PACK}')
            if kind == 'pack':
                if manifest != build.pack_manifest(pack) or any(n.endswith('.hzb') for n in z.namelist()):
                    raise ValueError(f'{path}: stale manifest or a leftover archive')
                print(path.name, len(records), 'verified', flush=True)
                continue
            if (manifest['sourceSha256'] != (drawn_source if kind == 'http' else source) or manifest['characterCount'] != len(records)
                    or manifest['codec'] != kind or manifest['shardCount'] != len(expected)
                    or z.read(prefix + 'index.txt').decode() != index):
                raise ValueError(f'{path}: stale manifest or character index')
            compressed = []
            for i, (ref, item) in enumerate(zip(expected, manifest['resources'], strict=True)):
                key = prefix + item['key']
                raw = z.read(key)
                if (item['key'] != (f'{i}.hzb' if kind == 'http' else 'all.hzb')
                        or hashlib.sha256(ref).hexdigest() != item['sha256']
                        or len(raw) != item['encodedBytes'] or len(ref) != item['decodedBytes']):
                    raise ValueError(f'{path}: mismatched manifest for {key}')
                if kind == 'http':
                    if raw != ref:
                        raise ValueError(f'{path}: wrong data in {key}')
                    raw = z.read(key + '.gz')
                    compressed.append(z.read(key + '.br'))
                if gzip.decompress(raw) != ref:
                    raise ValueError(f'{path}: wrong gzip data in {key}')
            if compressed and brotli(compressed) != b''.join(expected):
                raise ValueError(f'{path}: incorrect Brotli data')
        print(path.name, len(records), len(expected), 'verified', flush=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repo', type=Path, default=build.ROOT / 'app/local-maven/engineering/carr')
    parser.add_argument('--version', default='0.1.0')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    args = parser.parse_args()
    sys.path.insert(0, str(args.animator.resolve() / 'tools'))
    import generate_stroke_data as codec
    rows = build.load_corpus(codec)
    with (build.HERE / 'characters.tsv').open(encoding='utf-8') as f:
        rows.update(build.generate(codec, rows, csv.DictReader(f, delimiter='\t')))
    approved = build.component_data.apply_expansion(build.release.read(codec, rows))
    build.apply_reviews(codec, rows, approved)
    rows.update(approved)
    read_packages(args.repo, args.version, codec, rows)
