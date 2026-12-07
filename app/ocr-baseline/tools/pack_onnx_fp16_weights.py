"""Store ONNX weights as FP16; cast them to FP32 for the unchanged CPU operators.

This reduces download/storage size, not FP32 inference memory. It is not full
FP16 inference. The rounded weights must be evaluated as a new model artifact.
Derived from Apache-2.0 PaddleOCR weights; retain their license and attribution.
"""
import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper


def pack(source, destination, attribution="Baidu/PaddleOCR, Apache-2.0"):
    model = onnx.load(source)
    nodes = []
    tensors = []
    converted = 0
    names = {v.name for v in model.graph.initializer}
    names.update(output for n in model.graph.node for output in n.output)
    for tensor in model.graph.initializer:
        if tensor.data_type != TensorProto.FLOAT:
            tensors.append(tensor)
            continue
        values = numpy_helper.to_array(tensor)
        if not np.isfinite(values).all() or np.max(np.abs(values), initial=0) > 65504:
            tensors.append(tensor)
            continue
        stored_name = tensor.name + "__stored_fp16"
        if stored_name in names:
            raise ValueError(f"Name collision: {stored_name}")
        names.add(stored_name)
        tensors.append(numpy_helper.from_array(values.astype(np.float16), stored_name))
        nodes.append(helper.make_node("Cast", [stored_name], [tensor.name], to=TensorProto.FLOAT))
        converted += 1
    original_nodes = list(model.graph.node)
    del model.graph.node[:]
    model.graph.node.extend(nodes + original_nodes)
    del model.graph.initializer[:]
    model.graph.initializer.extend(tensors)
    metadata = {p.key: p.value for p in model.metadata_props}
    metadata["szdict.weight_storage"] = "FP16 initializers with FP32 Cast; original operators and IO stay FP32"
    metadata["szdict.source_sha256"] = hashlib.sha256(source.read_bytes()).hexdigest()
    metadata["szdict.modification_notice"] = "Weights rounded to FP16 for storage by Shenzhen Dictionary evaluation; original attribution: " + attribution
    helper.set_model_props(model, metadata)
    onnx.checker.check_model(model)
    destination.parent.mkdir(parents=True, exist_ok=True)
    onnx.save(model, destination)
    record = {"source": str(source), "source_sha256": metadata["szdict.source_sha256"],
              "file": str(destination), "sha256": hashlib.sha256(destination.read_bytes()).hexdigest(),
              "bytes": destination.stat().st_size, "converted_tensors": converted,
              "license": "Apache-2.0", "storage_only": True}
    destination.with_suffix(".provenance.json").write_text(json.dumps(record, indent=2) + "\n")
    return record


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("source", type=Path)
    ap.add_argument("destination", type=Path)
    ap.add_argument("--attribution", default="Baidu/PaddleOCR, Apache-2.0")
    args = ap.parse_args()
    print(json.dumps(pack(args.source, args.destination, args.attribution)))


if __name__ == "__main__":
    main()
