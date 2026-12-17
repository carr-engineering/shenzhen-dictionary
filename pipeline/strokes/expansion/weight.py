"""Balance the brush weight of components after non-uniform scaling."""

import argparse
import json
from pathlib import Path

import cv2
import numpy as np
from generate import digest, save_json
from nibs import controls
from quality import ink, polygon
from references import HERE, Inputs, build
from viewer import load


def adjusted(path, line, codec, pressure):
    """Move the outline relative to the closest point on the full median."""
    template, points = controls(path, codec)
    m = np.asarray(line, dtype=float)
    u = np.diff(m, axis=0)
    length = np.linalg.norm(u, axis=1).sum()
    area = sum(cv2.contourArea(poly) for poly in polygon(path)) * 16
    width = area / max(1, length)
    dx, dy = m[-1] - m[0]
    target = pressure * (0.76 if dx > abs(dy) * 2.6 else 1.06)
    if length < 160:
        target *= 0.9
    # Leave natural differences in weight. Intervene only on outliers.
    if 0.78 * target < width < 1.24 * target:
        return path
    gain = np.clip((target / max(1, width)) ** 0.82, 0.55, 2.35)
    t = np.sum((points[:, None] - m[None, :-1]) * u, axis=-1) / np.maximum((u * u).sum(axis=1), 1)
    near = m[:-1] + u * np.clip(t, 0, 1)[:, :, None]
    dist = ((near - points[:, None]) ** 2).sum(axis=-1)
    closest = near[np.arange(len(points)), dist.argmin(axis=1)]
    values = np.rint(closest + (points - closest) * gain).astype(int)
    start = 0
    output = []
    for op, n in template:
        output.extend([op, *map(str, values[start : start + n].ravel())])
        start += n
    return ' '.join(output)


def balance(record, codec):
    for factor in (211, 194, 178):
        pressure = min(74, factor / (len(record['strokes']) + 3) ** 0.5)
        paths = [
            adjusted(p, l, codec, pressure)
            for p, l in zip(record['strokes'], record['medians'], strict=True)
        ]
        trial = dict(record, strokes=paths)
        if trial != record and not ink(trial):
            return trial


def batch(inputs, folder):
    import csv

    from compose import Composer, geometry_corpus
    from contact import sheets
    from projection import check
    from trace_order import TraceCheck

    ledger = load(folder / 'ledger.json.gz')
    data = load(folder / 'drafts.json.gz')
    live = load(HERE / 'released.json.gz')['records']
    reviewed = {
        item['hanzi']
        for item in csv.DictReader((HERE / 'projection-review.tsv').open(), delimiter='\t')
    }
    engine = Composer(inputs, geometry_corpus(inputs))
    tracer = TraceCheck(inputs)
    selected = {}
    art = {}
    for ch in sorted(inputs.gaps - live.keys() - reviewed):
        if not ledger[ch].get('parts'):
            continue
        result = balance(data[ch], inputs.codec)
        if not result:
            continue
        row = dict(
            ledger[ch],
            flags=[v for v in ledger[ch]['flags'] if v not in ('collision', 'reveal', 'edge')],
        )
        if check(tracer, engine, ch, result, row):
            selected[ch] = {'before': digest(data[ch]), 'after': digest(result)}
            art[ch] = result
    print(len(selected), 'candidates', flush=True)
    out = folder / 'weight'
    out.mkdir(exist_ok=True)
    (out / 'index.json').write_text(json.dumps(selected, ensure_ascii=False))
    save_json(out / 'drafts.json.gz', art)
    sheets(out, inputs.babel.parent, out, list(selected))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    args = parser.parse_args()
    batch(Inputs(args.animator, args.sources), args.folder)
