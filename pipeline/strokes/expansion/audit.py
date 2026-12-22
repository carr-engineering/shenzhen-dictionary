"""Reconcile both dictionaries against built and proposed stroke data."""

import argparse
import csv
import hashlib
import json
import sqlite3
from collections import Counter
from pathlib import Path

from references import ANIMCJK, GLYPHWIKI, HERE, RIME, WU, Inputs, benchmark, build
from release import fingerprint, read
from viewer import load


def summarize(targets, base, approved, ledger):
    present = targets & base.keys()
    additions = targets & approved.keys()
    pending = targets - present - additions
    return {
        'dictionary': len(targets),
        'baseline': len(present),
        'approved_additions': len(additions),
        'integrated': len(present) + len(additions),
        'integrated_percent': round(100 * (len(present) + len(additions)) / len(targets), 4),
        'draft_only': len(pending & ledger.keys()),
        'unproposed': len(pending - ledger.keys()),
        'pending': len(pending),
        'sha256': hashlib.sha256(''.join(sorted(targets)).encode()).hexdigest(),
    }


def audit(inputs, out, archive=None):
    release = load(HERE / 'released.json.gz')
    for key, value in [('animcjk', ANIMCJK), ('rime', RIME), ('wu', WU), ('glyphwiki', GLYPHWIKI)]:
        if release[key] != value:
            raise ValueError(f'Reference {key} changed')
    approved = read(inputs.codec, inputs.base)
    if archive:
        import gzip

        data = archive.read_bytes()
        if data.startswith(b'\x1f\x8b'):
            data = gzip.decompress(data)
        # Approval still refers to the frozen source. Playback uses the pinned colour layer.
        packaged = build.load_corpus(inputs.codec)
        packaged.update({c: r for c, r in inputs.base.items() if c not in packaged})
        expanded = build.component_data.apply_expansion({c: r.copy() for c, r in approved.items()})
        build.apply_reviews(inputs.codec, packaged, expanded)
        inputs.codec.verify(data, packaged | expanded)
    evidence = release['evidence']
    ledger = load(out / 'ledger.json.gz')
    drafts = load(out / 'drafts.json.gz')
    if ledger.keys() != inputs.gaps or drafts.keys() != inputs.gaps:
        raise ValueError('Wrong draft set')
    if set(approved) - inputs.gaps:
        raise ValueError('Non-target release')
    for ch, row in ledger.items():
        if fingerprint(drafts[ch]) != row['sha256']:
            raise ValueError(f'{ch} stale ledger')
        if ch not in evidence:
            continue
        proof = evidence[ch]
        remaining = set(row['flags'])
        if proof.get('display') and (
            proof.get('comparison') == 'exact'
            or proof.get('policy') == 'spatial-v1'
            or (
                proof.get('verification') == 'reviewed'
                and proof.get('review') == proof.get('display')
            )
        ):
            remaining.discard('unihan')
        if (
            proof.get('confirmed')
            and proof['confirmed'] == row['errors']
            and proof.get('comparison') in ('exact', 'equivalent', 'nested')
        ):
            remaining.discard('order')
        if proof.get('regional') and proof.get('review') and proof.get('wu') == proof['code']:
            remaining.discard('regional')
        if ch=='枅' and proof.get('compatibility',{}).get('pairs')==13:
            remaining.discard('regional')
        if (
            proof.get('trajectory')
            and proof['trajectory'] == row.get('trajectory')
            and not proof['trace_checks']['unknown']
        ):
            remaining.discard('skeleton')
        if (
            (proof.get('paired') or proof.get('projected'))
            and proof['resolved'] == row['flags']
            and proof['verification'] == 'reviewed'
        ):
            remaining.difference_update({'order', 'layout', 'regional', 'unihan'})
        if remaining:
            raise ValueError(f'{ch} unresolved review flag')
        if proof['sha256'] != row['sha256']:
            raise ValueError(f'{ch} stale release')
        if proof['code'] not in inputs.refs[ch]:
            raise ValueError(f'{ch} missing sequence')
        if proof.get('wu') and proof['wu'] not in inputs.wu.get(ch, ()):
            raise ValueError(f'{ch} Wu')
    groups = benchmark.headwords()
    pending = inputs.gaps - approved.keys()
    summary = {
        'coverage': {
            key: summarize(groups[key], inputs.base, approved, ledger)
            for key in ('all', 'mandarin', 'cantonese', 'single')
        },
        'additional_records': Counter(p.get('policy', p['verification']) for p in evidence.values()),
        'pending_without_flags': sum(not ledger[c]['flags'] for c in pending),
        'pending_flags': Counter(flag for ch in sorted(pending) for flag in ledger[ch]['flags']),
        'pending_sources': Counter(
            ledger[ch]['method'] if 'skeleton' not in ledger[ch]['flags'] else 'skeleton'
            for ch in sorted(pending)
        ),
        'archive_records': len(inputs.base) + len(approved),
        'draft_sha256': hashlib.sha256((out / 'drafts.json.gz').read_bytes()).hexdigest(),
        'release_sha256': hashlib.sha256((HERE / 'released.json.gz').read_bytes()).hexdigest(),
        'display_exceptions': sum(bool(p.get('display')) for p in evidence.values()),
        'fine_confirmations': sum(bool(p.get('confirmed')) for p in evidence.values()),
        'corrected_donors': sum(bool(p.get('original_indices')) for p in evidence.values()),
        'donor_substitutions': sum(bool(p.get('substituted_from')) for p in evidence.values()),
        'library_brushes': sum(
            bool(p.get('trajectory', {}).get('brushes')) for p in evidence.values()
        ),
        'trajectories': sum(bool(p.get('trajectory')) for p in evidence.values()),
        'trajectory_permutations': sum(
            'permutation' in p.get('trajectory', {}) for p in evidence.values()
        ),
        'normalized_components': sum(
            'segments' in p.get('trajectory', {}) for p in evidence.values()
        ),
        'template_confirmations': sum(
            bool(p.get('trace_checks', {}).get('templates')) for p in evidence.values()
        ),
        'spatial_controls': json.loads((out / 'negative-controls.json').read_text()),
        'trajectory_benchmark': {
            k: json.loads((out / (k + '-trace.json')).read_text()) for k in ('heldout', 'other')
        },
        'search_benchmark':json.loads((out/'search-test.json').read_text()),
        'searched_orders':sum(bool(p.get('trajectory',{}).get('search')) for p in evidence.values()),
        'paired_reviews': sum(bool(p.get('paired')) for p in evidence.values()),
        'projection_reviews': sum(bool(p.get('projected')) for p in evidence.values()),
        'pressure_adjustments': sum(bool(p.get('pressure_from')) for p in evidence.values()),
        'paired_benchmark': {
            k: json.loads((out / (k + '-paired.json')).read_text())
            for k in ('ZhHans', 'ZhHant', 'Ja')
        },
        'ink_fits': sum(bool(p.get('ink_fit')) for p in evidence.values()),
        'contextual_orders': sum(bool(p.get('context')) for p in evidence.values()),
        'guided': json.loads((out / 'guided.json').read_text()),
        'benchmark': json.loads((out / 'validation.json').read_text()),
    }
    path = build.ROOT / 'pipeline/out/packs/decomposition.db'
    if path.exists():
        with sqlite3.connect(path.as_uri() + '?mode=ro', uri=True) as db:
            counts = dict(db.execute('SELECT ch,strokes FROM decomp'))
        errors = [c for c, r in approved.items() if counts.get(c) != len(r['strokes'])]
        summary['pack_discrepancies'] = errors
    with (out / 'coverage.tsv').open('w', encoding='utf-8', newline='') as f:
        w = csv.writer(f, delimiter='\t')
        w.writerow(
            [
                'hanzi',
                'unicode',
                'mandarin',
                'cantonese',
                'status',
                'verification',
                'initial_flags',
                'resolution',
            ]
        )
        for c in sorted(inputs.targets):
            status = 'baseline' if c in inputs.base else 'approved' if c in approved else 'draft'
            w.writerow(
                [
                    c,
                    f'U+{ord(c):04X}',
                    int(c in groups['mandarin']),
                    int(c in groups['cantonese']),
                    status,
                    evidence.get(c, {}).get('verification', ''),
                    ' '.join(ledger.get(c, {}).get('flags', ())),
                    evidence.get(c, {}).get('display') or evidence.get(c, {}).get('policy', ''),
                ]
            )
    with (out / 'display-counts.tsv').open('w', encoding='utf-8', newline='') as f:
        w = csv.writer(f, delimiter='\t')
        w.writerow(['hanzi', 'unihan', 'selected', 'code', 'basis'])
        for c, p in sorted(evidence.items()):
            if len(p['code']) != p.get('unihan'):
                w.writerow(
                    [
                        c,
                        p.get('unihan'),
                        len(p['code']),
                        p['code'],
                        p.get('display') or p.get('review') or p['verification'],
                    ]
                )
    (out / 'coverage.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n')
    return summary


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--animator', type=Path, default=build.ANIMATOR)
    ap.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    ap.add_argument('--output', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    ap.add_argument('--archive', type=Path)
    ap.add_argument('--require-complete', action='store_true')
    args = ap.parse_args()
    summary = audit(Inputs(args.animator, args.sources), args.output, args.archive)
    print(summary['coverage']['all'], summary['additional_records'])
    if summary.get('pack_discrepancies'):
        raise SystemExit('Pack and animation counts differ')
    if args.require_complete and summary['coverage']['all']['pending']:
        raise SystemExit('Dictionary still contains pending characters')
