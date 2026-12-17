"""Local research and visual review tools, independent of the app runtime."""
from collections import Counter, defaultdict
from contextlib import closing
import json
from pathlib import Path
import sqlite3

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]


def rank():
    """Candidate screen, not a claim of linguistic exclusivity."""
    compounds = defaultdict(set)
    with (ROOT / 'refs/cedict_ts.u8').open(encoding='utf-8') as source:
        for line in source:
            if line.startswith('#') or not line.strip():
                continue
            if any(label in line.lower() for label in ('cantonese', '(cant.)', '(dialect)')):
                continue
            trad, simp = line.split(maxsplit=2)[:2]
            if len(trad) > 1:
                for ch in trad + simp:
                    compounds[ch].add(trad)
    counts = Counter()
    with (ROOT / 'refs/yue_sentences.tsv').open(encoding='utf-8') as source:
        for line in source:
            _, language, sentence = line.split('\t', 2)
            if language == 'yue':
                counts.update(sentence)
    return [(ch, n) for ch, n in counts.most_common()
            if ('㐀' <= ch <= '䶿' or '一' <= ch <= '鿿' or 0x20000 <= ord(ch) <= 0x3347f)
            and len(compounds[ch]) <= 1]


def decomposition(ch):
    db = ROOT / 'pipeline/out/packs/decomposition.db'
    if db.exists():
        with closing(sqlite3.connect(f'{db.as_uri()}?mode=ro', uri=True)) as connection:
            return connection.execute('SELECT ids, strokes FROM decomp WHERE ch=?', (ch,)).fetchone()


def suggest(corpus, ch, rime):
    """Find positioned donors by component label and show one-based source ranges."""
    if ch in corpus:
        print(f'{ch} already bundled')
        return
    if rime:
        for i, line in enumerate(rime.read_text(encoding='utf-8').splitlines(), 1):
            if line.startswith(ch + '\t'):
                print(i, line.split()[1].translate(str.maketrans('hspnz', '12345')))
    info = decomposition(ch)
    if info:
        print(ch, *info)
    labels = info[0][1:] if info and info[0] else ch
    for label in labels:
        candidates = []
        for key, record in corpus.items():
            for index, part in enumerate(record.get('components', [])):
                if part != label:
                    continue
                ids = [i for i, k in enumerate(record['strokeComponents']) if k == index]
                if not ids or len(ids) != ids[-1] - ids[0] + 1:
                    continue
                xs = [x for i in ids for x, y in record['medians'][i]]
                if not xs:
                    continue
                target = 200 if label == labels[0] else 680
                error = abs((min(xs) + max(xs)) / 2 - target)
                candidates.append((error, f'{label}:{key}{ids[0]+1}-{ids[-1]+1}'))
        if label in corpus:
            print(f'{label}:{label} (whole glyph)')
        print(' '.join(recipe for _, recipe in sorted(candidates)[:8]) or f'No indexed donor for {label}')


def write_preview(output, rows, records):
    counts = dict(rank())
    data = []
    for row in rows:
        ch = row['hanzi']
        info = decomposition(ch)
        if info and info[1] and info[1] != len(row['order']):
            raise ValueError(f'{ch}: app displays {info[1]} strokes, check the selected variant')
        side_by_side = info[0].startswith('⿰') if info and info[0] else ch not in '冇冧攰'
        data.append(dict(row, count=counts.get(ch, 0), sideBySide=side_by_side, **records[ch]))
    template = (HERE / 'preview.html').read_text(encoding='utf-8')
    payload = json.dumps(data, ensure_ascii=False, separators=(',', ':')).replace('<', r'\u003c')
    (output / 'preview.html').write_text(template.replace('/*RECORDS*/', payload), encoding='utf-8')


if __name__ == '__main__':
    for position, (char, count) in enumerate(rank()[:30], 1):
        print(position, char, count, sep='\t')
