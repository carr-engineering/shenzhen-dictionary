"""Development harness: serves the handwriting graph to the JVM unit tests over stdin/stdout.

The Android build runs the graph with LiteRT on the device. On the host there is no JVM LiteRT, so
the optional host handwriting test (InkGoldenTest.inkRecognisesReferenceDrawings, through HostNets)
starts this script with a Python that has `ai_edge_litert` and `numpy` (for example
PYTHONPATH=<workspace>/web-ocr/research/python python3.12).

Protocol (binary, one request at a time):
  ink <frames>\n + frames*10 float32 LE   -> <frames> <classes>\n + frames*classes float32 LE
"""
import sys
import numpy as np
from ai_edge_litert.interpreter import Interpreter, OpResolverType

root = sys.argv[1]


def load(path):
    return Interpreter(model_path=f"{root}/{path}", experimental_op_resolver_type=OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES)


ink = None
stdin, stdout = sys.stdin.buffer, sys.stdout.buffer


def read(n):
    data = stdin.read(n)
    if len(data) != n:
        raise EOFError
    return data


while True:
    header = stdin.readline()
    if not header:
        break
    parts = header.decode().split()
    if parts[0] == "ink":
        frames = int(parts[1])
        if ink is None:
            ink = load("ink/chinese_lstm_4x192.tflite")
        x = np.frombuffer(read(frames * 40), "<f4").reshape(frames, 1, 10)
        ink.resize_tensor_input(0, x.shape)
        ink.allocate_tensors()
        ink.reset_all_variables()
        ink.set_tensor(0, x)
        ink.invoke()
        out = ink.get_tensor(ink.get_output_details()[0]["index"]).reshape(frames, -1).astype("<f4")
        stdout.write(f"{out.shape[0]} {out.shape[1]}\n".encode() + out.tobytes())
    else:
        raise ValueError(header)
    stdout.flush()
