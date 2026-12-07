"""Export ignored native captures for the JVM tests of shared Kotlin RPN code."""
import argparse
import base64
import json
import math
from pathlib import Path

import numpy as np
from ai_edge_litert import schema_py_generated as S


def rectangle(box):
    x, y, w, h, degrees = box
    angle = math.radians(degrees)
    return [x+w/2*math.cos(angle)-h/2*math.sin(angle),
            y+w/2*math.sin(angle)+h/2*math.cos(angle), w, h, angle]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[1])
    args = ap.parse_args(); root = args.root
    out = root/'results/native-rpn-fixtures'; out.mkdir(exist_ok=True)
    model = S.Model.GetRootAsModel((root.parent/'recognition/src/androidMain/assets/models/ocr/detector.tflite').read_bytes(), 0)
    graph = model.Subgraphs(0); quant = graph.Tensors(graph.Outputs(0)).Quantization()
    scale, zero = float(quant.Scale(0)), int(quant.ZeroPoint(0))
    lines = []
    for path in sorted((root/'results/native-detector-trace/decoder-final/native-traces').glob('decoder-*.json')):
        d = json.loads(path.read_text()); channels, width, height, batch = d['head_dims_strides'][:4]
        assert channels == 7 and batch == 1 and d['float_args'] == [.5]*4
        values = np.frombuffer(path.with_suffix('.bin').read_bytes(), '<f4')
        q = np.rint(values/scale).astype(np.int32)+zero
        assert q.min() >= 0 and q.max() <= 255
        native = json.loads(path.with_name(path.name.replace('decoder-', 'proposals-')).read_text())['tensors']
        valid = np.array(native[0]['data']) >= 0
        boxes = np.array(native[2]['data']).reshape(-1, 5)[valid]
        scores = np.array(native[1]['data'])[valid]
        lines += ['\t'.join(map(str, [path.stem, height, width, scale, zero])),
                  base64.b64encode(q.astype(np.uint8).tobytes()).decode(), str(len(boxes))]
        lines += ['\t'.join(map(str, rectangle(box)+[score])) for box, score in zip(boxes, scores)]
    (out/'decoder.txt').write_text('\n'.join(lines)+'\n')
    lines = []
    for group in ['rects500', 'photos']:
        folder = root/'results/native-suppression-trace'/group/'native-traces'
        for path in sorted(folder.glob('suppress-*.json')):
            d = json.loads(path.read_text()); expected = json.loads(path.with_name(path.name.replace('suppress-', 'kept-')).read_text())['items']
            assert not any(item['curved'] for item in d['items'])
            values = [{k: v for k, v in item.items() if k != 'scale'} for item in d['items']]
            indices = [i for i, item in enumerate(values) if item in expected]
            assert [values[i] for i in indices] == expected
            lines.append('\t'.join([d['tag'], str(len(values)), ','.join(map(str, indices))]))
            lines += ['\t'.join(map(str, rectangle(item['box'])+[item['score'], item['scale']])) for item in d['items']]
    (out/'suppression.txt').write_text('\n'.join(lines)+'\n')
    print(out)


if __name__ == '__main__': main()
