"""Borrow individual brush outlines from existing, directed library strokes."""

from functools import lru_cache

import cv2
import numpy as np
from quality import best_code, classes, polygon
from references import benchmark
from scipy.spatial import cKDTree


def descriptor(points):
    centered = points - points.mean(axis=-2, keepdims=True)
    extent = np.linalg.norm(np.diff(points, axis=-2), axis=-1).sum(axis=-1)
    return np.concatenate(
        [
            (centered / (20 + extent[..., None, None])).reshape(*extent.shape, 14),
            0.27 * np.log(1 + extent[..., None]),
        ],
        axis=-1,
    )


class Brushes:
    def __init__(self, inputs):
        lines = []
        codes = {k: [] for k in '12345'}
        keys = []
        self.inputs = inputs
        for donor, data in sorted(inputs.base.items()):
            medians = data['medians']
            code, wrong = best_code(medians, inputs.refs.get(donor, ()))
            if not code:
                continue
            for j, (kind, line) in enumerate(zip(code, medians)):
                if j in wrong or len(line) < 2 or kind not in classes(line):
                    continue
                codes[kind].append(len(lines))
                keys.append((donor, j))
                lines.append(benchmark.sample(line))
        self.keys = keys
        self.samples = np.stack(lines)
        vec = descriptor(self.samples)
        self.index = {k: (cKDTree(vec[v]), v) for k, v in codes.items()}

    def recipe(self, ch, record, code):
        """Find shape matches without using the target itself."""
        result = []
        for kind, line in zip(code, record['medians'], strict=True):
            target = benchmark.sample(line)
            tree, subset = self.index[kind]
            errors, ids = tree.query(descriptor(target), k=5)
            selected = None
            for err, j in zip(errors, ids):
                k = subset[j]
                if err > 0.15 or self.keys[k][0] == ch:
                    continue
                src = self.samples[k]
                residual = (target - target.mean(axis=0)) - (src - src.mean(axis=0))
                if np.linalg.norm(residual, axis=-1).max() > 42:
                    continue
                selected = self.keys[k]
                break
            result.append(selected)
        return result


@lru_cache(maxsize=1024)
def controls(path, codec):
    commands = codec.parse_path(path)
    return tuple((op, len(coords) // 2) for op, coords in commands), np.array(
        [v for _, coords in commands for v in coords]
    ).reshape(-1, 2)


def translate(path, src, dst, codec, pressure):
    """Anchor the contour at its nearest point along the sampled source median."""
    template, points = controls(path, codec)
    before = benchmark.sample(src)
    after = benchmark.sample(dst)
    u = np.diff(before, axis=0)
    t = np.sum((points[:, None] - before[None, :-1]) * u, axis=-1) / np.maximum(
        (u * u).sum(axis=1), 1
    )
    t = np.clip(t, 0, 1)[:, :, None]
    near = before[:-1] + u * t
    dist = ((near - points[:, None]) ** 2).sum(axis=-1)
    closest = (np.arange(len(points)), dist.argmin(axis=1))
    mapped = (after[:-1] + np.diff(after, axis=0) * t)[closest]
    area = sum(cv2.contourArea(poly) for poly in polygon(path)) * 16
    length = np.linalg.norm(np.diff(before, axis=0), axis=1).sum()
    width = area / max(1, length)
    dx, dy = after[-1] - after[0]
    target = pressure * (0.79 if dx > abs(dy) * 2.5 else 1.02)
    gain = np.clip(target / max(1, width), 0.75, 1.55)
    values = np.rint(mapped + (points - near[closest]) * gain).astype(int)
    start = 0
    output = []
    for op, n in template:
        output.extend([op, *map(str, values[start : start + n].ravel())])
        start += n
    return ' '.join(output)


def apply(inputs, record, strokes):
    paths = record['strokes'][:]
    factor = min(68, 190 / (len(paths) + 3) ** 0.5)
    for j, id_ in enumerate(strokes):
        if id_ is None:
            continue
        donor, i = id_
        src = inputs.base[donor]
        path = translate(
            src['strokes'][i], src['medians'][i], record['medians'][j], inputs.codec, factor
        )
        paths[j] = path
    return dict(record, strokes=paths)


def propose(inputs, folder, out):
    """Write a private batch for visual comparison. Every drawing remains a draft."""
    import json

    from generate import digest, save_json
    from trace_order import TraceCheck
    from viewer import load

    index = json.loads((folder / 'trace-index.json').read_text())
    records = load(folder / 'traces.json.gz')
    library = Brushes(inputs)
    checker = TraceCheck(inputs)
    proposed = {}
    art = {}
    for c, entry in sorted(index.items()):
        if not entry['status'].startswith('complete'):
            continue
        plan = entry['plan']
        src = records[c]
        if digest(src) != entry['sha256']:
            raise ValueError(f'{c} stale trace index')
        keys = library.recipe(c, src, plan['code'])
        result = apply(inputs, src, keys)
        proof = checker.verify(c, result, plan)
        if not proof or proof['unknown']:
            continue
        proposed[c] = {'donors': keys, 'spec': plan, 'after': digest(result)}
        art[c] = result
    out.mkdir(parents=True, exist_ok=True)
    save_json(out / 'drafts.json.gz', art)
    save_json(out / 'index.json.gz', proposed)
    (out / 'characters.txt').write_text(''.join(proposed))
    print(len(art), 'brush proposals')


if __name__ == '__main__':
    import argparse
    from pathlib import Path

    from references import Inputs, build

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    args = parser.parse_args()
    propose(Inputs(args.animator, args.sources), args.folder, args.folder / 'brushes')
