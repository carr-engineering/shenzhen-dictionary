"""Evaluation-only conversion of cached ML Kit layout graphs to standard TFLite ops.

Weights are unchanged. Bincount (empty weights) becomes OneHot/Sum/Cast;
UnsortedSegmentSum becomes the equivalent standard operator. No downloads.
Run with the existing research PYTHONPATH, giving the cached assets directory
and an ignored output directory. Production assets are never overwritten.
"""
import argparse
from pathlib import Path

import flatbuffers
import numpy as np
from ai_edge_litert import schema_py_generated as S


def convert(source: Path, destination: Path):
    model = S.ModelT.InitFromPackedBuf(source.read_bytes(), 0)
    graph = model.subgraphs[0]

    def opcode(code):
        for i, op in enumerate(model.operatorCodes):
            if op.builtinCode == code and op.customCode is None:
                return i
        op = S.OperatorCodeT()
        op.builtinCode = code
        op.deprecatedBuiltinCode = min(code, 127)
        op.version = 1
        model.operatorCodes.append(op)
        return len(model.operatorCodes) - 1

    def tensor(name, dtype, shape, data=None):
        t = S.TensorT()
        t.name = name.encode()
        t.type = dtype
        t.shape = shape
        t.shapeSignature = [-1] * len(shape) if data is None else shape
        if data is not None:
            b = S.BufferT()
            b.data = np.frombuffer(np.asarray(data, dtype=np.int32).tobytes(), dtype=np.uint8)
            model.buffers.append(b)
            t.buffer = len(model.buffers) - 1
        graph.tensors.append(t)
        return len(graph.tensors) - 1

    def operation(code, inputs, outputs, option_type, options):
        op = S.OperatorT()
        op.opcodeIndex = opcode(code)
        op.inputs, op.outputs = inputs, outputs
        op.builtinOptionsType, op.builtinOptions = option_type, options
        return op

    operators = []
    replaced = {}
    for op in graph.operators:
        custom = model.operatorCodes[op.opcodeIndex].customCode
        if custom == b'UnsortedSegmentSum':
            inputs = list(op.inputs)
            # The standard kernel requires INT32 IDs; these graph IDs are node
            # indices, bounded by the INT32 num_segments input.
            ids = tensor('segment_ids_i32_' + str(len(operators)), S.TensorType.INT32, [1])
            cast = S.CastOptionsT(); cast.inDataType = S.TensorType.INT64; cast.outDataType = S.TensorType.INT32
            operators.append(operation(S.BuiltinOperator.CAST, [inputs[1]], [ids], S.BuiltinOptions.CastOptions, cast))
            inputs[1] = ids
            operators.append(operation(S.BuiltinOperator.UNSORTED_SEGMENT_SUM,
                inputs, list(op.outputs), S.BuiltinOptions.UnsortedSegmentSumOptions,
                S.UnsortedSegmentSumOptionsT()))
        elif custom == b'Bincount':
            # This model uses integer IDs, scalar size, and empty INT64 weights.
            weights = graph.tensors[op.inputs[2]]
            if list(weights.shape) != [0]:
                raise ValueError('Only the verified unweighted Bincount contract is supported')
            one = tensor('bincount_one', S.TensorType.INT32, [], 1)
            zero = tensor('bincount_zero', S.TensorType.INT32, [], 0)
            axis = tensor('bincount_axis', S.TensorType.INT32, [1], [0])
            hot = tensor('bincount_hot', S.TensorType.INT32, [1, 1])
            count = tensor('bincount_count', S.TensorType.INT32, [1])
            oh = S.OneHotOptionsT(); oh.axis = -1
            red = S.ReducerOptionsT(); red.keepDims = False
            cast = S.CastOptionsT(); cast.inDataType = S.TensorType.INT32; cast.outDataType = S.TensorType.INT64
            operators.extend([
                operation(S.BuiltinOperator.ONE_HOT, [op.inputs[0], op.inputs[1], one, zero], [hot], S.BuiltinOptions.OneHotOptions, oh),
                operation(S.BuiltinOperator.SUM, [hot, axis], [count], S.BuiltinOptions.ReducerOptions, red),
                operation(S.BuiltinOperator.CAST, [count], list(op.outputs), S.BuiltinOptions.CastOptions, cast),
            ])
        else:
            operators.append(op)
        if custom is not None:
            name = custom.decode()
            replaced[name] = replaced.get(name, 0) + 1
    if replaced != {'Bincount': 1, 'UnsortedSegmentSum': 8}:
        raise ValueError(f'Unexpected custom operators: {replaced}')
    # The bundled browser binding does not expose INT64 tensor data. Keep the
    # graph internals unchanged, and expose bounded node IDs / class IDs as I32.
    prefix = []
    inputs = list(graph.inputs)
    for position in [1, 2]:
        original = inputs[position]
        external = tensor('edge_ids_i32_' + str(position), S.TensorType.INT32, [1])
        cast = S.CastOptionsT(); cast.inDataType = S.TensorType.INT32; cast.outDataType = S.TensorType.INT64
        prefix.append(operation(S.BuiltinOperator.CAST, [external], [original], S.BuiltinOptions.CastOptions, cast))
        inputs[position] = external
    graph.inputs = inputs
    output = int(graph.outputs[0])
    final = next(op for op in operators if output in op.outputs)
    if model.operatorCodes[final.opcodeIndex].builtinCode != S.BuiltinOperator.ARG_MAX:
        raise ValueError('Expected final ArgMax')
    final.builtinOptions.outputType = S.TensorType.INT32
    graph.tensors[output].type = S.TensorType.INT32
    graph.operators = prefix + operators
    builder = flatbuffers.Builder(source.stat().st_size + 4096)
    builder.Finish(model.Pack(builder), b'TFL3')
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(builder.Output())
    return replaced


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('assets', type=Path)
    ap.add_argument('output', type=Path)
    args = ap.parse_args()
    for stage in ['line_splitting', 'line_clustering']:
        source = args.assets / 'gocr/layout' / (stage + '_custom_ops') / 'model.tflite'
        target = args.output / (stage + '.tflite')
        print(target, convert(source, target))


if __name__ == '__main__':
    main()
