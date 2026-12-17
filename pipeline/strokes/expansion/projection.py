"""Check a visually inspected composition against full donor codes and the target schedule."""

import argparse
import json
from pathlib import Path

from consensus import projected_variants, reconstruct
from corrections import feature_matches, preserved, reviewed
from quality import classes, ink
from references import HERE, Inputs, build
from viewer import load


def check(tracer, engine, c, drawing, row):
    inputs = tracer.inputs
    code = row['code']
    if (
        not row.get('parts')
        or row['method'] not in ('compose', 'variant')
        or set(row['flags']) - {'layout', 'order', 'unihan', 'regional'}
        or code not in inputs.refs[c]
        or (inputs.wu.get(c) and code not in inputs.wu[c])
    ):
        return
    comparison = tracer.comp.check(c, row)
    if comparison not in ('exact', 'nested', 'equivalent'):
        return
    plan = reconstruct(row)
    donors = projected_variants(inputs, engine.corpus, row, plan)
    if not donors:
        return
    spatial = tracer.rel.check(c, drawing['medians'])
    if not spatial or spatial[1] or ink(drawing):
        return
    features = tracer.comp.expand(c, 'G')
    checks = []
    for k, (a, b) in enumerate(plan.order):
        p = plan.parts[a][0]
        if p.donor == c:
            return
        idx = p.indices[b]
        raw = engine.corpus[p.donor]['medians'][idx]
        placed = drawing['medians'][k]
        if not preserved(raw, placed):
            return
        if code[k] in classes(raw):
            checks.append('donor')
        elif code[k] in classes(placed):
            checks.append('placed')
        elif feature_matches(features[k], raw):
            checks.append('feature')
        elif reviewed().get((p.donor, idx)) == code[k]:
            checks.append('review')
        else:
            return
    return {
        'comparison': comparison,
        'projection': donors,
        'directions': checks,
        'spatial': spatial[0],
        'unresolved_by_position': len(spatial[2]),
    }


def batch(inputs, folder):
    from approve import holds
    from compose import Composer, geometry_corpus
    from contact import sheets
    from trace_order import TraceCheck

    ledger = load(folder / 'ledger.json.gz')
    data = load(folder / 'drafts.json.gz')
    live = load(HERE / 'released.json.gz')['records']
    engine = Composer(inputs, geometry_corpus(inputs))
    tracer = TraceCheck(inputs)
    selected = {}
    for ch in sorted(inputs.gaps - live.keys() - holds(ledger).keys()):
        result = check(tracer, engine, ch, data[ch], ledger[ch])
        if result:
            selected[ch] = result
    print(len(selected), 'candidates', flush=True)
    out = folder / 'projection'
    out.mkdir(exist_ok=True)
    (out / 'index.json').write_text(json.dumps(selected, ensure_ascii=False))
    sheets(folder, inputs.babel.parent, out, list(selected))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    args = parser.parse_args()
    batch(Inputs(args.animator, args.sources), args.folder)
