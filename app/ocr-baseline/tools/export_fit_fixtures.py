"""Export native fit captures as ignored fixtures for the common Kotlin port."""
import argparse
import json
from pathlib import Path


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--ransac', nargs='+', type=Path, required=True)
    ap.add_argument('--rectangle', nargs='+', type=Path, required=True)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    for mode in ('ransac', 'rectangle'):
        cases = 0
        with (args.out/(mode+'.txt')).open('w') as out:
            for directory in getattr(args, mode):
                for path in sorted(directory.glob('fit-[0-9]*.json')):
                    raw = json.loads(path.read_text())
                    native = json.loads(path.with_name(path.name.replace('fit-', 'fit-out-')).read_text())
                    header = [raw['tag']+':'+str(raw['index']), len(raw['boxes'])]
                    if mode == 'ransac':
                        ids = {member: i for i, member in enumerate(raw['members'])}
                        header += [','.join(str(ids[i]) for i in native[k]) for k in ('inliers', 'outliers')]
                        header += [native['angle'], native['intercept'], *native['line'], native['average_height']]
                        assert raw['integer_args'] == [5, 25]
                    else:
                        assert raw['integer_args'] == [1, 1]
                        assert all(abs(a-b) < 1e-6 for a, b in zip(raw['float_args'][1:], [.6, 0, .1]))
                        header += [raw['float_args'][0], *raw['line'], *native['items'][0]['box']]
                    out.write('\t'.join(map(str, header))+'\n')
                    for box in raw['boxes']:
                        out.write('\t'.join(map(str, box[1:]))+'\n')
                    cases += 1
        print(mode, cases)


if __name__ == '__main__':
    main()
