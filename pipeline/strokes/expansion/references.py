"""Load pinned data for the offline generator. Production uses the reviewed subset only."""

import csv
import gzip
import hashlib
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE.parent / 'experiment'), str(HERE.parent)]
import benchmark
import build
from skeleton import Shapes, subset

ANIMCJK = '5bcfadee2ecdea8f87bea22fef6985017b116191'
RIME = 'f82e1d854e8bed022a743e6bbdeb798b6193ce07'
WU = '9fda75e04642ea9aec17afa0434c91b2fd6a90df'
UKAI = 'usr/share/fonts/truetype/arphic/ukai.ttc'
SKELETONS = HERE / 'skeletons.json.gz'
GLYPHWIKI = '1b430fc71766d5481dc9855a212a7799c6a0a4d3114ca8e13489f6297e6bdf42'
FILES = {
    'BabelStoneHan.ttf': 'd8bb747b3fdccd84a60bd0aa56bb90937270d0bd15f1101cd8f2a5a3709dd0a3',
    'order.tsv': '6fd0eb71a25d9e5387702a523df2e14312fd8f853d8a321ed7dc0f1db2c9e169',
    UKAI: 'cfc758e69386a21bade8cb3b373fda20d7f2fac6e8904ced2ded98588b63e274',
    'graphicsZhHans.txt': 'bb8fb4e896b3148fd90d459febb8e86b0973925667e96de0d914b47989853656',
    'graphicsZhHant.txt': '0ef2ff93d3b9724b6bb12d2d8c805bf075e911bd0c11e69b774339808e02c7c8',
    'graphicsJa.txt': '60d53220b3b09935c912a8cf1b7d3ba256af0803b7b0abb3b1bb1ba5f1c3e795',
    'stroke.dict.yaml': 'b3e93dce89c185f45c3d6e189b86b3a8626913352cc85e1094c786579a665791',
}


def verify(path, expected):
    if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
        raise ValueError(f'Unexpected data for {path}')


def load_base(animator):
    sys.path.insert(0, str(animator.resolve() / 'strokes/tools'))
    import generate_stroke_data as codec

    raw = gzip.decompress(codec.SOURCE.read_bytes())
    if (
        hashlib.sha256(raw).hexdigest()
        != 'd6db1e36007c41b2d68132975bfc132a64f50b9ceae4254730918ba8ea3d5ced'
    ):
        raise ValueError('Unexpected animator fixture')
    corpus = json.loads(raw)
    with (build.HERE / 'characters.tsv').open(encoding='utf-8') as stream:
        corpus.update(build.generate(codec, corpus, csv.DictReader(stream, delimiter='\t')))
    return codec, corpus


def animcjk(filename):
    """Convert the compact SVG separators to the animator's canonical form."""
    data = {}
    for line in filename.read_text(encoding='utf-8').splitlines():
        if not line.strip():
            continue
        row = json.loads(line)
        ch = row['character']
        paths = [
            ' '.join(re.sub(r'([MLCQZ])', r' \1 ', s.replace(',', ' ')).split())
            for s in row['strokes']
        ]
        if ch in data or len(paths) != len(row['medians']):
            raise ValueError(ch)
        data[ch] = {
            'strokes': paths,
            'medians': row['medians'],
            'components': [],
            'strokeComponents': [None] * len(paths),
        }
    return data


def load_shapes(sources, targets=None):
    # The live GlyphWiki dump changes daily. Reuse the archived transitive closure.
    verify(SKELETONS, '58ab3e687c0a58accfdf81b077db9a6aa8f88c6a99dec9acd568e516520ef1ca')
    with gzip.open(SKELETONS) as stream:
        saved = json.load(stream)
    if saved['source'] != GLYPHWIKI:
        raise ValueError('unexpected GlyphWiki source')
    if targets and targets - set(saved['targets']):
        return Shapes(subset(sources / 'glyph.tar.gz', targets, sources / 'subset.gz'))
    return Shapes(saved['records'])


def read_wu(path):
    # Use only the two sequence columns. The last column is a sorting hint.
    with path.open(encoding='utf-8', newline='') as f:
        return {
            r[1]: tuple(v for v in r[4:6] if v and set(v) <= set('12345'))
            for r in csv.reader(f, delimiter='\t')
        }


class Inputs:
    def __init__(self, animator, sources):
        self.codec, self.base = load_base(animator)
        for name, digest in FILES.items():
            verify(sources / name, digest)
        self.spatial = benchmark.trees()
        self.traditional = benchmark.traditional_forms()
        self.refs = benchmark.read_rime(sources / 'stroke.dict.yaml')
        self.totals = benchmark.packs.load_unihan()[1]
        self.targets = benchmark.headwords()['all']
        self.gaps = self.targets - self.base.keys()
        self.acjk = {s: animcjk(sources / f'graphics{s}.txt') for s in ('ZhHans', 'ZhHant', 'Ja')}
        self.wu = read_wu(sources / 'order.tsv')
        self.ukai = sources / UKAI
        self.babel = sources / 'BabelStoneHan.ttf'
        self.shapes = load_shapes(sources, self.targets | self.base.keys())

    def options(self, ch):
        for lang in ('ZhHans', 'ZhHant', 'Ja'):
            if ch in self.acjk[lang]:
                yield lang, self.acjk[lang][ch]
