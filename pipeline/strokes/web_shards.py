#!/usr/bin/env python3
"""The strokes of the site's word pages and practice sheets, drawn from the stroke library's own file.

    uv run --no-project --python 3.14 --with numpy==2.5.5 python pipeline/strokes/web_shards.py LIBRARY OUT

LIBRARY is a checkout of github.com/carr-engineering/shenzhen-strokes at the release the app uses. OUT gets 4,096 HZB1 files
(`<code point % 4096>.hzb`), so a word page loads about 7 KB per character instead of the whole pack. They hold the drawings
and part groups of the app. A few minutes. Run by app/tools/stage-strokes.sh.
"""
import argparse
from pathlib import Path
import shutil
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PACK = 'strokes.hzp'
# site.js and practice_sheet.py use the same number.
WEB_SHARDS = 4096


def shown_parts(glyph):
    """(labels, part of each stroke), grouped as the app's Parts section does (byShownParts in StrokeData.kt)."""
    split = {}
    for leaf, child in zip(glyph['leafOf'], glyph['childOf']):
        split.setdefault(leaf, set()).add(child)
    mixed = {child for owners in split.values() if len(owners) > 1 for child in owners}
    whole = {i for i, label in enumerate(glyph['children'])
             if i not in mixed and len(label) == 1 and label not in '？?'}
    slots, labels, owner = {}, [], []
    for leaf, child in zip(glyph['leafOf'], glyph['childOf']):
        key = (True, child) if child in whole else (False, leaf)
        if key not in slots:
            slots[key] = len(labels)
            labels.append(glyph['children'][child] if child in whole else glyph['leaves'][leaf])
        owner.append(slots[key])
    return labels, owner


def counts():
    """{character: strokes} of the parts table the dictionary data is built from."""
    rows = (HERE / 'parts.tsv').read_text('utf-8').splitlines()
    return {line.split('\t')[0]: int(line.split('\t')[1]) for line in rows if not line.startswith('#')}


def check(records, table):
    """The drawings and the dictionary's own stroke counts come from the same table."""
    wrong = sorted(set(table) ^ set(records)) + [ch for ch in table if ch in records and len(records[ch]['strokes']) != table[ch]]
    if wrong:
        raise SystemExit(f'{PACK} does not match parts.tsv: {"".join(wrong[:20])}: export the table from the same library release')


def records(library):
    sys.path.insert(0, str(library / 'strokes/tools/strokepack'))
    import unpack
    out = {}
    # Fewer points than the app draws: an edge moves by under 2 of 1,024 units.
    for ch, glyph in unpack.glyphs(library / 'strokes' / PACK, slack=1.5).items():
        labels, owner = shown_parts(glyph)
        out[ch] = dict(strokes=glyph['strokes'], medians=glyph['medians'], radStrokes=glyph['radStrokes'],
                       components=labels, strokeComponents=owner)
    return out


def write(codec, drawn, out):
    shards = [{} for _ in range(WEB_SHARDS)]
    for ch, row in drawn.items():
        shards[ord(ch) % WEB_SHARDS][ch] = row
    fresh = out.with_name(out.name + '.new')
    shutil.rmtree(fresh, ignore_errors=True)
    fresh.mkdir(parents=True)
    size = 0
    for i, shard in enumerate(shards):
        raw = codec.archive(shard)
        codec.verify(raw, shard)
        size += len(raw)
        (fresh / f'{i}.hzb').write_bytes(raw)
    shutil.rmtree(out, ignore_errors=True)
    fresh.rename(out)
    print(f'{len(drawn):,} characters in {WEB_SHARDS:,} files, {size / 1e6:.1f} MB: {out}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('library', type=Path)
    parser.add_argument('out', type=Path)
    args = parser.parse_args()
    args.library = args.library.resolve()
    sys.path.insert(0, str(args.library / 'strokes/tools'))
    import generate_stroke_data
    drawn = records(args.library)
    check(drawn, counts())
    write(generate_stroke_data, drawn, args.out)
