"""Check layout preprocessing and portable graphs against captured native inputs.

The original graphs are evaluated in builtin-only fragments, with their two
custom operations evaluated independently in NumPy. Compare that reference to
the converted graph. Does not modify production models or recognition code.
"""
import argparse
import copy
import json
import math
from collections import Counter
from pathlib import Path

import flatbuffers
import numpy as np
from ai_edge_litert import schema_py_generated as S
from ai_edge_litert.interpreter import Interpreter


def features(trace):
    result = []
    for box, extra in zip(trace['boxes'], trace['extra']):
        x, y, w, h = np.array(box[:4], np.float32) / np.float32(trace['scale'])
        angle = np.float32(box[4] * math.pi / 180)
        c, s = np.float32(math.cos(angle)), np.float32(math.sin(angle))
        corners = [(x, y), (x+c*w, y+s*w), (x+c*w-s*h, y+s*w+c*h), (x-s*h, y+c*h)]
        f = [w, h, angle, c, s]
        for px, py in corners:
            f += [px, px*c, px*s, py, py*c, py*s]
        result += f + extra
    return np.array(result, np.float32)


def run_portable(path, arrays):
    interpreter = Interpreter(model_path=str(path), num_threads=1)
    for spec, array in zip(interpreter.get_input_details(), arrays):
        interpreter.resize_tensor_input(spec['index'], array.shape)
    interpreter.allocate_tensors()
    for spec, array in zip(interpreter.get_input_details(), arrays):
        interpreter.set_tensor(spec['index'], array.astype(spec['dtype']))
    interpreter.invoke()
    return interpreter.get_tensor(interpreter.get_output_details()[0]['index'])


def run_reference(path, arrays):
    model = S.ModelT.InitFromPackedBuf(path.read_bytes(), 0)
    graph = model.subgraphs[0]
    values = dict(zip(graph.inputs, arrays))

    def constant(index):
        tensor = graph.tensors[index]
        buf = model.buffers[tensor.buffer].data
        return tensor.buffer != 0 and (buf is not None or list(tensor.shape) == [0])

    def evaluate(ops):
        if not ops:
            return
        produced = set()
        inputs = set()
        for op in ops:
            inputs.update(int(i) for i in op.inputs if i >= 0 and i not in produced and not constant(i))
            produced.update(int(i) for i in op.outputs)
        fragment = copy.deepcopy(model)
        g = fragment.subgraphs[0]
        g.operators = ops
        g.inputs, g.outputs = sorted(inputs), sorted(produced)
        for i in g.inputs:
            g.tensors[i].shape = list(values[i].shape)
            g.tensors[i].shapeSignature = list(values[i].shape)
        builder = flatbuffers.Builder(200000)
        builder.Finish(fragment.Pack(builder), b'TFL3')
        interpreter = Interpreter(model_content=bytes(builder.Output()), num_threads=1)
        interpreter.allocate_tensors()
        for i in inputs:
            interpreter.set_tensor(i, values[i])
        interpreter.invoke()
        for i in produced:
            values[i] = interpreter.get_tensor(i)

    pending = []
    for op in graph.operators:
        custom = model.operatorCodes[op.opcodeIndex].customCode
        if custom is None:
            pending.append(op)
            continue
        evaluate(pending); pending = []
        if custom == b'Bincount':
            ids, size = (values[i] for i in op.inputs[:2])
            if np.any(ids < 0):
                raise ValueError('Bincount IDs must be nonnegative')
            values[op.outputs[0]] = np.bincount(ids, minlength=int(size))[:int(size)].astype(np.int64)
        elif custom == b'UnsortedSegmentSum':
            data, ids, size = (values[i] for i in op.inputs)
            output = np.zeros((int(size),) + data.shape[1:], dtype=data.dtype)
            keep = (ids >= 0) & (ids < int(size))
            np.add.at(output, ids[keep], data[keep])
            values[op.outputs[0]] = output
        else:
            raise ValueError(custom)
    evaluate(pending)
    return values[graph.outputs[0]]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('geometry', type=Path)
    ap.add_argument('tensors', type=Path)
    ap.add_argument('assets', type=Path)
    ap.add_argument('portable', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    rows = []
    for path in sorted(args.geometry.glob('trace-*.json')):
        geometry = json.loads(path.read_text())
        native = json.loads((args.tensors / path.name.replace('trace-', 'tensors-')).read_text())
        assert geometry['tag'] == native['tag'] and geometry['count'] == native['count']
        actual = np.array(native['features'], np.float32)
        predicted = features(geometry)
        error = float(np.max(np.abs(actual-predicted)))
        np.testing.assert_allclose(predicted, actual, rtol=2e-6, atol=2e-7)
        edges = np.array(geometry['edges'], np.int64)
        # These are separate reference runs: hash iteration changes edge order
        # and direction. Both graphs explicitly symmetrize the edge list.
        native_edges = list(zip(native['source'], native['destination']))
        assert Counter(tuple(sorted(e)) for e in edges) == Counter(tuple(sorted(e)) for e in native_edges)
        arrays = [actual, np.array(native['source'], np.int64), np.array(native['destination'], np.int64)]
        stage = 'line_splitting' if geometry['feature_name'] == 'word_feature' else 'line_clustering'
        converted = run_portable(args.portable / (stage + '.tflite'), arrays)
        reference = run_reference(args.assets / 'gocr/layout' / (stage + '_custom_ops') / 'model.tflite', arrays)
        np.testing.assert_array_equal(converted, reference)
        row = dict(file=geometry['tag'], stage=stage, nodes=geometry['count'], edges=len(edges),
                   max_feature_error=error, labels=len(converted), matching_labels=int(np.sum(converted == reference)))
        rows.append(row)
        print(row, flush=True)
        fixture = dict(tag=geometry['tag'], stage=stage, inputs=[a.tolist() for a in arrays], expected=reference.tolist())
        (args.portable / (path.stem + '.json')).write_text(json.dumps(fixture))
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(rows, indent=2) + '\n')


if __name__ == '__main__':
    main()
