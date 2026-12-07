"""Validate the native RPN decoding equation against captured native outputs."""
import argparse
import json
import math
from pathlib import Path

import numpy as np


def decode(raw, threshold, limit, half_x, half_y, stride, anchor_w, anchor_h):
    boxes, scores = [], []
    logit_threshold = math.log(threshold / (1-threshold))
    selected = (raw[..., 0] > logit_threshold)
    if limit > 0:
        selected &= (np.abs(raw[..., 1]) <= limit) & (np.abs(raw[..., 2]) <= limit)
    for batch, y, x in np.argwhere(selected):
        v = raw[batch, y, x]
        width, height = np.float32(anchor_w*np.exp(v[3])), np.float32(anchor_h*np.exp(v[4]))
        if width < 1 or height < 1:
            continue
        angle = np.float32(np.float32(math.atan2(float(v[6]), float(v[5])))*np.float32(180)/math.pi)
        c, s = np.float32(math.cos(float(angle)*math.pi/180)), np.float32(math.sin(float(angle)*math.pi/180))
        cx = (v[1]+np.float32(x)+np.float32(half_x))*np.float32(stride)
        cy = (v[2]+np.float32(y)+np.float32(half_y))*np.float32(stride)
        boxes.append([height*np.float32(.5)*s+(cx-width*np.float32(.5)*c),
                      (cy-width*np.float32(.5)*s)-height*np.float32(.5)*c, width, height, angle])
        scores.append(1/(1+math.exp(-float(v[0]))))
    return np.array(boxes).reshape(-1, 5), np.array(scores)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('traces', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    rows = []
    for path in sorted(args.traces.glob('decoder-*.json')):
        d = json.loads(path.read_text())
        channels, width, height, batch = d['head_dims_strides'][:4]
        assert channels == 7 and d['integer_args'][1] == 0
        assert len(d['anchor_widths']) == len(d['anchor_heights']) == 1
        raw = np.frombuffer(path.with_suffix('.bin').read_bytes(), '<f4').reshape(batch, height, width, channels)
        threshold, limit, half_x, half_y = d['float_args']
        boxes, scores = decode(raw, threshold, limit, half_x, half_y, d['integer_args'][0], d['anchor_widths'][0], d['anchor_heights'][0])
        native = json.loads((args.traces / path.name.replace('decoder-', 'proposals-')).read_text())['tensors']
        valid = np.array(native[0]['data']) >= 0
        expected_boxes = np.array(native[2]['data']).reshape(-1, 5)[valid]
        expected_scores = np.array(native[1]['data'])[valid]
        np.testing.assert_allclose(boxes, expected_boxes, rtol=2e-6, atol=2e-4)
        np.testing.assert_allclose(scores, expected_scores, rtol=2e-7, atol=1e-7)
        rows.append(dict(file=d['tag'], index=d['index'], boxes=len(boxes), unused=int(np.sum(~valid)),
                         max_box_error=float(np.max(np.abs(boxes-expected_boxes))) if len(boxes) else 0,
                         max_score_error=float(np.max(np.abs(scores-expected_scores))) if len(scores) else 0))
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(rows, indent=2)+'\n')
    print(json.dumps(dict(captures=len(rows), boxes=sum(r['boxes'] for r in rows),
                         max_box_error=max(r['max_box_error'] for r in rows),
                         max_score_error=max(r['max_score_error'] for r in rows)), indent=2))


if __name__ == '__main__': main()
