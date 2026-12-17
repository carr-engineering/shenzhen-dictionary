"""Can a separate Chinese font identify this glyph among the whole dictionary?"""

import argparse
import csv
from pathlib import Path

import cv2
import numpy as np
from consensus import FontCheck, normalized
from quality import polygon
from references import FILES, UKAI, benchmark, build, load_base, verify
from viewer import load


def descriptor(image):
    # Compare stroke placement and empty space. Normalize local ink so thin
    # horizontals remain legible in a Song typeface with thick verticals.
    mask = (image > 100).astype(np.float32)
    smooth = cv2.GaussianBlur(mask, (0, 0), 3.2)
    coarse = cv2.resize(smooth, (24, 24), interpolation=cv2.INTER_AREA).ravel()
    coarse = np.sqrt(coarse)
    coarse -= coarse.mean()
    return coarse / max(float(np.linalg.norm(coarse)), 1e-7)


def drawing(record):
    canvas = np.zeros((256, 256), np.uint8)
    for path in record['strokes']:
        cv2.fillPoly(canvas, polygon(path), 255)
    return descriptor(normalized(canvas))


def search(chars, glyphs, index, features):
    """Return the best other character even when the query wins."""
    positions = {ch: i for i, ch in enumerate(index)}
    for start in range(0, len(chars), 96):
        subset = chars[start : start + 96]
        scores = glyphs[start : start + 96] @ features.T
        for c, dist in zip(subset, scores):
            if c not in positions:
                continue
            i = positions[c]
            actual = float(dist[i])
            dist[i] = -2
            j = int(np.argmax(dist))
            yield c, index[j], round(actual, 5), round(actual - float(dist[j]), 5)


def compare(records, fonts):
    chars = sorted(records)
    descriptors = np.stack([drawing(records[c]) for c in chars])
    for label, font in fonts.items():
        index = []
        features = []
        for c in chars:
            image = font.render(c)
            if image is None:
                continue
            index.append(c)
            features.append(descriptor(image))
        print(label, len(index), flush=True)
        for c, rival, score, margin in search(chars, descriptors, index, np.stack(features)):
            yield c, label, rival, score, margin


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    args = parser.parse_args()
    for name in [UKAI, 'BabelStoneHan.ttf']:
        verify(args.sources / name, FILES[name])
    _, base = load_base(args.animator)
    records = base | load(args.folder / 'drafts.json.gz')
    if set(records) != benchmark.headwords()['all'] | base.keys():
        raise ValueError('query set')
    fonts = {
        'babel': FontCheck(args.sources / 'BabelStoneHan.ttf'),
        'ukai': FontCheck(args.sources / UKAI),
    }
    with (args.folder / 'identification.tsv').open('w', encoding='utf-8', newline='') as f:
        out = csv.writer(f, delimiter='\t')
        out.writerow(['ch', 'font', 'rival', 'score', 'margin'])
        out.writerows(compare(records, fonts))


if __name__ == '__main__':
    main()
