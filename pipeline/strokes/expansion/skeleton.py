"""Read GlyphWiki's spatial skeleton as an independent layout reference.

KAGE segments are pen geometry. A turn can be several segments. File order
alone is never evidence of writing order. Coordinates here are y down, 0..200.
"""

from __future__ import annotations

import gzip
import hashlib
import json
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path
from tarfile import open as tar_open
from tempfile import TemporaryFile


def records(f):
    for raw in f:
        cols = raw.split(b'|')
        if len(cols) == 3:
            yield cols[0].strip().replace(b'\\@', b'@'), cols[-1].strip()


def names(ch):
    key = f'u{ord(ch):x}'
    return [key + suffix for suffix in ('-g', '-h', '-t', '')]


def subset(archive: Path, targets, cache: Path):
    """Take the transitive closure including exact @version references."""
    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    keys = {k.encode() for c in targets for k in names(c)}
    if cache.is_file():
        with gzip.open(cache) as stream:
            saved = json.load(stream)
        if saved['source'] == digest and saved['targets'] == ''.join(sorted(targets)):
            return saved['records']
    with tar_open(archive, 'r|gz') as tar, TemporaryFile() as old:
        for member in tar:
            if member.name == 'dump_newest_only.txt':
                latest = dict(records(tar.extractfile(member)))
            elif member.name == 'dump_all_versions.txt':
                from shutil import copyfileobj

                copyfileobj(tar.extractfile(member), old, 1024 * 1024)
        result = {}
        pending = keys.intersection(latest)
        while pending:
            historical = {k for k in pending if b'@' in k and k not in latest}
            if historical:
                old.seek(0)
                for k, v in records(old):
                    if k in historical:
                        latest[k] = v
            while pending:
                k = pending.pop()
                if k in result:
                    continue
                v = latest.get(k, b'')
                result[k] = v
                for word in v.split(b'$'):
                    fields = word.split(b':')
                    if fields[0] == b'99' and len(fields) >= 8:
                        dep = fields[7].replace(b'\\@', b'@')
                        if dep in latest:
                            pending.add(dep)
                        elif b'@' not in dep:
                            result[dep] = b''
            pending = {
                w.split(b':')[7].replace(b'\\@', b'@')
                for v in result.values()
                for w in v.split(b'$')
                if w.startswith(b'99:') and w.count(b':') >= 7
            } - result.keys()
    data = {k.decode(): v.decode().replace('\\@', '@') for k, v in result.items()}
    with gzip.open(cache, 'wt', encoding='utf-8') as out:
        json.dump(
            {'source': digest, 'targets': ''.join(sorted(targets)), 'records': data},
            out,
            sort_keys=True,
        )
    return data


@dataclass(frozen=True)
class Segment:
    kind: int
    start: int
    end: int
    points: tuple


def bounds(strokes):
    xs, ys = zip(*(p for s in strokes for p in s.points))
    return min(xs), max(xs), min(ys), max(ys)


def stretch(p, low, high, before, after):
    if before == after:
        return p
    a, b = 100 + before, 100 + after
    if p < a and a > low:
        return low + (p - low) * (b - low) / (a - low)
    if p >= a and high > a:
        return b + (p - a) * (high - b) / (high - a)
    return p


def fit(strokes, fields):
    if not strokes:
        raise ValueError('missing reference')
    sx, sy, x0, y0, x1, y1 = map(int, fields[1:7])
    if sx > 100:
        sx -= 200
        ux, uy = map(int, (fields + ['0'] * 3)[9:11])
    else:
        ux = uy = 0
    if (x0, y0, x1, y1) == (0, 0, 200, 200) and not (sx or sy):
        return strokes
    l, r, t, b = bounds(strokes)

    def map_point(x, y):
        return (
            x0 + stretch(x, l, r, ux, sx) * (x1 - x0) / 200,
            y0 + stretch(y, t, b, uy, sy) * (y1 - y0) / 200,
        )

    return tuple(
        Segment(s.kind, s.start, s.end, tuple(map_point(x, y) for x, y in s.points)) for s in strokes
    )


class Shapes:
    def __init__(self, data):
        self.data = data
        self.read = lru_cache(maxsize=65536)(self.read)

    def read(self, key, depth=0):
        if depth > 20 or not self.data.get(key):
            raise ValueError(f'unresolved {key}')
        output = []
        for word in self.data[key].split('$'):
            f = word.split(':')
            k = int(f[0]) % 100
            if k == 99:
                output.extend(fit(self.read(f[7], depth + 1), f))
            elif k in (1, 2, 3, 4, 6, 7):
                n = {1: 2, 2: 3, 3: 3, 4: 3, 6: 4, 7: 4}[k]
                pts = tuple((int(f[i]), int(f[i + 1])) for i in range(3, 3 + 2 * n, 2))
                output.append(Segment(k, int(f[1]) % 100, int(f[2]) % 100, pts))
            elif k or int(f[1]):
                raise ValueError('special transform ' + word)
        if not output:
            raise ValueError('no ink')
        return tuple(output)

    def get(self, ch):
        for key in names(ch):
            if key in self.data:
                try:
                    return key, self.read(key)
                except ValueError:
                    pass
        raise ValueError('no usable skeleton for ' + ch)
