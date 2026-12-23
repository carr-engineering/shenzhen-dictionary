#!/usr/bin/env python3
"""Compose additional Hanzi from the app's pinned animator corpus."""
import argparse
import csv
import gzip
import hashlib
import json
from pathlib import Path
import shutil
import sys
import zlib

if __package__:
    from . import component_data, joins, refit
    from .expansion import release
else:
    import component_data
    import joins
    import refit
    from expansion import release

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
ANIMATOR = ROOT.parent / 'shenzhen_hanzi_animator_kmp'


def indices(selection, count):
    if not selection:
        return list(range(count))
    result = []
    for item in selection.split(','):
        limits = [int(i) for i in item.split('-')]
        if len(limits) > 2 or not 1 <= limits[0] <= limits[-1] <= count:
            raise ValueError(f'invalid stroke range {item} for {count} strokes')
        result.extend(range(limits[0] - 1, limits[-1]))
    if len(set(result)) != len(result):
        raise ValueError('duplicate stroke in selection')
    return result


def transform(codec, donor, selection, bounds):
    """Fit the same points in both layers. Boxes use screen coordinates (y down)."""
    ids = indices(selection, len(donor['strokes']))
    paths = [codec.parse_path(donor['strokes'][i]) for i in ids]
    medians = [donor['medians'][i] for i in ids]
    if not bounds:
        return [donor['strokes'][i] for i in ids], medians
    box = list(map(int, bounds.split(',')))
    if len(box) not in (2, 4):
        raise ValueError('expected left,right[,top,bottom]')
    axes = []
    for axis in (0, 1):
        values = [n for path in paths for _, coords in path for n in coords[axis::2]]
        low, high = min(values), max(values)
        if axis == 1 and len(box) == 2:
            axes.append((1, 0))
            continue
        start, end = box[:2] if axis == 0 else (900 - box[3], 900 - box[2])
        if start >= end or low == high:
            raise ValueError('empty bounds')
        scale = (end - start) / (high - low)
        axes.append((scale, start - low * scale))

    def fit(coords):
        return [round(x * axes[i % 2][0] + axes[i % 2][1]) for i, x in enumerate(coords)]

    outlines = [' '.join(' '.join([cmd, *map(str, fit(coords))]) for cmd, coords in path)
                for path in paths]
    return outlines, [[fit(point) for point in line] for line in medians]


def compose(codec, corpus, recipe):
    entry = dict(strokes=[], medians=[], radStrokes=[], components=[], strokeComponents=[])
    pieces = recipe.split()
    if recipe.count('*') > 1:
        raise ValueError('mark one radical')
    for index, piece in enumerate(pieces):
        label, spec = piece.removeprefix('*').split(':')
        paths, medians = [], []
        for donor in spec.split('+'):
            source, _, bounds = donor.partition('@')
            outlines, lines = transform(codec, corpus[source[0]], source[1:], bounds)
            paths.extend(outlines)
            medians.extend(lines)
        if piece.startswith('*') or ('*' not in recipe and index == 0):
            start = len(entry['strokes'])
            entry['radStrokes'].extend(range(start, start + len(paths)))
        entry['components'].append(label)
        entry['strokeComponents'].extend([index] * len(paths))
        entry['strokes'].extend(paths)
        entry['medians'].extend(medians)
    return entry


# Reviewed corrections applied after replaying the frozen source layers. Only geometry
# and medians come from the donors. Component order follows the target's stroke order.
REDRAW = {
    '㐁': '一:一@88,936,107,198 口:囚1-2@158,865,284,916 人:内3-4@296,730,151,742 底:囚5@216,795,800,875',
    '㐡': '九:㐡1-2@54,961,83,939 而:耎1-6@445,932,80,503 大:耎7-9@438,916,478,764',
    '㑙': '亻:作1-2@46,342,72,960 耳:耳1@357,924,116,210+耻2-6@316,693,139,940 乚:孔4@755,989,218,892',
    '㑨': '亻:作1-2@42,344,80,959 口:口@405,883,102,420 矢:矢@310,973,433,952',
    '㑴': '亻:作1-2@49,370,78,960 帚:㑴3-10@319,963,65,525 又:㑴11-12@325,929,535,943',
    '㑹': '𠆢:會1-2 一:會3@397,612,247,303 由:由1-2@229,788,384,634+由3@338,689,470,525+由4@452,542,329,582+由5@302,713,545,603 日:會10-13@309,727,654,968',
    '㔺': '十:十@212,815,56,456 一:世1@69,957,475,606 丨:世3@660,749,333,784 乚:也3@206,927,343,945',
}


# The entire right-hand shape is shared. Fit it once as a unit so the diagonal
# and rising hook retain their contact. Keep the source stroke labels and slots.
TRAVEL = {'㢳': '弦1-3@74,390,128,923', '㭚': '相1-4@43,396,90,959'}
ORIGINAL_EDITS = REDRAW.keys() | TRAVEL.keys() | joins.CONTACTS.keys()


REFITS = json.loads(refit.PLAN.read_text(encoding='utf-8'))
REFRESHED = ORIGINAL_EDITS | REFITS.keys()


def apply_reviews(codec, corpus, approved, *, refined=True):
    donors = corpus | approved
    for ch, recipe in REDRAW.items():
        orig = approved[ch]
        row = compose(codec, donors, recipe)
        if len(row['strokes']) != len(orig['strokes']):
            raise ValueError('Reviewed stroke count changed: ' + ch)
        # The final horizontal closes the enclosure in 㐁.
        if ch == '㐁':
            row['components'].pop()
            row['strokeComponents'][-1] = 1
        row['radStrokes'] = orig['radStrokes']
        component_data.validate(ch, row)
        approved[ch] = row
    for ch, left in TRAVEL.items():
        orig = approved[ch]
        if orig['components'][1:] != ['𠂉', '㇒', '𠄌', '㇒', '乀']:
            raise ValueError('Recheck travel component in ' + ch)
        fitted = compose(codec, corpus, f'L:{left} R:旅5-10@433,956,79,911')
        approved[ch] = dict(orig, strokes=fitted['strokes'], medians=fitted['medians'])
        component_data.validate(ch, approved[ch])
    for ch, pair in joins.CONTACTS.items():
        approved[ch] = joins.repair(codec, approved[ch], pair)
        component_data.validate(ch, approved[ch])
    if refined:
        for ch, plan in REFITS.items():
            approved[ch] = refit.replay(codec, transform, corpus, approved[ch], plan)
            component_data.validate(ch, approved[ch])
    approved['亐'].update(components=['二', '㇉'], strokeComponents=[0, 0, 1], radStrokes=[0, 1])
    approved['勗'].update(radStrokes=[9, 10])
    for ch in '亐勗':
        component_data.validate(ch, approved[ch])


def correct_playback(row):
    # AnimCJK Hant matched by physical medians. Finish 虫 and restore 馬's
    # first three strokes. Remap every field through the same permutation.
    order = [0, 1, 2, 3, 4, 12, 7, 6, 8, 9, 10, 11, 5, 13, 14, 15]
    if sorted(order) != list(range(len(row['strokes']))) or row['radStrokes'] != [0, 1, 2, 3, 4, 12]:
        raise ValueError('Recheck 螞 playback order')
    for field in ('strokes', 'medians', 'strokeComponents'):
        row[field] = [row[field][i] for i in order]
    row['radStrokes'] = [j for j, i in enumerate(order) if i in row['radStrokes']]
    component_data.validate('螞', row)


def generate(codec, corpus, rows):
    result = {}
    for row in rows:
        ch, order, recipe = row['hanzi'], row['order'], row['parts']
        if ch in result or set(order) - set('12345'):
            raise ValueError(f'{ch}: duplicate character or invalid stroke code')
        if recipe == '-':
            entry = corpus[ch]
        else:
            if ch in corpus:
                raise ValueError(f'{ch}: already bundled, review instead of replacing')
            entry = compose(codec, corpus, recipe)
        if len(entry['strokes']) != len(order):
            raise ValueError(f'{ch}: expected {len(order)} strokes, got {len(entry["strokes"])}')
        for i, (kind, points) in enumerate(zip(order, entry['medians']), 1):
            if len(set(map(tuple, points))) < 2:
                raise ValueError(f'{ch}: missing drawing direction')
            dx = points[-1][0] - points[0][0]
            dy = points[0][1] - points[-1][1]
            # Straight strokes are unambiguous. Dots can fall either way and
            # turns need visual review, so don't infer their shape from endpoints.
            if ((kind == '1' and dx <= abs(dy)) or (kind == '2' and dy <= abs(dx))
                    or (kind == '3' and dx >= 0)):
                raise ValueError(f'{ch}: median direction disagrees with stroke {i} ({kind})')
        result[ch] = entry
    codec.validate(result, expected_count=None)
    codec.verify(codec.archive(result), result)
    return result


def load_corpus(codec):
    raw = gzip.decompress(codec.SOURCE.read_bytes())
    digest = hashlib.sha256(raw).hexdigest()
    if digest != json.loads(codec.SOURCE_MANIFEST.read_text())['sha256']:
        raise ValueError('animator source checksum mismatch')
    corpus = json.loads(raw)
    if len(corpus) != codec.EXPECTED_CHAR_COUNT:
        raise ValueError('unexpected corpus size')
    # Keep the app independent of uncommitted animator changes and optional codec APIs.
    component_data.apply_base(corpus, digest)
    correct_playback(corpus['螞'])
    return corpus


PACK = 'strokes.hzp'
# Small files, so a word page loads about 7 KB per character. site.js and practice_sheet.py use the same number.
WEB_SHARDS = 4096


def read_pack(codec, expected):
    """The app's stroke file, built by the animator's tools/strokepack/pack.py (see FORMAT.md there)."""
    path = codec.ROOT / 'tools/fixtures' / PACK
    if not path.is_file():
        raise SystemExit(f'{path} is missing: this animator checkout has no stroke pack')
    data = path.read_bytes()
    if data[:4] != b'HZP1' or zlib.crc32(data[:-4]) != int.from_bytes(data[-4:], 'big'):
        raise SystemExit(f'{path} is damaged')
    if pack_count(data) != expected:
        raise SystemExit(f'{path} has {pack_count(data)} characters, the dictionary draws {expected}: repack it')
    return data


def pack_count(data):
    count = shift = 0
    for byte in data[4:]:
        count |= (byte & 127) << shift
        shift += 7
        if byte < 128:
            return count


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


def web_records(codec):
    """The pack's drawings as HZB1 records, for the site's word pages and practice sheets. Needs numpy."""
    folder = str(codec.ROOT / 'tools/strokepack')
    if folder not in sys.path:
        sys.path.insert(0, folder)
    import unpack
    records = {}
    # Fewer points than the app draws: an edge moves by under 2 of 1,024 units.
    for ch, glyph in unpack.glyphs(codec.ROOT / 'tools/fixtures' / PACK, slack=1.5).items():
        labels, owner = shown_parts(glyph)
        records[ch] = dict(strokes=glyph['strokes'], medians=glyph['medians'], radStrokes=glyph['radStrokes'],
                           components=labels, strokeComponents=owner)
    table = {line.split('\t')[0]: int(line.split('\t')[1]) for line in (HERE / 'parts.tsv').read_text('utf-8').splitlines()
             if not line.startswith('#')}
    wrong = sorted(set(table) ^ set(records)) + [ch for ch in table if ch in records and len(records[ch]['strokes']) != table[ch]]
    if wrong:
        raise SystemExit(f'{PACK} does not match parts.tsv: {"".join(wrong[:20])}: repack it and export the table')
    return records


def with_new(records, drawn):
    """The source records, and the pack's own drawing of every character that has no source record."""
    return records | {ch: row for ch, row in drawn.items() if ch not in records}


def pack_manifest(data):
    return dict(format='HZP1', characterCount=pack_count(data), bytes=len(data),
                sha256=hashlib.sha256(data).hexdigest())


def stage_module(codec, records, destination):
    """Only the temporary data module is published. Leave the animator checkout intact."""
    module = codec.ROOT / 'bundled-data'
    shutil.copytree(module / 'src', destination / 'src', ignore=shutil.ignore_patterns('strokes'))
    shutil.copyfile(module / 'build.gradle.kts', destination / 'build.gradle.kts')
    licenses = destination / 'src/commonMain/resources/licenses'
    shutil.copyfile(HERE / 'MODIFICATIONS.txt', licenses / 'Cantonese-strokes.txt')
    release.notices(licenses)
    drawn = web_records(codec)
    records = with_new(records, drawn)
    # The JVM archive only serves this repository's own checks: it holds the source drawings. The site's
    # pages read the web shards, made from the pack so that they show the same drawings as the app.
    for profile, rows, count, compression in [('jvmMain', records, 1, 'gzip'),
                                              ('webMain', drawn, WEB_SHARDS, 'http')]:
        digest = hashlib.sha256(codec.canonical(rows)).hexdigest()
        codec.write_profile(destination / 'src', rows, profile, count, compression, digest)
        print(f'{profile}: verified {len(rows)} records', flush=True)
    pack = read_pack(codec, len(records))
    for profile in ('androidMain', 'iosMain', 'jvmMain', 'webMain'):
        folder = destination / 'src' / profile / 'resources/strokes'
        folder.mkdir(parents=True, exist_ok=True)
        (folder / PACK).write_bytes(pack)
        if not (folder / 'manifest.json').exists():
            (folder / 'manifest.json').write_text(json.dumps(pack_manifest(pack), indent=2) + '\n')
    print(f'{PACK}: {len(pack):,} bytes, {len(records)} characters', flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--animator', type=Path, default=ANIMATOR)
    parser.add_argument('--output', type=Path, default=ROOT / 'pipeline/out/strokes')
    parser.add_argument('--suggest', metavar='HANZI', help='find candidate donors using local decomposition data')
    parser.add_argument('--missing', action='store_true', help='rank the next ten uncovered characters')
    parser.add_argument('--rime', type=Path, help='verify source line numbers and stroke codes')
    parser.add_argument('--stage-module', type=Path, help='fresh temporary module for publish-animator.sh')
    args = parser.parse_args()
    sys.path.insert(0, str(args.animator.resolve() / 'tools'))
    import generate_stroke_data as codec

    corpus = load_corpus(codec)
    if args.suggest:
        from review import suggest
        for ch in args.suggest:
            suggest(corpus, ch, args.rime)
        return
    with (HERE / 'characters.tsv').open(encoding='utf-8') as f:
        rows = list(csv.DictReader(f, delimiter='\t'))
    approved = release.read(codec, corpus | {row['hanzi']: None for row in rows})
    component_data.apply_expansion(approved)
    apply_reviews(codec, corpus, approved)
    if args.missing:
        from review import rank
        covered = set(corpus) | set(approved) | {r['hanzi'] for r in rows}
        for ch, count in [(ch, n) for ch, n in rank() if ch not in covered][:10]:
            print(ch, count, sep='\t')
        return
    if args.rime:
        lines = args.rime.read_text(encoding='utf-8').splitlines()
        for row in rows:
            code = row['order'].translate(str.maketrans('12345', 'hspnz'))
            if lines[int(row['line']) - 1].split()[:2] != [row['hanzi'], code]:
                raise ValueError(f"reference mismatch for {row['hanzi']}")
    records = generate(codec, corpus, rows)
    extra = {k: v for k, v in records.items() if k not in corpus}
    for ch, record in extra.items():
        component_data.validate(ch, record)
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / 'characters.json').write_bytes(codec.canonical(records))
    (args.output / 'additional.hzb').write_bytes(codec.archive(extra))
    (args.output / 'expansion.hzb').write_bytes(codec.archive(approved))
    release.notices(args.output)
    shutil.copyfile(HERE / 'MODIFICATIONS.txt', args.output / 'MODIFICATIONS.txt')
    license_file = codec.ROOT / 'bundled-data/src/commonMain/resources/licenses/Arphic-Public-License.txt'
    shutil.copyfile(license_file, args.output / license_file.name)
    print(f'{len(extra)} Cantonese additions, {len(approved)} reviewed expansion records, '
          f'{len(records)-len(extra)} already bundled', flush=True)
    if args.stage_module:
        stage_module(codec, corpus | extra | approved, args.stage_module)
    else:
        from review import write_preview
        write_preview(args.output, rows, records)


if __name__ == '__main__':
    main()
