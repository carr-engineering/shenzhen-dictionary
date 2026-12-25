"""Compare actual app HZB1 payloads and radical references. Does not modify either archive."""
import argparse
import csv
import gzip
import hashlib
import json
import sqlite3
import struct
import sys
import zipfile
import zlib
from collections import Counter, defaultdict
from pathlib import Path

import build

PREVIOUS_SHA = 'a7bbf9b39d8d5c6e79c6a065434b450b51921599ad04aab20ec3fd70fd95f069'
JVM = 'shenzhen-hanzi-animator-bundled-data-jvm'
ROOT = build.ROOT
PACKS = ROOT / 'pipeline/sources/packs'


def digest(b):
    return hashlib.sha256(b).hexdigest()


def read_pack(path):
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as z:
            raw = z.read('strokes/all.hzb')
            expected = json.loads(z.read('strokes/manifest.json'))['resources'][0]['sha256']
    else:
        raw, expected = path.read_bytes(), None
    if raw.startswith(b'\x1f\x8b'):
        raw = gzip.decompress(raw)
    magic, n, size, length, crc = struct.unpack_from('<4sIIII', raw)
    if (magic != b'HZB1' or size != n * 12 or len(raw) != 20 + size + length
            or zlib.crc32(raw[20:]) != crc or (expected and digest(raw) != expected)):
        raise ValueError(f'{path}: invalid archive')
    records = {}
    end = 0
    for cp, off, ln in struct.iter_unpack('<III', raw[20:20 + size]):
        if off != end or not ln or chr(cp) in records:
            raise ValueError(f'{path}: invalid record at {off}')
        end = off + ln
        records[chr(cp)] = raw[20 + size + off:20 + size + end]
    if end != length:
        raise ValueError(f'{path}: incomplete payload')
    return digest(raw), records


def occurrences(row):
    return [(label, tuple(i for i, v in enumerate(row['strokeComponents']) if v == k))
            for k, label in enumerate(row['components'] or [])]


def indices(xs):
    return ','.join(str(x + 1) for x in xs)


def describe(row):
    groups = [f'{label} {indices(ix)}' for label, ix in occurrences(row)]
    missing = [i for i, k in enumerate(row['strokeComponents']) if k is None]
    if missing:
        groups.append('? ' + indices(missing))
    return ' · '.join(groups)


def coverage(row):
    if not row['components']:
        return 'absent'
    if None in row['strokeComponents']:
        return 'partial'
    return 'complete'


def compare(a, b):
    if a is None:
        return 'added'
    if b is None:
        return 'removed'
    if a['components'] == b['components'] and a['strokeComponents'] == b['strokeComponents']:
        return 'same'
    if coverage(a) != 'complete':
        return coverage(a) + ' to ' + coverage(b)
    x, y = occurrences(a), occurrences(b)
    if sorted(x) == sorted(y):
        return 'order only'
    if sorted(ix for _, ix in x) == sorted(ix for _, ix in y):
        return 'labels changed'
    if all(len({a['strokeComponents'][i] for i in ix}) == 1 for _, ix in y):
        return 'split'
    if all(len({b['strokeComponents'][i] for i in ix}) == 1 for _, ix in x):
        return 'merged'
    return 'regrouped'


def owner(row):
    if not row or not row['radStrokes']:
        return '', 'unmarked'
    rad = tuple(row['radStrokes'])
    for label, ix in occurrences(row):
        if ix == rad:
            return label, 'exact'
        if set(rad) < set(ix):
            return label, 'subset'
    return '', 'split or unmapped'


def colors(row, size):
    # Compare effective palette slots in the app with part colors enabled.
    return [i if row['components'] and i is not None and i < size else
            'radical' if not row['components'] and s in row['radStrokes'] else 'ink'
            for s, i in enumerate(row['strokeComponents'])]


def dictionaries(root, cache, chars):
    from build_components import ANIMCJK_FILES
    from references import FILES
    by_lang = {}
    for lang in ('Hans', 'Hant'):
        name = f'dictionaryZh{lang}.txt'
        graphics = f'graphicsZh{lang}.txt'
        raw = (root / 'strokes/fixtures/animcjk' / name).read_bytes()
        art = (cache / graphics).read_bytes()
        if digest(raw) != ANIMCJK_FILES[name] or digest(art) != FILES[graphics]:
            raise ValueError(f'Unexpected reference for {lang}')
        entries = {r['character']: r for r in map(json.loads, raw.splitlines())}
        for line in art.splitlines():
            if line.strip():
                r = json.loads(line)
                c = r['character']
                if c in chars and c in entries:
                    entries[c]['medians'] = r['medians']
        by_lang[lang] = entries
    return by_lang


def aligned(entry, row):
    from audit_components import align, sampled
    from acjk import parse, strokes, radical_strokes
    if not entry or not entry.get('medians') or not entry.get('acjk'):
        return [], 'no paths'
    try:
        root = parse(entry['acjk'])
    except ValueError:
        return [], 'unparsed'
    med = entry['medians']
    if len(med) != len(row['medians']) or len(strokes(root)) != len(med):
        return [], 'different counts'
    rad = radical_strokes(root)
    if not rad:
        return [], 'unmarked reference'
    try:
        ref = sampled(med)
    except ValueError:
        return [], 'degenerate reference'
    cols, dist = align(ref, sampled(row['medians']))
    if dist.mean() > 60 or dist.max() > 150:
        return [], 'weak alignment'
    return sorted(int(cols[i]) for i in rad), 'aligned'


def source_rows(args):
    from generate_stroke_data import decode_record
    before, old = read_pack(args.previous)
    after, new = read_pack(args.current)
    if before != args.previous_sha256:
        raise ValueError('Previous archive does not match the supplied baseline hash')
    refs = dictionaries(args.animator, args.cache, new.keys())
    out = {}
    for c in sorted(old.keys() | new.keys()):
        a, b = (decode_record(data[c]) if c in data else None for data in (old, new))
        row = {'character': c, 'code': f'U+{ord(c):04X}', 'change': compare(a, b)}
        for tag, rec in [('old', a), ('new', b)]:
            if rec:
                label, kind = owner(rec)
                row.update({tag + '_pieces': describe(rec), tag + '_owner': label, tag + '_match': kind,
                            tag + '_rad': indices(rec['radStrokes']), tag + '_strokes': len(rec['medians']),
                            tag + '_coverage': coverage(rec), tag + '_count': len(rec['components'] or []),
                            tag + '_ink': colors(rec, 6 if tag == 'old' else 11).count('ink'),
                            tag + '_unassigned': rec['strokeComponents'].count(None)})
        if a and b:
            row['art'] = 'same' if all(a[k] == b[k] for k in ('outlines', 'medians')) else 'changed'
            row['radical_change'] = ('same' if a['radStrokes'] == b['radStrokes'] else
                                     'filled' if not a['radStrokes'] else 'changed')
            row['palette_changed'] = colors(a, 6) != colors(b, 11)
            row['palette_strokes'] = (sum(x != y for x, y in zip(colors(a, 6), colors(b, 11)))
                                      + abs(len(a['medians']) - len(b['medians'])))
        for lang, ref in refs.items():
            entry = ref.get(c, {})
            row[lang] = entry.get('radical', '')
            if not b:
                continue
            rad, reason = aligned(entry, b)
            row[lang + '_rad'] = indices(rad)
            if rad:
                reason = 'agree' if rad == b['radStrokes'] else 'different'
                if a and row['art'] == 'same':
                    row[lang + '_old'] = ('agree' if rad == a['radStrokes'] else
                                          'unmarked' if not a['radStrokes'] else 'different')
            row[lang + '_check'] = reason
        out[c] = row
    return {'previous': before, 'current': after, 'rows': out}


def unihan(chars):
    values, adobe, equiv, names, totals = {}, {}, {}, {}, {}
    for line in (PACKS / 'ucd/CJKRadicals.txt').read_text().splitlines():
        if line.partition('#')[0].strip():
            key, _, cp = line.partition('#')[0].strip().split(';')
            names[key] = chr(int(cp, 16))
    for line in (PACKS / 'ucd/EquivalentUnifiedIdeograph.txt').read_text().splitlines():
        if line.partition('#')[0].strip():
            span, cp = line.partition('#')[0].strip().split(';')
            lo, _, hi = span.strip().partition('..')
            for i in range(int(lo, 16), int(hi or lo, 16) + 1):
                equiv[chr(i)] = chr(int(cp, 16))
    with zipfile.ZipFile(PACKS / 'unihan/Unihan.zip') as z:
        for field, filename, dst in [('kRSUnicode', 'IRGSources', values),
                                     ('kRSAdobe_Japan1_6', 'RadicalStrokeCounts', adobe)]:
            for line in z.read('Unihan_' + filename + '.txt').decode().splitlines():
                if line.startswith('U+') and '\tkTotalStrokes\t' in line:
                    cp, _, val = line.split('\t')
                    totals[chr(int(cp[2:], 16))] = [int(x) for x in val.split()]
                if line.startswith('U+') and field in line:
                    cp, key, val = line.split('\t')
                    if key == field:
                        dst[chr(int(cp[2:], 16))] = val.split()
    return names, {c: values.get(c) or values.get(equiv.get(c), []) for c in chars}, adobe, equiv, totals


def mmah_mask(item, count):
    """Use only explicit, unique radical occurrences in Make Me a Hanzi's own IDS."""
    if not item or len(item['matches']) != count:
        return ''
    tokens = iter(item['decomposition'])
    leaves = {}

    def walk(path):
        tok = next(tokens)
        if tok in '⿰⿱⿲⿳⿴⿵⿶⿷⿸⿹⿺⿻⿼⿽':
            for i in range(3 if tok in '⿲⿳' else 2):
                walk(path + (i,))
        else:
            leaves[path] = tok

    try:
        walk(())
    except StopIteration:
        return ''
    if next(tokens, None) is not None or list(leaves.values()).count(item['radical']) != 1:
        return ''
    hits = [i for i, p in enumerate(item['matches']) if p is not None and leaves.get(tuple(p)) == item['radical']]
    return indices(hits)


def add_references(data, pack):
    rows = data['rows']
    names, unicode, adobe, equiv, totals = unihan(rows)
    with (PACKS / 'mmah/dictionary.txt').open(encoding='utf-8') as f:
        mmah = {r['character']: r for r in map(json.loads, f)}
    aliases = defaultdict(set)
    with sqlite3.connect(pack.resolve().as_uri() + '?mode=ro', uri=True) as db:
        index = dict(db.execute('select ch, radical from decomp'))
        for form, rad in db.execute('select form, radical from radical_form'):
            aliases[form].add(rad)
    for k, label in names.items():
        aliases[label].add(names[k.rstrip("'")])
    for form, rad in equiv.items():
        aliases[form].add(rad)

    def family(label):
        out = set()
        todo = [label] if label else []
        while todo:
            form = todo.pop()
            if form not in out:
                out.add(form)
                todo.extend(aliases[form] - out)
        return out

    def check(label, refs):
        if not refs:
            return 'no reference'
        if not label:
            return 'unmarked'
        if label in refs:
            return 'literal'
        return 'variant' if any(family(label) & family(x) for x in refs) else 'different'

    base = json.loads(gzip.decompress(build.component_data.BASE.read_bytes()))['characters']
    expansion = {line.split('\t')[0]: line.split('\t')[1] for line in
                 build.component_data.EXPANSION.read_text().splitlines() if not line.startswith('#')}
    for c, row in rows.items():
        if row['change'] == 'removed':
            continue
        uni = unicode[c]
        refs = [names[x.split('.')[0]] for x in uni]
        jp = list(dict.fromkeys(names[x.split('+')[-1].split('.')[0]] for x in adobe.get(c, [])))
        item = mmah.get(c)
        mask = mmah_mask(item, row['new_strokes'])
        row.update(source='base' if c in base else 'expansion' if c in expansion else 'Cantonese',
                   app_index=index.get(c) or '', unihan=' '.join(uni), unicode_radicals=' '.join(refs),
                   adobe_radicals=' '.join(jp), mmah=item['radical'] if item else '', mmah_rad=mask)
        row['index_check'] = check(row['app_index'], refs)
        row['expansion_index'] = expansion.get(c, '')
        row['unihan_total'] = ' '.join(map(str, totals.get(c, [])))
        row['adobe_entries'] = ' '.join(adobe.get(c, []))
        for version in ('old', 'new'):
            if version + '_rad' not in row:
                continue
            key = version + '_'
            rad = row[key + 'rad']
            if mask:
                row[key + 'mmah_strokes'] = ('unmarked' if not rad else 'agree' if rad == mask else 'different')
            owner_label = row[key + 'owner']
            status = row[key + 'match']
            for ref, choices in [('unicode', refs), ('adobe', jp), ('mmah', [row['mmah']] if item else []),
                                 ('index', [row['app_index']] if row['app_index'] else [])]:
                row[key + ref] = ('no reference' if not choices else status if status != 'exact'
                                  else check(owner_label, choices))
            # Only whole occurrences, excluding unassigned strokes. Keep this
            # independent from the question of which occurrence is highlighted.
            groups = [p.split(' ')[0] for p in row[key + 'pieces'].split(' · ') if not p.startswith('? ')]
            row[key + 'present'] = ('no reference' if not refs else
                                    'yes' if any(check(l, refs) != 'different' for l in groups) else 'no')
            if rad and uni:
                resid = row[key + 'strokes'] - len(rad.split(','))
                row[key + 'residual'] = 'agree' if any(int(x.split('.')[1]) == resid for x in uni) else 'different'
        row['attested_form'] = next((row[lang] for lang in ('Hans', 'Hant')
                                     if row['new_unicode'] == 'different' and refs
                                     and row[lang] == row['new_owner'] + ' (' + refs[0] + ')'), '')
        row['priority'] = ''
        if (row.get('old_unicode') in ('literal', 'variant') and row['new_unicode'] == 'different'
                and row.get('radical_change') == 'changed'):
            row['priority'] = 'previously matched, strokes changed'
        elif row['new_unicode'] == 'different':
            row['priority'] = 'different label'
        elif row['new_unicode'] == 'subset':
            row['priority'] = 'nested selection'
        elif row['new_unicode'] == 'no reference':
            row['priority'] = 'no Unicode comparison'
        if row.get('new_residual') == 'different':
            row['count_context'] = ('no Unicode total' if not row['unihan_total'] else
                                    'same total' if row['new_strokes'] in totals[c] else 'different total')
        results = {row.get(lang + '_check') for lang in ('Hans', 'Hant')} & {'agree', 'different'}
        row['alignment'] = ('mixed' if len(results) > 1 else next(iter(results), 'not comparable'))
        old = {row.get(lang + '_old') for lang in ('Hans', 'Hant')} - {None}
        row['old_alignment'] = ('mixed' if len(old) > 1 else next(iter(old), 'not comparable'))
    return rows


def write_report(data, out):
    out.mkdir(parents=True, exist_ok=True)
    rows = list(data['rows'].values())
    fields = list(dict.fromkeys(k for r in rows for k in r))
    for filename, selected in [
            ('comparison', rows),
            ('unicode-differences', [r for r in rows if r.get('new_unicode') == 'different']),
            ('component-changes', [r for r in rows if r['change'] != 'same']),
            ('review', [r for r in rows if
            r.get('priority') or r.get('index_check') in ('different', 'unmarked')
            or r.get('alignment') in ('mixed', 'different') or r.get('new_mmah_strokes') == 'different'])]:
        with (out / (filename + '.csv')).open('w', encoding='utf-8-sig', newline='') as f:
            writer = csv.DictWriter(f, fields)
            writer.writeheader()
            writer.writerows(selected)
    summary = {k: v for k, v in data.items() if k != 'rows'}
    summary['high_priority'] = [r['character'] for r in rows if r.get('priority', '').startswith('previously')]
    summary['attested_form'] = sum(bool(r.get('attested_form')) for r in rows)
    summary['inputs'] = {path.name: digest(path.read_bytes()) for path in (
        PACKS / 'unihan/Unihan.zip', PACKS / 'ucd/CJKRadicals.txt', PACKS / 'mmah/dictionary.txt',
        PACKS / 'ucd/EquivalentUnifiedIdeograph.txt')}
    summary['changed_components'] = sum(r['change'] not in ('same', 'removed', 'added') for r in rows)
    summary['common'] = common = {}
    for k in ['new_present', 'old_present', 'new_unicode', 'old_unicode', 'radical_change']:
        common[k] = Counter(r[k] for r in rows if r['change'] not in ('added', 'removed'))
    for k in ['new_present', 'old_present', 'old_alignment', 'count_context', 'source', 'change', 'art', 'radical_change', 'old_coverage', 'new_coverage',
              'palette_changed', 'old_unicode', 'new_unicode', 'index_check', 'new_adobe', 'new_mmah',
              'new_index', 'new_residual', 'alignment', 'new_mmah_strokes', 'old_mmah_strokes']:
        summary[k] = Counter(r[k] for r in rows if k in r)
    for k in ['old_strokes', 'new_strokes', 'palette_strokes', 'old_ink', 'new_ink',
              'old_unassigned', 'new_unassigned']:
        summary[k] = sum(r.get(k, 0) for r in rows)
    (out / 'summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n')
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--previous', type=Path, default=ROOT / 'work/coverage/bundle16.hzb')
    parser.add_argument('--previous-sha256', default=PREVIOUS_SHA, help='Hash of the decompressed HZB1 payload')
    parser.add_argument('--current', type=Path, default=ROOT / f'app/local-maven/engineering/carr/{JVM}/0.1.0/{JVM}-0.1.0.jar')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--cache', type=Path, default=ROOT / 'work/coverage')
    parser.add_argument('--pack', type=Path, default=ROOT / 'pipeline/out/packs/decomposition.db')
    parser.add_argument('--out', type=Path, default=ROOT / 'pipeline/out/radical-comparison')
    args = parser.parse_args()
    sys.path.insert(0, str(args.animator.resolve() / 'strokes/tools'))
    result = source_rows(args)
    add_references(result, args.pack)
    write_report(result, args.out)
