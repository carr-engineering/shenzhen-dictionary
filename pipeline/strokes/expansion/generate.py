# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.5","scipy==1.18.1","pillow==13.0.0","opencv-python-headless==5.1.0.95"]
# ///
"""Build a non-publishing draft set, including the reference and outcome for each character."""

import argparse
import gzip
import hashlib
import json
from collections import Counter
from functools import lru_cache
from pathlib import Path

from compose import Composer, geometry_corpus
from corrections import original_indices, reconcile, refit
from engine import Part, Plan, Unsupported
from fitting import fit_boxes
from quality import best_code, ink, reference_mask, skeleton_distance, weak_joins, weights, severity
from references import HERE, Inputs, benchmark, build
from skeleton import names
from trajectory import draw
from variants import BIANG, balance, biang


def serialized(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode()


def save_json(path, value):
    path.write_bytes(gzip.compress(serialized(value), compresslevel=6, mtime=0))


def digest(record):
    return hashlib.sha256(serialized(record)).hexdigest()


def assessment(inputs, ch, record, mask):
    n = len(record['medians'])
    code, errors = best_code(record['medians'], inputs.refs[ch])
    flags = []
    if n != inputs.totals.get(ch, 1 if ch == '〇' else None):
        flags.append('unihan')
    if not code:
        flags.append('count')
    elif errors:
        flags.append('order')
    d95 = None
    if mask is not None:
        mean, d95 = skeleton_distance(record, mask)
        if mean > 7 or d95 > 18:
            flags.append('layout')
    else:
        mean = None
    return {
        'strokes': n,
        'code': code,
        'errors': list(errors),
        'flags': flags,
        'mean': mean,
        'd95': d95,
    }


def description(plan):
    return {
        'parts': [[p.label, p.donor, p.indices, b] for p, b in plan.parts],
        'order': plan.order,
    }


def drafts(inputs, engine, ch):
    if ch=='枅':
        import compatibility
        plan=compatibility.plan()
        yield 'compatibility',engine.render(plan,build.transform,inputs.codec),plan
        return
    if ch in BIANG:
        plan = biang(ch, engine.predict(ch))
        yield (
            'recipe',
            balance(engine.render(plan, build.transform, inputs.codec), inputs.codec),
            plan,
        )
        return
    for lang, rec in inputs.options(ch):
        yield lang, rec, None
    try:
        plan = engine.predict(ch)
    except Unsupported:
        return
    # Keep the previously reviewed right components from 再 and 麥. Their
    # original medians already follow the selected order and fit these slots.
    if ch in '㘱㴂䋱騋鯠':
        label, donor, ids = ('冉', '再', range(1, 6)) if ch in '㘱㴂' else ('來', '麥', range(8))
        if len(plan.parts) != 2 or plan.parts[1][0].label != label:
            raise ValueError(f'{ch} reviewed component changed')
        left, box = plan.parts[0]
        if ch in '䋱鯠':
            left = Part(left.label, '緲' if ch == '䋱' else '鰹', tuple(range(len(left.indices))))
        plan = Plan([(left, box), (Part(label, donor, tuple(ids)), plan.parts[1][1])], plan.order)
        yield 'variant', engine.render(plan, build.transform, inputs.codec), plan
        return
    yield 'compose', engine.render(plan, build.transform, inputs.codec), plan
    for alt in engine.matched(ch, plan):
        yield 'variant', engine.render(alt, build.transform, inputs.codec), alt


def trace_variants(inputs, ch):
    seen = set()
    for key in names(ch):
        try:
            strokes = inputs.shapes.read(key)
        except ValueError:
            continue
        if strokes in seen:
            continue
        seen.add(strokes)
        try:
            record = draw(strokes)
        except ValueError:
            continue
        yield key, record


@lru_cache(maxsize=1)
def layout_decisions():
    # Store the decision and original fingerprint. Recompute the layout on replay.
    return json.loads((HERE / 'adjustments.json').read_text(encoding='utf-8'))


@lru_cache(maxsize=1)
def substitutions():
    return json.loads((HERE / 'substitutions.json').read_text(encoding='utf-8'))


@lru_cache(maxsize=1)
def trace_reviews():
    return json.loads((HERE / 'trace-review.json').read_text(encoding='utf-8'))


def reviewed_trace(inputs, ch, previous, original):
    from trace_order import variants

    decision = trace_reviews()[ch]
    if previous != decision['before']:
        raise ValueError(f'{ch} stale trajectory decision')
    if decision.get('search'):
        from search import replay
        candidates=replay(inputs,ch,decision)
    else:
        candidates=variants(inputs,ch)
    for record, spec in candidates:
        if spec.get('segments') != decision.get('segments'):
            continue
        if 'permutation' in decision:
            from alternatives import hypotheses, reorder

            if spec['code'] != decision['code'] or decision['permutation'] not in hypotheses(
                original, record['medians'], spec['code']
            ):
                continue
            record, spec = reorder(record, spec, decision['permutation'])
        if not all(decision[k] == v for k, v in spec.items()):
            continue
        if decision.get('brushes'):
            from nibs import apply

            if any(k and k[0] == ch for k in decision['brushes']):
                raise ValueError('self donor')
            record = apply(inputs, record, decision['brushes'])
            spec['brushes'] = decision['brushes']
        if digest(record) != decision['after'] or ink(record):
            raise ValueError(f'{ch} changed trajectory')
        n = len(spec['order'])
        expected = inputs.totals.get(ch)
        flags = ['skeleton']
        if n != expected:
            flags.append('unihan')
        return record, {
            'method': 'trajectory',
            'hanzi': ch,
            'skeleton': spec['key'],
            'trajectory': spec,
            'strokes': n,
            'code': spec['code'],
            'sha256': digest(record),
            'flags': flags,
            'unihan': expected,
            'errors': [],
            'mean': None,
            'd95': None,
            'refs': inputs.refs[ch],
            'wu': inputs.wu.get(ch, ()),
        }
    raise ValueError(f'{ch} missing trajectory')


@lru_cache(maxsize=1)
def ink_reviews():
    return json.loads((HERE / 'ink-review.json').read_text(encoding='utf-8'))


@lru_cache(maxsize=1)
def weight_reviews():
    return json.loads((HERE / 'weight-review.json').read_text(encoding='utf-8'))


def select(inputs, engine, ch):
    ref_name, ref = inputs.shapes.get(ch)
    mask = reference_mask(ref)
    choices = []
    for source, rec, plan in drafts(inputs, engine, ch):
        checks = assessment(inputs, ch, rec, mask)
        # Preserve authored Chinese animation when supported by both references.
        if source in ('ZhHans', 'ZhHant') and not checks['flags']:
            choices = [(source, rec, plan, checks)]
            break
        choices.append((source, rec, plan, checks))
        if source in ('compose', 'variant') and not checks['flags']:
            break

    def penalty(choice):
        src, _rec, _plan, row = choice
        return (
            'count' in row['flags'],
            len(row['errors']),
            'unihan' in row['flags'],
            'layout' in row['flags'],
            src == 'Ja',
            row['mean'],
        )

    if not choices:
        for key, rec in trace_variants(inputs, ch):
            choices.append((key, rec, None, assessment(inputs, ch, rec, None)))
    if not choices:
        raise ValueError(f'Cannot form even a review candidate for {ch}')
    source, record, plan, result = min(choices, key=penalty)
    checks = ink(record)
    if plan and 'collision' in checks:
        improvement = refit(
            engine, ch, plan, lambda p: engine.render(p, build.transform, inputs.codec)
        )
        if improvement:
            fitted, rec = improvement
            review = assessment(inputs, ch, rec, mask)
            if not set(review['flags']) - set(result['flags']) and len(review['errors']) <= len(
                result['errors']
            ):
                plan, record, result = fitted, rec, review
                result['refit'] = True
                checks = ink(record)
    if ch in layout_decisions():
        original = digest(record)
        if original != layout_decisions()[ch]['before'] or not plan:
            raise ValueError(f'{ch} stale fitting decision')
        boxes = fit_boxes(record, [b for _, b in plan.parts], mask)
        plan.parts = [(p, b) for (p, _), b in zip(plan.parts, boxes)]
        record = engine.render(plan, build.transform, inputs.codec)
        if digest(record) != layout_decisions()[ch]['after']:
            raise ValueError(f'{ch} layout changed')
        result = assessment(inputs, ch, record, mask)
        result['fitted_from'] = original
        checks = ink(record)
    if ch in substitutions():
        from consensus import reconstruct

        change = substitutions()[ch]
        if not plan or digest(record) != change['before']:
            raise ValueError(f'{ch} stale donor substitution')
        revised = reconstruct(change)
        if [(p.label, b) for p, b in plan.parts] != [(p.label, b) for p, b in revised.parts]:
            raise ValueError(f'{ch} substitution changed layout')
        if any(
            p.donor == ch
            or p not in engine.candidates(p.label, engine.trees[ch][0], i)
            and p != plan.parts[i][0]
            for i, (p, _) in enumerate(revised.parts)
        ):
            raise ValueError(f'{ch} invalid donor')
        record = engine.render(revised, build.transform, inputs.codec)
        if digest(record) != change['after']:
            raise ValueError(f'{ch} substitution changed')
        plan, source = revised, 'variant'
        result = assessment(inputs, ch, record, mask)
        result['substituted_from'] = change['before']
        checks = ink(record)
    if ch in ink_reviews():
        from packing import fit_ink

        decision = ink_reviews()[ch]
        if not plan or digest(record) != decision['before']:
            raise ValueError(f'{ch} stale component fit')
        boxes = fit_ink(record, [b for _, b in plan.parts], mask)
        plan.parts = [(p, b) for (p, _), b in zip(plan.parts, boxes)]
        record = engine.render(plan, build.transform, inputs.codec)
        if digest(record) != decision['after']:
            raise ValueError(f'{ch} changed fit')
        result = assessment(inputs, ch, record, mask)
        result['ink_fit'] = decision
        checks = ink(record)
        source = 'variant'
    if ch in weight_reviews():
        from weight import balance

        change = weight_reviews()[ch]
        if not plan or digest(record) != change['before']:
            raise ValueError(f'{ch} stale pressure decision')
        record = balance(record, inputs.codec)
        if not record or digest(record) != change['after']:
            raise ValueError(f'{ch} pressure adjustment changed')
        checks = ink(record)
        result['pressure_from'] = change['before']
    if plan:
        reconcile(engine, plan, record, result)
    result['flags'].extend(checks)
    if source.startswith('u'):
        result['flags'].append('skeleton')
    if source == 'Ja' or (
        plan
        and any(
            p.donor not in inputs.base
            and p.donor not in inputs.acjk['ZhHans']
            and p.donor not in inputs.acjk['ZhHant']
            for p, _ in plan.parts
        )
    ):
        result['flags'].append('regional')
    if source == 'recipe':
        if result['code'] != BIANG[ch][1] or result['code'] not in inputs.wu[ch]:
            raise ValueError(f'{ch} recipe disagrees with Chinese reference')
        if 'unihan' in result['flags']:
            result['flags'].remove('unihan')
            result['variant_note'] = (
                'Three-stroke 辶. Order follows Rime and Wu, distinct from the traditional Commons mnemonic.'
            )
    result.update(
        hanzi=ch,
        method=source,
        skeleton=ref_name,
        unihan=inputs.totals.get(ch),
        refs=inputs.refs[ch],
        wu=inputs.wu.get(ch, ()),
        sha256=digest(record),
    )
    if plan:
        result.update(description(plan))
        if raw := original_indices(plan):
            result['original_indices'] = raw
    if ch in trace_reviews():
        return reviewed_trace(inputs, ch, result['sha256'], record['medians'])
    return record, result


def run(inputs, out, chars):
    out.mkdir(parents=True, exist_ok=True)
    engine = Composer(inputs, geometry_corpus(inputs))
    codec = inputs.codec
    codec.parse_path = lru_cache(maxsize=32768)(codec.parse_path)
    records = {}
    ledger = {}
    for i, c in enumerate(sorted(chars), 1):
        records[c], ledger[c] = select(inputs, engine, c)
        if i % 500 == 0:
            print(i, Counter(r['method'] for r in ledger.values() if not r['flags']), flush=True)
    write_drafts(inputs, out, records, ledger)


def join_proposals(codec, records):
    """Check every batch, retaining original fingerprints until visual sign-off."""
    for c, row in records.items():
        weak = weak_joins(row)
        if not weak:
            continue
        candidate = row
        for pair in weak:
            candidate = build.joins.repair(codec, candidate, pair)
        issues = set(ink(candidate)) - set(ink(row))
        if weak_joins(candidate):
            issues.add("weak join")
        yield c, dict(
            contacts=[[i, j, n] for (i, j), n in weak.items()],
            before=digest(row),
            proposed=None if issues else candidate,
            issues=sorted(issues),
        )


def write_drafts(inputs, out, records, ledger):
    codec = inputs.codec
    codec.validate(records, expected_count=None)
    binary = codec.archive(records)
    codec.verify(binary, records)
    (out / 'drafts.hzb').write_bytes(binary)
    (out / 'counts.tsv').write_text(
        ''.join(f'{c}\t{len(r["medians"])}\n' for c, r in records.items()), encoding='utf-8'
    )
    save_json(out / 'drafts.json.gz', records)
    save_json(out / 'join-proposals.json.gz', dict(join_proposals(codec, records)))
    with (out / 'drawing-risks.tsv').open('w', encoding='utf-8') as report:
        report.write('character\tmethod\tweight_outlier\tsha256\n')
        for ch, row in sorted(records.items()):
            score = severity(weights(row))
            method = ledger[ch]['method']
            if score >= 1.42 or method == 'trajectory':
                report.write(f'{ch}\t{method}\t{score}\t{digest(row)}\n')
    save_json(out / 'ledger.json.gz', ledger)
    summary = {
        'targets': len(inputs.targets),
        'existing': len(inputs.targets & inputs.base.keys()),
        'generated': len(records),
        'unresolved': len(inputs.gaps - records.keys()),
        'sources': Counter(
            r['method'] if not r['method'].startswith('u') else 'skeleton' for r in ledger.values()
        ),
        'flags': Counter(f for r in ledger.values() for f in r['flags']),
        'clean': Counter(r['method'] for r in ledger.values() if not r['flags']),
    }
    (out / 'draft-report.json').write_text(json.dumps(summary, indent=2) + '\n')
    benchmark.write_rows(
        out / 'queue.tsv',
        [
            {
                'hanzi': c,
                'method': r['method'],
                'has_animation': 1,
                'strokes': r['strokes'],
                'unihan': r['unihan'],
                'flags': ' '.join(r['flags']),
                'errors': ','.join(str(i + 1) for i in r['errors']),
                'mean': r['mean'],
                'd95': r['d95'],
                'sha256': r['sha256'],
            }
            for c, r in ledger.items()
        ],
    )
    print(summary)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--output', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--only', help='Run a separate small sample of missing characters')
    args = parser.parse_args()
    inputs = Inputs(args.animator, args.sources)
    chars = set(args.only) if args.only else inputs.gaps
    if chars - inputs.gaps:
        parser.error('already present or not a dictionary target')
    run(inputs, args.output / 'sample' if args.only else args.output, chars)


if __name__ == '__main__':
    main()
