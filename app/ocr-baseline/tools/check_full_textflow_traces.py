"""Compare reconstructed TextFlow grouping with complete native captures.

Only proposal grouping is covered. The subsequent robust box fitting, cluster
filtering, cross-scale filtering, recognition and paragraph stages are separate.
"""
import argparse
import json
from pathlib import Path

from check_textflow_traces import build_graph, normalize_orientation, overlap_components, solve_graph


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('traces', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    rows = []
    for path in sorted(args.traces.glob('textflow-*.json')):
        if path.name.startswith('textflow-out-'):
            continue
        raw = json.loads(path.read_text())
        native = json.loads(path.with_name(path.name.replace('textflow-', 'textflow-out-')).read_text())
        row = normalize_orientation(raw)
        initial = overlap_components(row['boxes']) if row['boxes'] else []
        actual = solve_graph(build_graph(row, initial)) if initial else []
        canonical = lambda gs: sorted(sorted(g) for g in gs)
        expected, computed = canonical(native['groups']), canonical(actual)
        rows.append(dict(file=raw['tag'], index=raw['index'], proposals=len(raw['boxes']),
                         initial_clusters=len(initial), native_groups=len(expected), reference_groups=len(computed),
                         native_success=bool(native['success']), matched=expected == computed,
                         missing=[g for g in expected if g not in computed],
                         extra=[g for g in computed if g not in expected]))
    report = dict(captures=len(rows), photos_or_images=len(set(r['file'] for r in rows)),
                  proposals=sum(r['proposals'] for r in rows), initial_clusters=sum(r['initial_clusters'] for r in rows),
                  native_groups=sum(r['native_groups'] for r in rows), all_match=all(r['matched'] for r in rows),
                  mismatching_captures=sum(not r['matched'] for r in rows),
                  scope='TextFlow proposal group membership only; no box fitting or end-to-end OCR equivalence claim.',
                  cases=rows)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k != 'cases'}, indent=2))


if __name__ == '__main__':
    main()
