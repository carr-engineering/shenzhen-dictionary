"""Makes the text detector of the Qualcomm NPU add-on (app/qualcomm/compiler, ARCH-201) from the app's own.

  data/model-bench/venv/bin/python tools/pack_npu_detector.py [<det-npu.onnx>]      (from ocr-baseline/)

The Hexagon NPU computes in whole numbers. Accuracy depends on how few steps are rounded, so the graph
is first tidied without changing what it computes: scale, shift and batch-norm steps are folded into the
convolutions next to them, and the spelled-out HardSwish becomes the operator (328 -> 177 steps, largest
change of the output 0.00002). Then activations and weights become 16-bit integers whose ranges come
from 24 photographs of the ReCTS training set that the accuracy sample does not use. Height and width
stay free under the names the app fixes them by.

A second file, det-npu-w8.onnx, keeps the weights in 8 bits. The app uses it for 1920 x 2560, where the
chip compiler finds no room for the 16-bit ones on a Snapdragon 8s Gen 3. Measured on the chip itself (Snapdragon 8s Gen 3, 83
labelled photographs): 93.9 % of the characters found against 92.2 % on the CPU.

Compile it for V73 afterwards: app/tools/compile-qualcomm-detector.sh.

Derived from Apache-2.0 PaddleOCR weights.
"""
import collections
import glob
import random
import sys
import tempfile
from pathlib import Path

import cv2
import numpy as np
import onnx
import onnxruntime as ort
from onnx import helper as h
from onnx import numpy_helper as nh
from onnx import version_converter
from onnxruntime.quantization import CalibrationDataReader, QuantType, quantize
from onnxruntime.quantization.execution_providers.qnn import get_qnn_qdq_config

BASE = Path(__file__).resolve().parents[1]
SOURCE = BASE.parent / "recognition/src/androidMain/assets/models/ocr2/det.onnx"
TARGET = BASE.parent / "qualcomm/compiler/src/main/assets/models/ocr2-npu/det-npu.onnx"
DIMS = ("p2o.DynamicDimension.0", "p2o.DynamicDimension.1", "p2o.DynamicDimension.2")
HEIGHT, WIDTH, PHOTOS = 1280, 960, 24


def fixed(source, target):
    """The graph for one input size, constants folded by ONNX Runtime."""
    options = ort.SessionOptions()
    for name, value in zip(DIMS, (1, HEIGHT, WIDTH)):
        options.add_free_dimension_override_by_name(name, value)
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    options.optimized_model_filepath = str(target)
    ort.InferenceSession(str(source), options, providers=["CPUExecutionProvider"])
    model = onnx.load(target)
    standard = [o for o in model.opset_import if o.domain == ""]
    del model.opset_import[:]
    model.opset_import.extend(standard)
    return version_converter.convert_version(model, 17)


def simplify(m):
    g = m.graph
    ini = {i.name: nh.to_array(i).astype("f") if i.data_type == 1 else nh.to_array(i) for i in g.initializer}
    def users(t): return [n for n in g.node if t in n.input]
    def producer(t): return next((n for n in g.node if t in n.output),None)
    outs={o.name for o in g.output}; uid=[0]
    def new(a): uid[0]+=1; k=f'folded_{uid[0]}'; ini[k]=np.asarray(a,'f'); return k
    def scalar(n):
        for i,t in enumerate(n.input):
            if t in ini and ini[t].size==1: return float(ini[t].ravel()[0]),n.input[1-i]
        return None,None
    def perchan(n,ch):
        for i,t in enumerate(n.input):
            if t in ini and (ini[t].size==1 or (ini[t].ndim==4 and ini[t].shape==(1,ch,1,1))): return ini[t].reshape(-1)*np.ones(ch,'f'),n.input[1-i]
        return None,None
    cnt=collections.Counter(); changed=True
    while changed:
        changed=False
        for c in list(g.node):
            if c.op_type not in('Conv','ConvTranspose'): continue
            o=c.output[0]; u=users(o)
            if len(u)!=1 or o in outs: continue
            n=u[0]; w=ini[c.input[1]]; gr=next((a.i for a in c.attribute if a.name=='group'),1); ch=w.shape[0] if c.op_type=='Conv' else w.shape[1]*gr
            if c.op_type=='ConvTranspose' and gr!=1: continue
            sh=(-1,1,1,1) if c.op_type=='Conv' else (1,-1,1,1); b=ini[c.input[2]] if len(c.input)>2 else np.zeros(ch,'f')
            if n.op_type in('Mul','Add'):
                s,_=perchan(n,ch)
                if s is None: continue
                if n.op_type=='Mul': w,b=w*s.reshape(sh),b*s
                else: b=b+s
            elif n.op_type=='BatchNormalization':
                sc,bi,mu,va=[ini[t] for t in n.input[1:5]]; e=next((a.f for a in n.attribute if a.name=='epsilon'),1e-5); k=sc/np.sqrt(va+e); w,b=w*k.reshape(sh),(b-mu)*k+bi
            else: continue
            W,B=new(w),new(b); del c.input[1:]; c.input.extend([W,B]); c.output[0]=n.output[0]; g.node.remove(n); cnt[c.op_type+'+'+n.op_type]+=1; changed=True
    # scale/shift before an unpadded convolution
    for c in list(g.node):
        if c.op_type!='Conv': continue
        while True:
            p=producer(c.input[0]); pads=next((list(a.ints) for a in c.attribute if a.name=='pads'),[0]*4)
            if p is None or p.op_type not in('Mul','Add') or len(users(p.output[0]))!=1 or (p.op_type=='Add' and any(pads)): break
            s,src=scalar(p)
            if s is None: break
            w=ini[c.input[1]]; b=ini[c.input[2]] if len(c.input)>2 else np.zeros(w.shape[0],'f')
            if p.op_type=='Mul': w=w*s
            else: b=b+s*w.sum(axis=(1,2,3))
            W,B=new(w),new(b); del c.input[:]; c.input.extend([src,W,B]); g.node.remove(p); cnt['before Conv '+p.op_type]+=1
    for d in list(g.node):   # x * clip(x + 3, 0, 6) / 6
        if d.op_type!='Div' or scalar(d)[0]!=6: continue
        mu=producer(d.input[0])
        if mu is None or mu.op_type!='Mul': continue
        for i in(0,1):
            cl=producer(mu.input[i]); x=mu.input[1-i]
            if cl is None or cl.op_type!='Clip': continue
            ad=producer(cl.input[0])
            if ad is None or ad.op_type!='Add' or scalar(ad)!=(3.0,x): continue
            at=list(g.node).index(ad); hs=h.make_node('HardSwish',[x],[d.output[0]],name=d.name+'_hs')
            for n in(ad,cl,mu,d): g.node.remove(n)
            g.node.insert(at,hs); cnt['HardSwish']+=1; break
    used = {t for n in g.node for t in n.input}
    del g.initializer[:]
    g.initializer.extend(nh.from_array(np.asarray(v), k) for k, v in ini.items() if k in used)
    del g.value_info[:]
    have = {i.name for i in g.initializer} | {i.name for i in g.input} | {""}
    order, rest = [], list(g.node)
    while rest:
        ready = [n for n in rest if all(t in have for t in n.input)]
        assert ready, "the graph has a cycle"
        order += ready
        have |= {o for n in ready for o in n.output}
        rest = [n for n in rest if n not in ready]
    del g.node[:]
    g.node.extend(order)
    m = onnx.shape_inference.infer_shapes(m)
    onnx.checker.check_model(m)
    print("folded", dict(cnt), "steps left", len(m.graph.node))
    return m


def photographs():
    used = set((BASE / "results/rects-0-before/sample.txt").read_text().split())
    files = [f for f in sorted(glob.glob(str(BASE / "data/rects/img/*"))) if Path(f).name not in used]
    random.Random(1).shuffle(files)
    return files[:PHOTOS]


def tensor(path):
    image = cv2.imread(path)
    k = max(HEIGHT / image.shape[0], WIDTH / image.shape[1])
    image = cv2.resize(image, None, fx=k + 1e-3, fy=k + 1e-3)[:HEIGHT, :WIDTH]
    return ((image.astype("f") / 255 - [0.485, 0.456, 0.406]) / [0.229, 0.224, 0.225]).transpose(2, 0, 1)[None].astype("f")


class Photographs(CalibrationDataReader):
    def __init__(self):
        self.files = iter(photographs())

    def get_next(self):
        f = next(self.files, None)
        return None if f is None else {"x": tensor(f)}


def free(m):
    """Height and width free again, as in the app's detector."""
    del m.graph.value_info[:]
    for value in (m.graph.input[0], m.graph.output[0]):
        dims = value.type.tensor_type.shape.dim
        for i, name in ((0, DIMS[0]), (2, DIMS[1]), (3, DIMS[2])):
            dims[i].Clear()
            dims[i].dim_param = name
    return m


def text(path, x):
    return ort.InferenceSession(str(path), providers=["CPUExecutionProvider"]).run(None, {"x": x})[0]


def main():
    target = Path(sys.argv[1]) if len(sys.argv) > 1 else TARGET
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as folder:
        folder = Path(folder)
        simple = folder / "simple.onnx"
        onnx.save(simplify(fixed(SOURCE, folder / "fixed.onnx")), simple)
        x = tensor(photographs()[0])
        expected = text(SOURCE, x)
        print("largest change by tidying %.6f" % np.abs(expected - text(simple, x)).max())
        for weights, path in ((QuantType.QInt16, target), (QuantType.QInt8, target.with_name(target.stem + "-w8.onnx"))):
            quantize(str(simple), str(folder / "q.onnx"), get_qnn_qdq_config(
                str(simple), Photographs(), activation_type=QuantType.QUInt16, weight_type=weights, per_channel=True))
            onnx.save(free(onnx.load(folder / "q.onnx")), path)
            a, b = expected > 0.3, text(path, x) > 0.3
            print(path, path.stat().st_size, "overlap of the text pixels, computed here: %.4f" % ((a & b).sum() / (a | b).sum()))


if __name__ == "__main__":
    main()
