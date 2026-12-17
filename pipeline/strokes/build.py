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

if __package__:
    from .expansion import release
else:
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
    # Newer animator checkouts have a separate component layer.
    if hasattr(codec, 'apply_components'):
        codec.apply_components(corpus, codec.COMPONENTS.read_bytes(), digest)
    return corpus


def stage_module(codec, records, destination):
    """Only the temporary data module is published. Leave the animator checkout intact."""
    module = codec.ROOT / 'bundled-data'
    shutil.copytree(module / 'src', destination / 'src', ignore=shutil.ignore_patterns('strokes'))
    shutil.copyfile(module / 'build.gradle.kts', destination / 'build.gradle.kts')
    licenses = destination / 'src/commonMain/resources/licenses'
    shutil.copyfile(HERE / 'MODIFICATIONS.txt', licenses / 'Cantonese-strokes.txt')
    release.notices(licenses)
    digest = hashlib.sha256(codec.canonical(records)).hexdigest()
    for profile, count, compression in [('androidMain', 1, 'gzip'), ('jvmMain', 1, 'gzip'),
                                        ('iosMain', 1, 'brotli'), ('webMain', 1024, 'http')]:
        codec.write_profile(destination / 'src', records, profile, count, compression, digest)
        print(f'{profile}: verified {len(records)} records', flush=True)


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
