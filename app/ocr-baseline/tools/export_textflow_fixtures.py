"""Export native TextFlow inputs/groups as an ignored, JVM-readable fixture."""
import argparse
import json
from pathlib import Path


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('traces', nargs='+', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    cases = proposals = 0
    with args.out.open('w') as out:
        for directory in args.traces:
            for path in sorted(directory.glob('textflow-*.json')):
                if path.name.startswith('textflow-out-'):
                    continue
                row = json.loads(path.read_text())
                native = json.loads(path.with_name(path.name.replace('textflow-', 'textflow-out-')).read_text())
                assert native['success'], path
                groups = ';'.join(','.join(map(str, g)) for g in native['groups'])
                out.write(f"{row['tag']}:{row['index']}\t{len(row['boxes'])}\t{row['height']}\t{groups}\n")
                for box, score in zip(row['boxes'], row['scores'], strict=True):
                    out.write('\t'.join(map(str, [*box, score]))+'\n')
                cases += 1
                proposals += len(row['boxes'])
    print(json.dumps(dict(cases=cases, proposals=proposals, out=str(args.out))))


if __name__ == '__main__':
    main()
