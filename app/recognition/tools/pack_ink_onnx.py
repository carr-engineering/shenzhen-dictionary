"""Converts the handwriting network from TensorFlow Lite to ONNX, so the app needs one runtime.

  uv run --no-project --python 3.12 --with onnx==1.23.2 --with numpy==2.5.4 --with protobuf==7.36.2 \
      --with tflite==2.18.0 tools/pack_ink_onnx.py <chinese_lstm_4x192.tflite> <ink.onnx>

Run by fetch_models.sh. The weights are not re-quantised: the source stores each gate's matrix as
8-bit integers with one scale, and DynamicQuantizeLSTM takes one scale per gate and unit, so the
integers and scales are carried over as they are. As in the source, the activations are quantised at
run time. TensorFlow Lite also limits the cell state to ±50, which no input reaches in practice
(checked with compare_ink.py); ONNX has no such limit.
"""
import sys
from pathlib import Path

import numpy as np
import onnx
import tflite
from onnx import TensorProto, helper, numpy_helper

LSTM, FULLY_CONNECTED = 52, 9
GATES = {"i": 0, "f": 1, "c": 2, "o": 3}   # TensorFlow Lite's order of a cell's matrices
ORDER = "iofc"                             # ONNX's


def convert(source: Path, destination: Path) -> None:
    model = tflite.Model.GetRootAsModel(source.read_bytes(), 0)
    graph = model.Subgraphs(0)

    def tensor(op, index):
        t = graph.Tensors(op.Inputs(index))
        raw = model.Buffers(t.Buffer()).DataAsNumpy()
        shape = t.ShapeAsNumpy()
        if t.Type() == tflite.TensorType.FLOAT32:
            return np.frombuffer(raw.tobytes(), "<f4").reshape(shape), None
        q = t.Quantization()
        assert t.Type() == tflite.TensorType.UINT8 and q.ScaleLength() == 1 and q.ZeroPoint(0) == 0
        # The hybrid kernels of this generation read these bytes as signed, symmetric around zero.
        return np.frombuffer(raw.tobytes(), np.int8).reshape(shape), np.float32(q.Scale(0))

    nodes, weights = [], []

    def constant(name, value):
        weights.append(numpy_helper.from_array(np.ascontiguousarray(value), name))
        return name

    value = "input"
    layers = graph.OperatorsLength() - 1
    for layer in range(layers):
        op = graph.Operators(layer)
        code = model.OperatorCodes(op.OpcodeIndex())
        assert max(code.BuiltinCode(), code.DeprecatedBuiltinCode()) == LSTM
        kernels = {"W": [], "R": []}
        scales = {"W": [], "R": []}
        biases = []
        for first in (1, 18):   # the forward cell's inputs, then the backward one's
            for kind, start in (("W", first), ("R", first + 4)):
                gates = [tensor(op, start + GATES[g]) for g in ORDER]
                kernels[kind].append(np.concatenate([w for w, _ in gates]).T)   # [inputs, 4 × units]
                scales[kind].append(np.concatenate([np.full(len(w), s, np.float32) for w, s in gates]))
            bias = np.concatenate([tensor(op, first + 11 + GATES[g])[0] for g in ORDER])
            biases.append(np.concatenate([bias, np.zeros_like(bias)]))
        units = kernels["R"][0].shape[0]
        name = f"lstm{layer + 1}"
        inputs = [value, constant(f"{name}.W", np.stack(kernels["W"])), constant(f"{name}.R", np.stack(kernels["R"])),
                  constant(f"{name}.B", np.stack(biases)), "", "", "", ""]
        for kind in "WR":
            scale = np.stack(scales[kind])
            inputs += [constant(f"{name}.{kind}_scale", scale),
                       constant(f"{name}.{kind}_zero", np.zeros(scale.shape, np.int8))]
        nodes += [
            helper.make_node("DynamicQuantizeLSTM", inputs, [f"{name}.Y"], name, domain="com.microsoft",
                             direction="bidirectional", hidden_size=units),
            # [frames, directions, 1, units] → [frames, 1, directions × units]
            helper.make_node("Transpose", [f"{name}.Y"], [f"{name}.T"], perm=[0, 2, 1, 3]),
            helper.make_node("Reshape", [f"{name}.T", "merged"], [f"{name}.out"]),
        ]
        value = f"{name}.out"
    constant("merged", np.array([0, 0, -1], np.int64))

    op = graph.Operators(layers)
    code = model.OperatorCodes(op.OpcodeIndex())
    assert max(code.BuiltinCode(), code.DeprecatedBuiltinCode()) == FULLY_CONNECTED
    kernel, scale = tensor(op, 1)
    bias, _ = tensor(op, 2)
    nodes.append(helper.make_node(
        "DynamicQuantizeMatMul",
        [value, constant("fc.weight", kernel.T), constant("fc.scale", np.array([scale], np.float32)),
         constant("fc.zero", np.zeros(1, np.int8)), constant("fc.bias", bias)],
        ["output"], "fc", domain="com.microsoft"))

    float32 = TensorProto.FLOAT
    onnx_graph = helper.make_graph(
        nodes, "ink",
        [helper.make_tensor_value_info("input", float32, ["frames", 1, 10])],
        [helper.make_tensor_value_info("output", float32, ["frames", 1, len(bias)])], weights)
    result = helper.make_model(onnx_graph, producer_name="szdict", ir_version=9, opset_imports=[
        helper.make_opsetid("", 14), helper.make_opsetid("com.microsoft", 1)])
    helper.set_model_props(result, {"source": "Google ML Kit Digital Ink chinese_lstm_4x192, converted from TensorFlow Lite"})
    destination.write_bytes(result.SerializeToString(deterministic=True))


if __name__ == "__main__":
    convert(Path(sys.argv[1]), Path(sys.argv[2]))
