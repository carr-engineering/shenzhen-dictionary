"""Make local comparison sheets with review decisions tied to the reviewed drawing."""

import argparse
import csv
from pathlib import Path

import cv2
import numpy as np
from consensus import FontCheck
from quality import polygon, reference_mask
from references import FILES, UKAI, build, load_shapes, verify
from release import fingerprint
from viewer import load


def render(record):
    image = np.zeros((256, 256), np.uint8)
    for path in record['strokes']:
        cv2.fillPoly(image, polygon(path), 255)
    return image


def reference(ch, fonts, shapes):
    for name, font in fonts.items():
        image = font.render(ch)
        if image is not None:
            return name, image
    ink = reference_mask(shapes.get(ch)[1])
    return 'GlyphWiki', cv2.dilate(ink, np.ones((3, 3), np.uint8)) * 255


def sheets(folder, sources, destination, chars):
    for name in [UKAI, 'BabelStoneHan.ttf']:
        verify(sources / name, FILES[name])
    fonts = {
        'UKai': FontCheck(sources / UKAI),
        'BabelStone Han': FontCheck(sources / 'BabelStoneHan.ttf'),
    }
    shapes = load_shapes(sources, set(chars))
    data = load(folder / 'drafts.json.gz')
    destination.mkdir(exist_ok=True, parents=True)
    if len(set(chars)) != len(chars):
        raise ValueError('duplicate character')
    cells = []
    for start in range(0, len(chars), 100):
        canvas = np.full((10 * 77, 10 * 145, 3), 255, np.uint8)
        sheet = start // 100 + 1
        for i, ch in enumerate(chars[start : start + 100]):
            x, y = (i % 10) * 145, (i // 10) * 77
            code = f'{sheet}.{i + 1:02d}'
            src, image = reference(ch, fonts, shapes)
            for j, img in enumerate([render(data[ch]), image]):
                ink = cv2.resize(img, (63, 63), interpolation=cv2.INTER_AREA)
                block = canvas[y + 12 : y + 75, x + j * 70 + 3 : x + j * 70 + 66]
                block[:] = 255 - ink[:, :, None] * np.array(
                    [0.91, 0.93, 0.94] if j == 0 else [0.37, 0.65, 0.91]
                )
            cv2.putText(
                canvas,
                code,
                (x + 2, y + 10),
                cv2.FONT_HERSHEY_SIMPLEX,
                0.33,
                (112, 101, 92),
                1,
                cv2.LINE_AA,
            )
            canvas[y + 76, x : x + 145] = 220
            canvas[y : y + 76, x + 144] = 220
            cells.append((code, ch, src, fingerprint(data[ch])))
        cv2.imwrite(str(destination / f'{sheet}.png'), canvas)
    with (destination / 'index.tsv').open('w', encoding='utf-8', newline='') as f:
        csv.writer(f, delimiter='\t').writerows(cells)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('characters', type=Path)
    parser.add_argument('destination', type=Path)
    args = parser.parse_args()
    sheets(args.folder, args.sources, args.destination, ''.join(args.characters.read_text().split()))
