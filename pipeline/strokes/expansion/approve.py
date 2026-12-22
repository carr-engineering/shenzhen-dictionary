"""Freeze independently checked records. Importing local decisions requires revalidation."""

import argparse
import csv
import json
from collections import Counter
from pathlib import Path

from compose import Composer, geometry_corpus
from consensus import FontCheck, donor_projection, reconstruct
from consensus import proof as check_consensus
from crosscheck import PACKAGE, Comparator
from generate import digest, save_json, select, trace_reviews
from quality import weak_joins, weights, severity
from references import ANIMCJK, GLYPHWIKI, HERE, RIME, WU, Inputs, build
from viewer import load


def decisions(paths, ledger):
    result = {}
    for path in paths:
        for item in json.loads(path.read_text(encoding='utf-8')):
            ch = item['hanzi']
            if item['decision'] not in ('accepted', 'rejected') or ch in result:
                raise ValueError(f'{ch} invalid or duplicate decision')
            if item['sha256'] != ledger[ch]['sha256']:
                raise ValueError(f'{ch} stale review')
            if item['decision'] == 'accepted' and not item['note'].strip():
                raise ValueError(f'{ch} include review evidence in the note')
            result[ch] = item
    return result


def shape_decisions(inputs, engine, comparator, ledger):
    # A visual comparison can replace the font threshold only. Verify the
    # directed order, source, masks and evidence independently of that review.
    result = {}
    with (HERE / 'shape-review.tsv').open(encoding='utf-8') as stream:
        for item in csv.DictReader(stream, delimiter='\t'):
            ch = item['hanzi']
            row = ledger[ch]
            if ch in result or row['sha256'] != item['sha256'] or row['flags']:
                raise ValueError(f'{ch} invalid visual decision')
            if row['code'] not in inputs.refs[ch] or (
                inputs.wu.get(ch) and row['code'] not in inputs.wu[ch]
            ):
                raise ValueError(f'{ch} sequence conflict')
            check = comparator.check(ch, row)
            if check not in ('nested', 'exact', 'equivalent'):
                raise ValueError(f'{ch} component order conflict')
            plan = reconstruct(row)
            if donor_projection(inputs, engine.corpus, plan)[0] != row['code']:
                raise ValueError(f'{ch} projection conflict')
            if any(
                part.donor not in inputs.base
                and part.donor not in inputs.acjk['ZhHans']
                and part.donor not in inputs.acjk['ZhHant']
                for part, _ in plan.parts
            ):
                continue
            result[ch] = {
                'decision': 'accepted',
                'note': f'Side-by-side comparison with {item["source"]}, cell {item["cell"]}. Verified donor projection and {check} occurrence schedule.',
                'comparison': check,
            }
    with (HERE / 'regional-review.tsv').open(encoding='utf-8') as stream:
        for item in csv.DictReader(stream, delimiter='\t'):
            ch = item['hanzi']
            row = ledger[ch]
            if ch in result or row['sha256'] != item['sha256'] or row['flags'] != ['regional']:
                raise ValueError(f'{ch} invalid regional review')
            if row['code'] not in inputs.refs[ch] or row['code'] not in inputs.wu.get(ch, ()):
                raise ValueError(f'{ch} regional sequence conflict')
            match = comparator.check(ch, row)
            if row['method'] == 'Ja':
                if match != 'code':
                    raise ValueError(f'{ch} regional reference disagrees')
            elif (
                match not in ('exact', 'nested', 'equivalent')
                or donor_projection(inputs, engine.corpus, reconstruct(row))[0] != row['code']
            ):
                continue
            result[ch] = {
                'decision': 'accepted',
                'note': f'Compared Japanese source artwork to {item["source"]}, regional sheet cell {item["cell"]}. Chinese code confirmed in Rime, Wu and the independent component model.',
                'comparison': match,
                'regional': True,
            }
    with (HERE / 'display-review.tsv').open(encoding='utf-8') as stream:
        for item in csv.DictReader(stream, delimiter='\t'):
            ch = item['hanzi']
            row = ledger[ch]
            if (
                ch in result
                or row['sha256'] != item['sha256']
                or row['flags'] != ['unihan']
                or int(item['unihan']) != row['unihan']
                or int(item['selected']) != row['strokes']
            ):
                raise ValueError(f'{ch} invalid display form review')
            match = comparator.check(ch, row)
            if (
                row['code'] not in inputs.refs[ch]
                or match not in ('exact', 'nested', 'equivalent')
                or donor_projection(inputs, engine.corpus, reconstruct(row))[0] != row['code']
                or inputs.wu.get(ch)
                and row['code'] not in inputs.wu[ch]
            ):
                raise ValueError(f'{ch} display sequence conflict')
            note = f'Compared with {item["source"]} in display sheet {item["cell"]}. Selected {row["strokes"]} strokes (Unihan {row["unihan"]}) based on Rime, {match} component sequence and complete donor projection.'
            result[ch] = {'decision': 'accepted', 'note': note, 'comparison': match, 'display': True}
    return result


def holds(ledger):
    with (HERE / 'holds.tsv').open(encoding='utf-8') as stream:
        return {
            r['hanzi']: r['reason']
            for r in csv.DictReader(stream, delimiter='\t')
            if r['sha256'] == ledger[r['hanzi']]['sha256']
        }


def pending_joins(records, released, manual):
    # Existing frozen evidence is immutable. Its final art is checked after
    # applying the reviewed outline fixes by check_joins.py.
    return {ch: pairs for ch, row in records.items()
            if ch not in released and manual.get(ch, {}).get('decision') != 'accepted'
            and (pairs := weak_joins(row))}


def freeze(inputs, folder, paths, preview=False, incremental=False):
    ledger = load(folder / 'ledger.json.gz')
    previous = load(HERE / 'released.json.gz') if (HERE / 'released.json.gz').exists() else None
    if set(ledger) != inputs.gaps:
        raise ValueError('Unexpected dictionary snapshot')
    manual = decisions(paths, ledger)
    held = holds(ledger)
    if previous and set(held) & previous['records'].keys():
        raise ValueError('withdraw the held records before rebuilding')
    if any(item['decision'] == 'accepted' and c in held for c, item in manual.items()):
        raise ValueError('resolve the outstanding review first')
    comparator = Comparator(inputs.babel.parent / 'chai.tgz')
    font = FontCheck(inputs.ukai)
    second = FontCheck(inputs.babel)
    data = load(folder / 'drafts.json.gz')
    records = {}
    evidence = {}
    engine = Composer(inputs, geometry_corpus(inputs))
    from trace_order import TraceCheck

    tracer = TraceCheck(inputs)
    visual = shape_decisions(inputs, engine, comparator, ledger)
    from projection import check as check_projection

    with (HERE / 'projection-review.tsv').open(encoding='utf-8') as stream:
        for item in csv.DictReader(stream, delimiter='\t'):
            c = item['hanzi']
            row = ledger[c]
            if c in visual or item['sha256'] != row['sha256'] or c in held:
                raise ValueError(f'{c} invalid projection review')
            projected = check_projection(tracer, engine, c, data[c], row)
            if not projected:
                raise ValueError(f'{c} unverified donor directions')
            note = f'Compared with {item["source"]}, projection sheet {item["cell"]}. Verified full donor codes, direction of every path and component schedule for {row["strokes"]} strokes.'
            visual[c] = {
                'decision': 'accepted',
                'note': note,
                'projected': projected,
                'comparison': projected['comparison'],
            }
    from paired import verify

    with (HERE / 'paired-review.tsv').open(encoding='utf-8') as stream:
        for item in csv.DictReader(stream, delimiter='\t'):
            c = item['hanzi']
            x = ledger[c]
            if (
                c in visual
                or item['sha256'] != x['sha256']
                or set(x['flags']) - {'layout', 'order', 'unihan', 'regional'}
            ):
                raise ValueError(f'{c} stale matching review')
            pair = verify(tracer, font, c, data[c], x['code'])
            if not pair:
                raise ValueError(f'{c} ordered paths not confirmed')
            note = f'Matched each directed path to the separately rendered Chinese sequence. Compared with {item["source"]}, paired sheet {item["cell"]}. Displayed count {x["strokes"]}.'
            visual[c] = {'decision': 'accepted', 'note': note, 'paired': pair}
    for ch, row in ledger.items():
        if ch in held:
            continue
        decision = manual.get(ch, visual.get(ch))
        if previous and ch in previous['records']:
            if (
                previous['records'][ch] != data[ch]
                or previous['evidence'][ch]['sha256'] != row['sha256']
            ):
                raise ValueError(f'{ch} reviewed drawing has changed')
            if incremental and not decision:
                continue
        if decision and decision['decision'] == 'rejected':
            continue
        regional = decision and decision is visual.get(ch) and decision.get('regional')
        display = decision and decision is visual.get(ch) and decision.get('display')
        paired = decision and decision is visual.get(ch) and decision.get('paired')
        projected = decision and decision is visual.get(ch) and decision.get('projected')
        traced = row['method'] == 'trajectory' and ch in trace_reviews() and not decision
        if (
            row['flags']
            and row['method']!='compatibility'
            and not regional
            and not display
            and not traced
            and not paired
            and not projected
            and (
                decision
                or set(row['flags']) - {'unihan', 'order'}
                or row['method'] not in ('compose', 'variant')
            )
        ):
            if decision:
                raise ValueError(f'{ch} resolve flags and regenerate before approving')
            continue
        extra = None
        if row['method'] not in ('ZhHans', 'ZhHant', 'recipe','compatibility') and not decision and not traced:
            if row['method'] not in ('compose', 'variant'):
                continue
            if not check_consensus(
                engine, ch, data[ch], row, reconstruct(row), font, second, comparator
            ):
                continue
        record, checked = select(inputs, engine, ch)
        if (
            checked['flags'] != row['flags']
            or digest(record) != row['sha256']
            or checked['method'] != row['method']
        ):
            raise ValueError(f'{ch} failed independent replay')
        records[ch] = record
        proof = {k: checked[k] for k in ('method', 'sha256', 'code', 'skeleton', 'unihan')}
        proof['verification'] = 'reviewed' if decision else 'Chinese upstream'
        if decision:
            proof['review'] = decision['note']
            if decision.get('comparison'):
                proof['comparison'] = decision['comparison']
                if 'parts' in checked:
                    proof.update(parts=checked['parts'], order=checked['order'])
            if display:
                proof['display'] = proof['review']
                if checked['code'] in inputs.wu.get(ch, ()):
                    proof['wu'] = checked['code']
            if paired:
                proof.update(paired=paired, resolved=checked['flags'])
                if checked['code'] in inputs.wu.get(ch, ()):
                    proof['wu'] = checked['code']
                if 'unihan' in checked['flags']:
                    proof['display'] = proof['review']
                if 'parts' in checked:
                    proof.update(parts=checked['parts'], order=checked['order'])
            if regional:
                proof.update(regional=True, wu=checked['code'])
            if projected:
                proof.update(projected=projected, resolved=checked['flags'])
                if checked['code'] in inputs.wu.get(ch, ()):
                    proof['wu'] = checked['code']
                if 'unihan' in checked['flags']:
                    proof['display'] = proof['review']
        elif traced:
            spec = checked['trajectory']
            verified = tracer.verify(ch, record, spec)
            ref = trace_reviews()[ch]
            if not verified or verified['unknown'] or (inputs.wu.get(ch) and not verified['wu']):
                raise ValueError(f'{ch} incomplete trajectory verification')
            if verified['wu']:
                proof['wu'] = checked['code']
            note = f'Compared to {ref["source"]}, trajectory sheet {ref["cell"]}. Verified each stroke type and repeated pair against the independent model and selected {checked["strokes"]} strokes.'
            proof.update(verification='reviewed', review=note, trajectory=spec, trace_checks=verified)
            if 'unihan' in checked['flags']:
                proof['display'] = note
        elif checked['method']=='compatibility':
            import compatibility
            proof.update(verification='reviewed',review=compatibility.NOTE,
                         compatibility=compatibility.verify(inputs,tracer,record,checked),
                         parts=checked['parts'],order=checked['order'])
        elif checked['method'] == 'recipe':
            proof.update(
                verification='reviewed',
                review=checked['variant_note'],
                parts=checked['parts'],
                order=checked['order'],
                wu=checked['code'],
            )
        elif checked['method'] in ('compose', 'variant'):
            extra = check_consensus(
                engine, ch, record, checked, reconstruct(checked), font, second, comparator
            )
            if not extra:
                raise ValueError(f'{ch} failed corroboration')
            proof.update(extra, verification='reference consensus')
        if checked.get('fitted_from'):
            proof['fitted_from'] = checked['fitted_from']
        if checked.get('original_indices'):
            proof['original_indices'] = checked['original_indices']
        if checked.get('substituted_from'):
            proof['substituted_from'] = checked['substituted_from']
        if checked.get('ink_fit'):
            proof['ink_fit'] = checked['ink_fit']
        if checked.get('pressure_from'):
            proof['pressure_from'] = checked['pressure_from']
        evidence[ch] = proof
    if previous and incremental:
        for ch, record in previous['records'].items():
            if ch in manual:
                if manual[ch]['decision'] == 'rejected':
                    raise ValueError(f'{ch} previously released')
                continue
            if ch in records:
                if records[ch] != record:
                    raise ValueError(f'{ch} changed released record')
                continue
            records[ch] = record
            evidence[ch] = previous['evidence'][ch]
    if previous and (lost := previous['records'].keys() - records.keys()):
        raise ValueError(
            f'Revalidation failed for {len(lost)} released drawings: {"".join(sorted(lost))}'
        )
    pending = pending_joins(records, previous['records'] if previous else {}, manual)
    if pending:
        raise ValueError('Inspect join-proposals.json.gz and repair or explicitly review', pending)
    # Do not auto-approve unusually stretched drawings on order evidence alone.
    released = previous['records'] if previous else {}
    extreme = [c for c, row in records.items() if c not in released and c not in manual
               and severity(weights(row)) > 1.75]
    if extreme:
        raise ValueError('Check drawing-risks.tsv and refit or explicitly review', extreme)
    inputs.codec.validate(records, expected_count=None)
    inputs.codec.verify(inputs.codec.archive(records), records)
    payload = {
        'format': 1,
        'notice': (HERE / 'NOTICE.txt').read_text(),
        'animcjk': ANIMCJK,
        'rime': RIME,
        'comparator': PACKAGE,
        'wu': WU,
        'glyphwiki': GLYPHWIKI,
        'evidence': evidence,
        'records': records,
    }
    destination = folder / 'proposed-release.json.gz' if preview else HERE / 'released.json.gz'
    tmp = destination.with_suffix('.tmp')
    save_json(tmp, payload)
    tmp.replace(destination)
    live = inputs.base | records
    (folder / ('proposed-counts.tsv' if preview else 'released-counts.tsv')).write_text(
        ''.join(f'{c}\t{len(r["medians"])}\n' for c, r in sorted(live.items())), encoding='utf-8'
    )
    counts = Counter(v['verification'] for v in evidence.values())
    print(
        len(inputs.targets),
        'targets,',
        len(records),
        'approved,',
        len(inputs.gaps) - len(records),
        'pending',
        counts,
    )


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--reviews', type=Path, nargs='*', default=[])
    parser.add_argument(
        '--preview', action='store_true', help='Compare a possible batch without changing the release'
    )
    parser.add_argument(
        '--incremental',
        action='store_true',
        help='Reuse previously approved records only if identical to current drafts',
    )
    args = parser.parse_args()
    freeze(
        Inputs(args.animator, args.sources), args.folder, args.reviews, args.preview, args.incremental
    )
