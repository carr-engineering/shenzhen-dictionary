"""Read an independently published decomposition for comparison only.

No upstream implementation is executed and no reference shapes are exported.
"""

import hashlib
import json
import tarfile
import zlib
from functools import lru_cache

PACKAGE = '0a03371d00535b88030fc3b85171683bec93b28469c2a07590ce6ce77a0b2ee7'


def number(name):
    if name in ('横', '提'):
        return '1'
    if name in ('竖', '竖钩'):
        return '2'
    if name in ('撇', '平撇'):
        return '3'
    if name in ('点', '平点', '捺', '平捺', '挑捺'):
        return '4'
    if name == '特殊笔画':
        return '?'
    return '5'


def explicit_interleave(model):
    # In a mixed frame the first run gives the insertion position. Require
    # an explicit, identical split and verify that merge consumes every stroke.
    if 'mix' not in model:
        return True
    return (
        model.get('order')
        == [
            {'index': 0, 'strokes': model['mix']},
            {'index': 1, 'strokes': 0},
            {'index': 0, 'strokes': 0},
        ]
        and len(model.get('operandList', ())) == 2
        and model['mix'] > 0
    )


def merge(parts, schedule):
    if not schedule:
        return tuple(item for part in parts for item in part)
    remainder = [list(p) for p in parts]
    result = []
    for run in schedule:
        i, n = run['index'], run['strokes']
        n = n or len(remainder[i])
        if n > len(remainder[i]) or n < 0:
            raise ValueError('invalid run')
        result.extend(remainder[i][:n])
        del remainder[i][:n]
    if any(remainder):
        raise ValueError('unused strokes')
    return tuple(result)


class Comparator:
    def __init__(self, path):
        if hashlib.sha256(path.read_bytes()).hexdigest() != PACKAGE:
            raise ValueError('unexpected comparator')
        with tarfile.open(path) as archive:
            packed = archive.extractfile('package/dist/data/repertoire.json.deflate').read()
        data = json.loads(zlib.decompress(packed))
        self.models = {c: r['glyphs'] for c, r in data.items()}
        self.expand = lru_cache(maxsize=262144)(self.expand)

    def model(self, ch, region):
        options = self.models[ch]
        selected = next((g for g in options if region in g.get('tags', ())), options[0])
        # The pinned 弔 model has a dangling fourth reference to three-stroke 弓.
        # Rime and Wu use 515 for 弓, 5152 for 弔 and 4351523 for 弟.
        # Keep the model's own final vertical and no nonexistent source stroke.
        if ch == '弔' and selected.get('source') == '弓':
            strokes = selected['strokes']
            if (
                len(strokes) != 5
                or [s.get('index') for s in strokes] != [0, 1, 2, 3, None]
                or strokes[-1]['feature'] != '竖'
                or len(self.expand('弓', region)) != 3
            ):
                raise ValueError('changed 弔 model')
            return dict(selected, strokes=strokes[:3] + strokes[4:])
        return selected

    def expand(self, ch, region):
        g = self.model(ch, region)
        if not explicit_interleave(g):
            raise ValueError('uninterpreted mixture')
        if g['type'] == 'identity':
            return self.expand(g['source'], region)
        if 'strokes' in g:
            return tuple(
                self.expand(g['source'], region)[s['index']]
                if s['feature'] == 'reference'
                else s['feature']
                for s in g['strokes']
            )
        return merge([self.expand(c, region) for c in g['operandList']], g.get('order'))

    def partition(self, ch, region, donors):
        # Find the frontier of the independent decomposition with the same
        # component occurrences as the drawing. A child may itself be split.
        # A leaf must agree on all stroke features, including hooks and folds.
        def visit(label, start, ancestors):
            if start >= len(donors) or label in ancestors or len(ancestors) > 14:
                return None
            features = self.expand(label, region)
            if tuple(donors[start]) == features:
                return start + 1, tuple((start, j) for j in range(len(features)))
            model = self.model(label, region)
            if model['type'] == 'identity':
                return visit(model['source'], start, ancestors | {label})
            if not model.get('operandList') or len(features) <= len(donors[start]):
                return None
            groups = []
            for child in model['operandList']:
                result = visit(child, start, ancestors | {label})
                if result is None:
                    return None
                start, group = result
                groups.append(group)
            return start, merge(groups, model.get('order'))

        result = visit(ch, 0, set())
        if result and result[0] == len(donors):
            return result[1]
        return None

    def check(self, ch, row, region='G'):
        """Compare against the target plus each donor's fine-grained stroke features."""
        try:
            features = self.expand(ch, region)
            sequence = ''.join(map(number, features))
        except (ValueError, IndexError, KeyError, RecursionError):
            return 'unknown'
        if len(sequence) != row['strokes']:
            return 'count'
        if sequence != row['code']:
            return 'sequence'
        if not row.get('parts'):
            return 'code'
        try:
            donors = []
            for label, donor, ids, box in row['parts']:
                source = self.expand(donor, region)
                donors.append([source[i] for i in ids])
            if tuple(donors[i][j] for i, j in row['order']) != features:
                return 'code'
            g = self.model(ch, region)
            children = g.get('operandList', [])
            if len(children) != len(donors):
                order = self.partition(ch, region, donors)
                if order and order == tuple(map(tuple, row['order'])):
                    return 'nested'
                return 'features'
            named = children == [p[0] for p in row['parts']]
            if not named and any(
                tuple(v) != self.expand(c, region) for v, c in zip(donors, children)
            ):
                return 'features'
            groups = [
                [(i, j) for j in range(len(self.expand(label, region)))]
                for i, label in enumerate(g['operandList'])
            ]
            order = merge(groups, g.get('order'))
            if order != tuple(map(tuple, row['order'])):
                return 'schedule'
            return 'exact' if named else 'equivalent'
        except (ValueError, IndexError, KeyError, RecursionError):
            return 'code'


def contextual_cart(comparator, ch, row):
    """Validate the left radical form of 车 when the model used standalone 车.

    Require agreement of four independently expanded positional exemplars
    and an unmodified right-hand side. This check applies to one slot only.
    """
    parts = row.get('parts', [])
    if len(parts) != 2 or parts[0][0:2] != ['车', '轮'] or list(parts[0][2]) != [0, 1, 2, 3]:
        return False
    if not row['code'].startswith('1521'):
        return False
    try:
        model = comparator.model(ch, 'G')
        if model.get('operator') != '⿰' or model.get('order') or model['operandList'][0] != '车':
            return False
        original = comparator.expand(ch, 'G')
        forms = {comparator.expand(c, 'G')[:4] for c in '轮转轨轻'}
        if len(forms) != 1 or ''.join(map(number, original[:4])) != '1512':
            return False
        corrected = next(iter(forms)) + original[4:]
        if ''.join(map(number, corrected)) != row['code']:
            return False
        rhs = parts[1]
        donor = comparator.expand(rhs[1], 'G')
        if tuple(donor[j] for j in rhs[2]) != corrected[4:]:
            return False
        return list(map(tuple, row['order'])) == [
            (i, j) for i, p in enumerate(parts) for j in range(len(p[2]))
        ]
    except (KeyError, IndexError, ValueError, RecursionError):
        return False
