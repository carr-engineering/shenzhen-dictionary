"""Score paired web result folders and create a local JSON/HTML comparison.

Run model_overlays.py first for image panels. This report does not infer photo
accuracy percentages when photo labels are absent.
"""
import argparse
import html
import json
from pathlib import Path

from score import Tally, score


def metrics(t):
    p, r = t.hit_lines/max(1, t.det_lines), t.hit_lines/max(1, t.gt_lines)
    return dict(images=t.images, line_precision=p, line_recall=r,
                line_f=2*p*r/max(1e-9, p+r), line_text=t.text/max(1, t.gt_lines),
                char_found=t.found/max(1, t.gt_chars), char_top1=t.top1/max(1, t.gt_chars),
                char_top5=t.topk/max(1, t.gt_chars), char_iou=t.box/max(1, t.found),
                junk_chars=t.junk/max(1, t.det_chars), ms_image=t.ms/max(1, t.images), tallies=vars(t))


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--before', type=Path, required=True)
    ap.add_argument('--after', type=Path, required=True)
    ap.add_argument('--gt', type=Path, required=True)
    ap.add_argument('--sample', type=Path, required=True)
    ap.add_argument('--note', required=True)
    args = ap.parse_args()
    names = args.sample.read_text().splitlines()
    tallies = [Tally(), Tally(), Tally()]
    labels = ['ML Kit reference', 'Web baseline', 'Web candidate']
    options = argparse.Namespace(iou=.5, topk=5, all_chars=False)
    assert sorted(p.name.removesuffix('.json') for p in (args.after/'rects').glob('*.json')) == names
    assert len(names) == 500
    for name in names:
        before = json.loads((args.before/'rects'/(name+'.json')).read_text())
        after = json.loads((args.after/'rects'/(name+'.json')).read_text())
        assert before['mlkit'] == after['mlkit'], name
        for field in ('file', 'width', 'height', 'scale'):
            assert before[field] == after[field], (name, field)
        gt = json.loads((args.gt/(Path(name).stem+'.json')).read_text())
        for result, engine, tally in [(before, 'mlkit', tallies[0]), (before, 'ours', tallies[1]), (after, 'ours', tallies[2])]:
            score(gt, result, engine, tally, options, None)
    rows = [dict(label=label, **metrics(t)) for label, t in zip(labels, tallies)]
    (args.after/'comparison.json').write_text(json.dumps(rows, indent=2)+'\n')
    keys = ['line_precision', 'line_recall', 'line_f', 'line_text', 'char_found',
            'char_top1', 'char_top5', 'char_iou', 'junk_chars', 'ms_image']
    headings = ['Line P %', 'Line R %', 'Line F %', 'Line text %', 'Han found %',
                'Han top-1 %', 'Han top-5 %', 'Char box IoU', 'Junk %', 'ms/image']
    parts = ['<!doctype html><meta charset="utf-8"><title>Web OCR comparison</title>',
             '<style>body{font:16px/1.55 system-ui;margin:32px;color:#17202a}table{border-collapse:collapse}td,th{padding:8px 12px;border-bottom:1px solid #ddd;text-align:right}td:first-child,th:first-child{text-align:left}img{max-width:100%;height:auto}pre{white-space:pre-wrap}figure{margin:24px 0}</style>',
             '<h1>Web OCR comparison</h1><p>'+html.escape(args.note)+'</p>',
             '<p>Fixed 500-image sample and six photos. The six photos have no complete ground truth, so inspect their pictures and text without claiming accuracy percentages. Higher is better except junk and time. ML Kit timings are from the Android emulator; web timings are from the host browser and cannot establish a speedup over the emulator.</p>',
             '<table><tr><th>Engine</th>'+''.join('<th>'+h+'</th>' for h in headings)+'</tr>']
    for row in rows:
        values = [f'{row[k]:.3f}' if k == 'char_iou' else f'{row[k]:.1f}' if k == 'ms_image' else f'{row[k]*100:.2f}' for k in keys]
        parts.append('<tr><td>'+row['label']+'</td>'+''.join('<td>'+v+'</td>' for v in values)+'</tr>')
    parts.append('</table>')
    parts.append('<p>Line matching uses polygon IoU ≥ 0.5. Line text is the normalized edit score over all labelled lines, counting missed lines as zero. Han character scores use all labelled Han characters as the denominator, including missed characters. ML Kit exposes no alternatives, so its top-5 equals top-1.</p>')
    failure_path = args.after/'failure-analysis.json'
    if failure_path.exists():
        failure = json.loads(failure_path.read_text())
        parts.append('<h2>Remaining failures</h2><p>'+html.escape(failure['matching'])+'</p>')
        parts.append('<table><tr><th>Engine</th><th>Missed GT lines</th><th>Unmatched detections</th><th>No GT overlap</th><th>Text errors / matched lines</th></tr>')
        for label, row in failure['engines'].items():
            parts.append(f"<tr><td>{html.escape(label)}</td><td>{row['missed_gt_lines']}</td><td>{row['unmatched_detected_lines']}</td><td>{row['detected_lines_with_no_gt_overlap']}</td><td>{row['matched_lines_with_text_errors']} / {row['matched_lines']}</td></tr>")
        parts.append('</table><p>Unmatched detections include box and grouping disagreements; they are not all junk. Absolute counts are affected by how much text an engine detects.</p>')
        parts.append('<p>'+html.escape(failure['structural_diagnostics'])+'</p><ul>')
        for label, row in failure['engines'].items():
            parts.append(f"<li>{html.escape(label)}: {row['possible_split_gt_lines']} possible split GT lines; {row['possible_merged_detections']} possible merged detections.</li>")
        parts.append('</ul>')
        for label, row in failure['relative_to_ML_Kit'].items():
            parts.append(f"<p>{html.escape(label)} misses {row['ML_Kit_matches_missing_from_web']} GT lines matched by ML Kit and matches {row['web_matches_missing_from_ML_Kit']} GT lines ML Kit misses.</p>")
    for group in ('photos', 'rects'):
        for path in sorted((args.after/'overlays'/group).glob('*.jpg')):
            href = path.relative_to(args.after).as_posix()
            parts.append(f'<figure><img loading="lazy" src="{href}"><figcaption>{html.escape(path.name)}</figcaption></figure>')
    for path in sorted((args.after/'photos').glob('*.json')):
        parts.append('<h2>'+html.escape(path.name.removesuffix('.json'))+'</h2>')
        for label, directory, engine in [('ML Kit', args.before, 'mlkit'), ('Web baseline', args.before, 'ours'), ('Web candidate', args.after, 'ours')]:
            row = json.loads((directory/'photos'/path.name).read_text())
            lines = [l for block in row['mlkit']['blocks'] for l in block['lines']] if engine == 'mlkit' else row['ours']['lines']
            parts.append('<details><summary>'+label+'</summary><pre>'+html.escape('\n'.join(l['text'] for l in lines))+'</pre></details>')
    (args.after/'comparison.html').write_text('\n'.join(parts)+'\n')
    print(json.dumps(rows, indent=2))


if __name__ == '__main__':
    main()
