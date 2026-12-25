"""Build a local, paged review tool. No web service is required."""

import argparse
import gzip
import json
import shutil
from pathlib import Path

from quality import skeleton_line
from references import HERE, build, load_shapes


def load(file):
    with gzip.open(file, 'rb') as stream:
        return json.load(stream)


def pages(folder, sources, animator):
    data = load(folder / 'drafts.json.gz')
    logs = load(folder / 'ledger.json.gz')
    shapes = load_shapes(sources, set(data))
    release = HERE / 'released.json.gz'
    payload = load(release) if release.exists() else {'records': {}, 'evidence': {}}
    released = payload['records']

    directory = folder / 'pages'
    directory.mkdir(exist_ok=True)
    groups = {}
    index = []
    src = animator / 'kotlin/bundled-data/src/commonMain/resources/licenses'
    for license_file in src.glob('*.txt'):
        shutil.copy(license_file, folder)
    for filename in ('NOTICE.txt', 'GlyphWiki-LICENSE.txt', 'AnimCJK-COPYING.txt'):
        shutil.copy(HERE / filename, folder)
    for i, ch in enumerate(sorted(data)):
        row = logs[ch]
        proof = payload['evidence'].get(ch, {})
        if proof.get('display') and released.get(ch) == data[ch]:
            row['variant_note'] = proof['display']
            row['flags'] = []
        if proof.get('confirmed') and released.get(ch) == data[ch]:
            row['fine_checked'] = proof['confirmed']
            row['errors'] = []
            row['flags'] = [f for f in row['flags'] if f != 'order']
        if proof.get('regional') and released.get(ch) == data[ch]:
            row['variant_note'] = proof['review']
            row['flags'] = [f for f in row['flags'] if f != 'regional']
        if proof.get('trajectory') and released.get(ch) == data[ch]:
            row['variant_note'] = proof['review']
            row['flags'] = [f for f in row['flags'] if f != 'skeleton']
        if proof.get('paired') and released.get(ch) == data[ch]:
            row['variant_note'] = proof['review']
            row['flags'] = []
            row['errors'] = []
        if proof.get('policy'):
            row['policy'] = proof['policy']
        key = row['method'] if row['method'].startswith('u') else row['skeleton']
        ref = shapes.read(key)
        page = i // 64
        item = [ch, page, row['flags'], row['method'], row['sha256'], released.get(ch) == data[ch]]
        index.append(item)
        lines = [
            [[round(x * 5.12), 900 - round(y * 5.12)] for x, y in skeleton_line(seg)] for seg in ref
        ]
        groups.setdefault(page, {})[ch] = [data[ch], row, lines]
    for num, entries in groups.items():
        payload = json.dumps(entries, separators=(',', ':'), ensure_ascii=False)
        (directory / f'{num}.js').write_text(
            '// 2026-12-17 Shenzhen Dictionary. Refitted and recombined glyphs. See ../NOTICE.txt\n'
            + f'pages[{num}]={payload};\n',
            encoding='utf-8',
        )
    html = (HERE / 'review.html').read_text(encoding='utf-8')
    payload = json.dumps(index, separators=(',', ':'), ensure_ascii=False).replace('<', r'\u003c')
    (folder / 'review.html').write_text(html.replace('/*INDEX*/', payload), encoding='utf-8')
    print(len(index), 'entries in', len(groups), 'pages')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    args = parser.parse_args()
    pages(args.folder, args.sources, args.animator)
