"""Confirm stroke positions inside named components using independent directed drawings."""

import numpy as np
from correspondence import named_parts
from quality import classes
from references import benchmark


def normalized(lines):
    # Use one shared transform for all strokes, independent of their order.
    a = np.stack([benchmark.sample(m) for m in lines])
    start = a.min(axis=(0, 1))
    span = a.max(axis=(0, 1)) - start
    if min(span) < 45:
        return
    return (a - start) / span * 900


def confirmed(lines, other):
    """Both drawings must independently pick the same partner with a margin."""
    if len(lines) != len(other) or len(lines) < 2:
        return False
    a, b = normalized(lines), normalized(other)
    if a is None or b is None:
        return False
    costs = np.linalg.norm(a[:, None] - b[None, :], axis=3).mean(axis=2)
    diagonal = costs.diagonal().copy()
    if diagonal.mean() > 85 or diagonal.max() > 165:
        return False
    np.fill_diagonal(costs, np.inf)
    return bool(np.all(diagonal + 18 <= np.minimum(costs.min(axis=0), costs.min(axis=1))))


def resolve(inputs, comp, ch, lines, code, unresolved):
    remaining = list(unresolved)
    matches = []
    if not remaining:
        return remaining, matches
    for label, indices in sorted(named_parts(comp, ch), key=lambda pair: len(pair[1])):
        if label == ch or not any(i in indices and j in indices for i, j in remaining):
            continue
        ids = sorted(indices)
        local = ''.join(code[i] for i in ids)
        if local not in inputs.refs.get(label, ()) or (
            inputs.wu.get(label) and local not in inputs.wu[label]
        ):
            continue
        for source, library in [
            ('base', inputs.base),
            ('ZhHans', inputs.acjk['ZhHans']),
            ('ZhHant', inputs.acjk['ZhHant']),
        ]:
            if label not in library:
                continue
            reference = library[label]['medians']
            if len(reference) != len(ids) or any(
                k not in classes(m) for m, k in zip(reference, local)
            ):
                continue
            if not confirmed([lines[i] for i in ids], reference):
                continue
            remaining = [(i, j) for i, j in remaining if i not in indices or j not in indices]
            matches.append([source, label, ids])
            break
        if not remaining:
            break
    return remaining, matches
