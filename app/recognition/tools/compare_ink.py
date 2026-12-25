"""Compares the ONNX handwriting network with the TensorFlow Lite original it was converted from.

  uv run --no-project --python 3.12 --with ai-edge-litert --with onnxruntime==1.24.3 --with numpy \
      tools/compare_ink.py <chinese-handwritting workspace> <chinese_lstm_4x192.tflite> <ink.onnx> <graphicsZh*.txt> [count]

Draws characters from an AnimCJK graphics file (one JSON per line, with `character` and `medians`) with
the wobble, slant and uneven size of handwriting, runs both networks on the same features and reports
how often each reads the drawn character and how often they agree. About a minute for 1,500 drawings.
"""
import json
import random
import sys
import time
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np


def drawing(medians, rng):
    slant, stretch, turn = rng.gauss(0, .10), rng.uniform(.85, 1.15), rng.gauss(0, .06)
    strokes = []
    for median in medians:
        dx, dy, size = rng.gauss(0, 18), rng.gauss(0, 18), rng.uniform(.92, 1.08)
        points = np.array(median, float) * [1, -1] + [0, 900]   # the file's y axis points up
        length = np.r_[0, np.cumsum(np.hypot(*np.diff(points, axis=0).T))]
        at = np.linspace(0, length[-1], max(4, int(length[-1] / 28)))
        points = np.c_[np.interp(at, length, points[:, 0]), np.interp(at, length, points[:, 1])]
        middle = points.mean(0)
        points = (points - middle) * size + middle + [dx, dy] + np.cumsum(np.random.default_rng(rng.randrange(1 << 30)).normal(0, 2.2, points.shape), 0)
        x = (points[:, 0] + slant * points[:, 1]) * stretch
        y = points[:, 1] + turn * points[:, 0]
        strokes.append([[round(a * .4, 1), round(b * .4, 1)] for a, b in zip(x, y)])
    return strokes


def work(job):
    workspace, tflite_path, onnx_path, entries, seed = job
    sys.path.insert(0, str(Path(workspace) / "native-ink"))
    import onnxruntime as ort
    from ai_edge_litert.interpreter import Interpreter, OpResolverType
    from features import encode
    from recognizer import is_han, single_character_scores
    labels = json.loads((Path(workspace) / "native-ink/models/labels.json").read_text())
    han = np.array([i for i, c in enumerate(labels) if is_han(c)])
    lite = Interpreter(model_path=tflite_path, num_threads=1,
                       experimental_op_resolver_type=OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES)
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    net = ort.InferenceSession(onnx_path, options, providers=["CPUExecutionProvider"])
    rng, rows = random.Random(seed), []
    for character, medians in entries:
        x = np.asarray(encode(drawing(medians, rng)), np.float32).reshape(-1, 1, 10)
        start = time.perf_counter()
        lite.resize_tensor_input(0, x.shape)
        lite.allocate_tensors()
        lite.reset_all_variables()
        lite.set_tensor(0, x)
        lite.invoke()
        a = lite.get_tensor(lite.get_output_details()[0]["index"]).reshape(len(x), -1)
        middle = time.perf_counter()
        b = net.run(None, {"input": x})[0].reshape(len(x), -1)
        end = time.perf_counter()
        ranked = [[labels[i] for i in han[np.argsort(-single_character_scores(z)[han], kind="stable")[:10]]] for z in (a, b)]
        rows.append((character, *ranked, float(np.abs(a - b).max()), middle - start, end - middle))
    return rows


def main():
    workspace, tflite_path, onnx_path, graphics = sys.argv[1:5]
    count = int(sys.argv[5]) if len(sys.argv) > 5 else 1500
    labels = set(json.loads((Path(workspace) / "native-ink/models/labels.json").read_text()))
    entries = []
    for line in open(graphics, encoding="utf-8"):
        d = json.loads(line)
        if d["character"] in labels:
            entries.append((d["character"], d["medians"]))
    entries = random.Random(1).sample(entries, min(count, len(entries)))
    with ProcessPoolExecutor(4) as pool:
        rows = [r for part in pool.map(work, [(workspace, tflite_path, onnx_path, entries[i::4], i) for i in range(4)]) for r in part]
    n = len(rows)
    share = lambda f: f"{100 * sum(map(f, rows)) / n:.2f}%"
    print(f"{n} drawings of {len({r[0] for r in rows})} characters")
    print("read correctly, first answer:   TensorFlow Lite", share(lambda r: r[1][0] == r[0]), " ONNX", share(lambda r: r[2][0] == r[0]))
    print("drawn character in the first 10: TensorFlow Lite", share(lambda r: r[0] in r[1]), " ONNX", share(lambda r: r[0] in r[2]))
    print("same first answer:", share(lambda r: r[1][0] == r[2][0]), " same first ten, any order:", share(lambda r: set(r[1]) == set(r[2])))
    print(f"largest output difference {max(r[3] for r in rows):.2f}; mean time {1e3 * sum(r[4] for r in rows) / n:.1f} ms -> {1e3 * sum(r[5] for r in rows) / n:.1f} ms")


if __name__ == "__main__":
    main()
