"""Verify a scheduling/interface change preserves fixed-500+6 OCR2 outputs.

These are host ONNX Runtime measurements, not a claim of browser accuracy.
Photo outputs are compared exactly; no photo accuracy percentage is invented.
"""
import argparse
import hashlib
import json
from pathlib import Path

from report_web_comparison import metrics
from score import Tally, score


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--before', type=Path, required=True)
    ap.add_argument('--after', type=Path, required=True)
    ap.add_argument('--inputs', type=Path, required=True)
    ap.add_argument('--gt', type=Path, required=True)
    ap.add_argument('--reference', type=Path, required=True)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    inputs = json.loads(args.inputs.read_text())
    assert len(inputs) == 506 and sum(i['group'] == 'rects' for i in inputs) == 500
    expected = {i['file']+'.json' for i in inputs}
    assert {p.name for p in args.before.glob('*.json')} == expected
    assert {p.name for p in args.after.glob('*.json')} == expected
    tallies = [Tally(), Tally(), Tally()]
    options = argparse.Namespace(iou=.5, topk=5, all_chars=False)
    rows = []
    for entry in inputs:
        name = entry['file']
        before = json.loads((args.before/(name+'.json')).read_text())
        after = json.loads((args.after/(name+'.json')).read_text())
        for value in [before, after]:
            assert (value['width'], value['height'], value['scale']) == (entry['width'], entry['height'], entry['scale'])
            for line in value['ours']['lines']:
                assert line['text'] == ''.join(c['text'] for c in line['chars'])
                assert all(c['text'] == c['alts'][0][0] for c in line['chars'])
        same = before['ours']['lines'] == after['ours']['lines']
        rows.append(dict(file=name, group=entry['group'], exact_output_match=same,
                         lines=len(after['ours']['lines']), chars=sum(len(l['chars']) for l in after['ours']['lines']),
                         ms_before=before['ours']['ms'], ms_after=after['ours']['ms']))
        if entry['group'] == 'rects':
            gt = json.loads((args.gt/(Path(name).stem+'.json')).read_text())
            ref = json.loads((args.reference/(name+'.json')).read_text())
            for result, engine, tally in [(ref, 'mlkit', tallies[0]), (before, 'ours', tallies[1]), (after, 'ours', tallies[2])]:
                score(gt, result, engine, tally, options, None)
    labels = ['ML Kit Android reference', 'OCR2 host before', 'OCR2 host after']
    report = dict(images=len(rows), exact_output_matches=sum(r['exact_output_match'] for r in rows),
                  all_outputs_equal=all(r['exact_output_match'] for r in rows),
                  metrics=[dict(label=label, **metrics(t)) for label, t in zip(labels, tallies)],
                  input_manifest_sha256=hashlib.sha256(args.inputs.read_bytes()).hexdigest(),
                  scope='Host ONNX Runtime on fixed prepared images, scheduling/interface change only. Browser inference and cross-device speed comparisons are not established.', cases=rows)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k != 'cases'}, indent=2))
    if not report['all_outputs_equal']:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
