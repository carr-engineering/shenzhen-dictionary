"""Compare captured TextFlow memberships with complete post-fit/filter outputs.

This is a structural audit, not a piecewise-fit oracle: filtering may remove
entire segments, so surviving subset groups do not reveal all split decisions.
Captures are joined by image, dimensions, boxes and scores, never call index.
"""
import argparse
from collections import defaultdict
import json
from pathlib import Path


def capture_key(row):
    return (row['tag'], row['width'], row['height'],
            json.dumps(row['boxes']), json.dumps(row['scores']))


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('textflow', type=Path)
    ap.add_argument('grouping', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    inputs = defaultdict(list)
    for path in args.textflow.glob('textflow-*.json'):
        if path.name.startswith('textflow-out-'):
            continue
        row = json.loads(path.read_text())
        output = json.loads(path.with_name(path.name.replace('textflow-', 'textflow-out-')).read_text())
        inputs[capture_key(row)].append(output['groups'])
    rows = []
    for path in sorted(args.grouping.glob('group-*.json')):
        raw = json.loads(path.read_text())
        output = json.loads(path.with_name(path.name.replace('group-', 'kept-')).read_text())
        matches = inputs[capture_key(raw)]
        assert len(matches) == 1, f'Capture missing or ambiguous: {path}'
        before = {tuple(sorted(g)) for g in matches[0]}
        after = {tuple(sorted(g)) for g in output['groups']}
        assert len(before) == len(matches[0]) and len(after) == len(output['groups'])
        subsets = sorted(after-before)
        assert all(any(set(g) < set(parent) for parent in before) for g in subsets)
        parents = [list(parent) for parent in before if any(set(g) < set(parent) for g in subsets)]
        rows.append(dict(file=raw['tag'], index=raw['index'], input_groups=len(before),
                         final_groups=len(after), source_groups_with_surviving_subsets=len(parents),
                         surviving_subsets=[list(g) for g in subsets], parents=parents))
    report = dict(captures=len(rows), images=len({r['file'] for r in rows}),
                  input_groups=sum(r['input_groups'] for r in rows),
                  final_groups=sum(r['final_groups'] for r in rows),
                  cases_with_surviving_subsets=sum(bool(r['parents']) for r in rows),
                  source_groups_with_surviving_subsets=sum(len(r['parents']) for r in rows),
                  surviving_subset_groups=sum(len(r['surviving_subsets']) for r in rows),
                  scope='Final surviving memberships only. Not all piecewise calls, split segments or coefficients.',
                  cases=rows)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k != 'cases'}, indent=2))


if __name__ == '__main__':
    main()
