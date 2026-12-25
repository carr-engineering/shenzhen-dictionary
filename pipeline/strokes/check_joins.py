"""Detect fragile joins at coincident endpoints in all generated expansion records.

Run with the expansion audit dependencies. This is an inspection gate, never a
reason to merge nearby strokes: different pen lifts may be intentionally separate.
"""
from collections import Counter
import sys

import build
sys.path.insert(0, str(build.ANIMATOR / 'strokes/tools'))
sys.path.insert(0, str(build.HERE / 'expansion'))
import generate_stroke_data as codec
from quality import MIN_JOIN_PIXELS, contacts, ink


def inspect(rows):
    counts = Counter()
    weak = {}
    for c, row in rows.items():
        for pair, area in contacts(row):
            counts['contacts'] += 1
            if area < MIN_JOIN_PIXELS:
                weak[c, pair] = area
    print(len(rows), 'drawings,', counts['contacts'], 'contacts,', len(weak), 'weak')
    return weak


def main():
    base = build.load_corpus(codec)
    rows = build.component_data.apply_expansion(build.release.read(codec, base))
    before = inspect(rows)
    expected = build.joins.CONTACTS | {'㢳': (7, -6), '㭚': (8, -7)}
    if before.keys() != set(expected.items()):
        raise ValueError('Recheck the joint list', before.keys() ^ set(expected.items()))
    old = {c: rows[c] for c in expected}
    build.apply_reviews(codec, base, rows)
    for c, row in old.items():
        new = rows[c]
        if c in build.joins.CONTACTS and set(ink(new)) - set(ink(row)):
            raise ValueError('New ink failure', c, ink(new))
        if c in build.TRAVEL:
            # The overlapping strokes of the lower right are intentional. Test
            # the two actual donor regions for collisions and animation coverage.
            regions = [0] * (len(new['strokes']) - 6) + [1] * 6
            flags = ink(dict(new, strokeComponents=regions))
            if flags:
                raise ValueError('Refitted travel donor', c, flags)
        for key in ('components', 'radStrokes', 'strokeComponents'):
            if row[key] != new[key]:
                raise ValueError('Changed ownership', c)
    remaining = inspect(rows)
    if remaining:
        raise ValueError('Inspect weak joins', remaining)


if __name__ == '__main__':
    main()
