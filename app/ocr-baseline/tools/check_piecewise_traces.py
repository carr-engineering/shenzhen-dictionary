"""Check all directly captured native piecewise calls, including deleted segments."""
import argparse
import json
from pathlib import Path

import numpy as np

from check_piecewise_memberships import piecewise, segment_fit


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('traces', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    rows = []
    for path in sorted(args.traces.glob('piecewise-*.json')):
        if path.name.startswith('piecewise-out-'):
            continue
        raw = json.loads(path.read_text())
        native = json.loads(path.with_name(path.name.replace('piecewise-', 'piecewise-out-')).read_text())
        groups = piecewise(raw['boxes'], raw['members'], set(raw['anchors']), raw['max_segments'])
        boxes = {b[0]: b for b in raw['boxes']}
        fits = [segment_fit([boxes[i] for i in group]) if len(group) > 1
                else dict(angle=0., line=[0., 0., 0.]) for group in groups]
        ordered = groups == native['groups']
        angles = [abs(float(np.float32(a))-f['angle']) for a, f in zip(native['angles'], fits)]
        normals = [max(abs(float(np.float32(a))-b) for a, b in zip(record[5:8], f['line']))
                   for record, f in zip(native['line_records'], fits)]
        errors = dict(angle=max(angles, default=0), normal=max(normals, default=0))
        matched = (ordered and len(native['angles']) == len(fits) == len(native['line_records'])
                   and max(errors.values()) < .0001)
        rows.append(dict(file=raw['tag'], index=raw['index'], proposals=len(raw['members']),
                         segments=len(groups), singleton_segments=sum(len(g) == 1 for g in groups),
                         ordered_memberships_match=ordered, matched=matched, errors=errors,
                         actual=groups if not matched else None))
    report = dict(captures=len(rows), images=len({r['file'] for r in rows}),
                  proposals=sum(r['proposals'] for r in rows), segments=sum(r['segments'] for r in rows),
                  singletons=sum(r['singleton_segments'] for r in rows),
                  mismatches=sum(not r['matched'] for r in rows),
                  all_matched=all(r['matched'] for r in rows),
                  max_errors={k: max((r['errors'][k] for r in rows), default=0) for k in ('angle', 'normal')},
                  scope='Every direct piecewise call in the fixed 500-image native run; includes segments later discarded by suppression. All six-photo native runs have zero piecewise calls.', cases=rows)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k != 'cases'}, indent=2))
    if not rows or not report['all_matched']:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
