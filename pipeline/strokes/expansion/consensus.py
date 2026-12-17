"""Additional acceptance checks for composed records with directly identified parts.

The donor and target comparisons use the same stroke vocabulary. Geometry is
also compared with a real, separately drawn font when one is available.
"""

from functools import lru_cache

import cv2
import freetype
import numpy as np
from compose import Part, Plan
from corrections import fine_confirmation
from quality import best_code, polygon


def donor_projection(inputs, corpus, plan):
    """Read each donor's full character code, then take the assigned subsequence."""
    parts = []
    for p, _ in plan.parts:
        ref = inputs.refs.get(p.donor, ())
        code, errors = best_code(corpus[p.donor]['medians'], ref)
        if not code:
            return '', False
        parts.append((''.join(code[i] for i in p.indices), not set(errors).intersection(p.indices)))
    return ''.join(parts[i][0][j] for i, j in plan.order), all(ok for code, ok in parts)


def agreement(engine, ch, record, row, plan):
    if row['flags'] or row['mean'] is None or row['mean'] > 6.5 or row['d95'] > 16:
        return False
    tree = engine.trees[ch]
    if tree[0] not in '⿰⿱' or tree[1] != record['components'] or not engine.geometry(ch):
        return False
    for part, box in plan.parts:
        if part.donor not in engine.inputs.base or part.donor == ch:
            return False
        original = engine.outline_box(part)
        for k in (0, 2):
            factor = (box[k + 1] - box[k]) / (original[k + 1] - original[k])
            if factor < 0.38 or factor > 1.75:
                return False
    projected, directional = donor_projection(engine.inputs, engine.corpus, plan)
    return directional and row['code'] == projected


def corroborated(inputs, ch, row, comparison):
    # An eligible result already has donor, direction, geometry and ink checks.
    # Require an unambiguous order plus a second Chinese table and a UKai match.
    return bool(
        comparison
        and comparison[0] <= 3.5
        and comparison[1] <= 10
        and len(set(inputs.refs[ch])) == 1
        and row['code'] in inputs.wu.get(ch, ())
    )


def proof(engine, ch, record, row, plan, font, second, comparator):
    if row['method'] not in ('compose', 'variant') or set(row['flags']) - {'unihan', 'order'}:
        return None
    inputs = engine.inputs
    evidence = {
        'glyphwiki': [row['mean'], row['d95']],
        'parts': row['parts'],
        'order': row['order'],
        'wu': row['code'],
    }
    if (
        row['method'] == 'compose'
        and not row.get('donor_confirmed')
        and agreement(engine, ch, record, row, plan)
    ):
        comparison = font.match(ch, record)
        if corroborated(inputs, ch, row, comparison):
            return dict(evidence, ukai=comparison, policy='two-part-v1')
    comparison = second.match(ch, record)
    if row['method'] == 'compose' and structural(engine, ch, record, row, plan, comparison):
        return dict(evidence, babel=comparison, policy='two-part-v2')
    match = comparator.check(ch, row)
    if match == 'sequence':
        from crosscheck import contextual_cart

        if contextual_cart(comparator, ch, row):
            evidence['context'] = (
                'Left-hand 车 in 轮, 转, 轨 and 轻. Upright before the final rising stroke (1521). Standalone 车 has order 1512.'
            )
            match = 'equivalent'
    if row['code'] not in inputs.wu.get(ch, ()):
        evidence.pop('wu')
    corrected = fine_confirmation(engine, ch, row, plan, comparator, match)
    if corrected.get('confirmed'):
        evidence['confirmed'] = corrected['confirmed']
    chosen = display_form(engine, ch, corrected, match)
    if chosen.get('display'):
        evidence['display'] = chosen['display']
    if corroborate_occurrences(engine, ch, chosen, plan, comparison, match):
        return dict(evidence, babel=comparison, policy='occurrences-v1', comparison=match)
    if match in ('exact', 'equivalent', 'nested') and not chosen['flags']:
        uk = font.match(ch, record)
        if (
            uk
            and uk[0] <= 3.5
            and uk[1] <= 10
            and corroborate_occurrences(engine, ch, chosen, plan, uk, match)
        ):
            return dict(evidence, ukai=uk, policy='occurrences-v1', comparison=match)
    spatial = spatial_evidence(engine, ch, record, corrected, plan, comparison, match, comparator)
    if spatial:
        return evidence | spatial | {'babel': comparison}
    return None


def normalized(image):
    x, y, w, h = cv2.boundingRect(image)
    if not w or not h:
        raise ValueError('empty outline')
    return cv2.resize(image[y : y + h, x : x + w], (128, 128), interpolation=cv2.INTER_AREA)


class FontCheck:
    """Use UKai only as an external test. No font tables are copied into output."""

    def __init__(self, path):
        self.font = freetype.Face(str(path), index=0)
        self.font.set_pixel_sizes(0, 256)
        self.render = lru_cache(maxsize=16384)(self.render)

    def render(self, ch):
        if not self.font.get_char_index(ord(ch)):
            return None
        self.font.load_char(ch, freetype.FT_LOAD_RENDER | freetype.FT_LOAD_NO_HINTING)
        bitmap = self.font.glyph.bitmap
        pixels = np.asarray(bitmap.buffer, dtype=np.uint8).reshape(bitmap.rows, bitmap.pitch)
        return normalized(pixels[:, : bitmap.width]) if pixels.any() else None

    def match(self, ch, record):
        target = self.render(ch)
        if target is None:
            return None
        candidate = np.zeros((256, 256), np.uint8)
        for path in record['strokes']:
            cv2.fillPoly(candidate, polygon(path), 255)
        a, b = normalized(candidate) > 100, target > 100

        def diff(p, q):
            distances = cv2.distanceTransform((~q).astype(np.uint8), cv2.DIST_L2, 5)[p]
            return float(distances.mean()), float(np.quantile(distances, 0.95))

        fwd, back = diff(a, b), diff(b, a)
        return [round(max(x, y), 3) for x, y in zip(fwd, back)]


def reconstruct(row):
    return Plan(
        [(Part(label, donor, tuple(ids)), tuple(box)) for label, donor, ids, box in row['parts']],
        [tuple(index) for index in row['order']],
    )


def structural(engine, ch, record, row, plan, comparison):
    """Independent checks for two-part characters without a close UKai reference."""
    if row['flags'] or not comparison or comparison[0] > 3.5 or comparison[1] > 10:
        return False
    if row['mean'] is None or row['mean'] > 6.5 or row['d95'] > 16:
        return False
    op, labels = engine.trees[ch]
    if op not in ('⿰', '⿱') or labels != record['components'] or len(plan.parts) != 2:
        return False
    if len(set(engine.inputs.refs[ch])) != 1 or row['code'] not in engine.inputs.wu.get(ch, ()):
        return False
    for p, box in plan.parts:
        if p.donor not in engine.inputs.base or p.donor == ch:
            return False
        original = engine.outline_box(p)
        for k in (0, 2):
            factor = (box[k + 1] - box[k]) / (original[k + 1] - original[k])
            if factor < 0.38 or factor > 1.75:
                return False
    projected, _ = donor_projection(engine.inputs, engine.corpus, plan)
    return projected == row['code']


def corroborate_occurrences(engine, ch, row, plan, comparison, crosscheck):
    """Require exact agreement on scheduled occurrences and fine donor features."""
    if crosscheck not in ('exact', 'equivalent', 'nested') or row['flags'] or not comparison:
        return False
    if (
        comparison[0] > 4.25
        or comparison[1] > 12
        or row['mean'] is None
        or row['mean'] > 6.5
        or row['d95'] > 16
    ):
        return False
    other = engine.inputs.wu.get(ch, ())
    if other and row['code'] not in other:
        return False
    for part, box in plan.parts:
        if not chinese_donor(engine.inputs, part) or part.donor == ch:
            return False
        original = engine.outline_box(part)
        for k in (0, 2):
            factor = (box[k + 1] - box[k]) / (original[k + 1] - original[k])
            if not 0.32 <= factor <= 1.75:
                return False
    return donor_projection(engine.inputs, engine.corpus, plan)[0] == row['code']


def display_form(engine, ch, row, match):
    # A single Unihan total can differ from the mainland stroke sequence.
    # Record the original total and retain the discrepancy in the raw ledger.
    if row['flags'] != ['unihan'] or match != 'exact':
        return row
    wu = engine.inputs.wu.get(ch, ())
    if row['code'] not in wu or row['code'] not in engine.inputs.refs[ch]:
        return row
    return dict(row, flags=[], display='G form with matching Rime, Wu and component order')


def projected_variants(inputs, corpus, row, plan):
    """For each occurrence select an attested, length-matched donor sequence."""
    parts = []
    for i, (part, _) in enumerate(plan.parts):
        n = len(corpus[part.donor]['medians'])
        positions = [None] * len(part.indices)
        for k, (a, b) in enumerate(plan.order):
            if i == a:
                positions[b] = row['code'][k]
        valid = [
            code
            for code in inputs.refs.get(part.donor, ())
            if len(code) == n and [code[j] for j in part.indices] == positions
        ]
        if not valid:
            return None
        parts.append(min(valid))
    return parts


def chinese_donor(inputs, p):
    if p.donor in inputs.base:
        return True
    for lang in ('ZhHans', 'ZhHant'):
        row = inputs.acjk[lang].get(p.donor)
        if row:
            return p.donor == p.label and tuple(range(len(row['medians']))) == tuple(p.indices)
    return False


def spatial_evidence(engine, ch, record, row, plan, comparison, match, comparator):
    """Confirm every same-class pair for a variant or an alternate donor source."""
    inputs = engine.inputs
    if match not in ('exact', 'equivalent', 'nested') or not comparison:
        return None
    if row['flags'] not in ([], ['unihan']) or row['code'] not in inputs.wu.get(ch, ()):
        return None
    if (
        comparison[0] > 4.25
        or comparison[1] > 12
        or row['mean'] is None
        or row['mean'] > 6.5
        or row['d95'] > 16
    ):
        return None
    for p, box in plan.parts:
        if p.donor == ch or not chinese_donor(inputs, p):
            return None
        before = engine.outline_box(p)
        if any(
            not 0.32 <= (box[i + 1] - box[i]) / (before[i + 1] - before[i]) <= 1.75 for i in (0, 2)
        ):
            return None
    codes = projected_variants(inputs, engine.corpus, row, plan)
    if not codes:
        return None
    from spatial_check import Relations

    if not hasattr(comparator, 'relations'):
        comparator.relations = Relations(comparator)
    test = comparator.relations.check(ch, record['medians'])
    if not test or not test[0] or test[1] or test[2]:
        return None
    result = {
        'pairs': test[0],
        'projection': codes,
        'policy': 'spatial-v1',
        'comparison': match,
        'wu': row['code'],
    }
    if row['flags']:
        result['display'] = (
            'Selected order confirmed by Rime, Wu, all component features and same-class positions'
        )
    return result
