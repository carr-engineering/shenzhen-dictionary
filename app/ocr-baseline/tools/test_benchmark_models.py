import unittest
import tempfile
from pathlib import Path

import numpy as np
import onnx
import onnxruntime as ort
from onnx import helper, numpy_helper, TensorProto
from rapidocr.ch_ppocr_rec.utils import CTCLabelDecode

from benchmark_models import RecordingDecoder, ctc_emissions
from benchmark_oracle import aligned_pairs
from pack_onnx_fp16_weights import pack


class CandidateDecoderTest(unittest.TestCase):
    def test_ctc_repeat_blank_and_alternatives_preserve_upstream_top1(self):
        decoder = CTCLabelDecode(character=["中", "文"])
        predictions = np.array([[
            [.05, .8, .1, .05], [.05, .7, .2, .05],
            [.9, .04, .04, .02], [.05, .1, .8, .05],
        ]], dtype=np.float32)
        expected = decoder(predictions, True)
        actual = RecordingDecoder(decoder)(predictions, True)
        self.assertEqual(actual[0], expected[0])
        self.assertEqual(actual[0][0][0], "中文")
        emissions = actual[1][0].ctc_emissions
        self.assertEqual([e["frame"] for e in emissions], [0, 3])
        self.assertEqual([e["alts"][0][0] for e in emissions], ["中", "文"])
        self.assertEqual([e["alts"][1][0] for e in emissions], ["文", "中"])

    def test_equal_score_candidates_keep_argmax_first(self):
        emissions = ctc_emissions(np.array([[.05, .45, .45, .05]]), ["blank", "中", "文", " "])
        self.assertEqual(emissions[0]["text"], "中")
        self.assertEqual(emissions[0]["alts"][0][0], "中")

    def test_oracle_alignment_counts_deletions_as_missing(self):
        self.assertEqual(aligned_pairs("中文", "中"), [(0, 0), (1, None)])
        self.assertEqual(aligned_pairs("中文", "山中文"), [(None, 0), (0, 1), (1, 2)])

    def test_storage_packing_keeps_float32_interface_and_close_outputs(self):
        graph = helper.make_graph(
            [helper.make_node("MatMul", ["x", "w"], ["y"])], "packing",
            [helper.make_tensor_value_info("x", TensorProto.FLOAT, [1, 2])],
            [helper.make_tensor_value_info("y", TensorProto.FLOAT, [1, 2])],
            [numpy_helper.from_array(np.array([[.12345, -.23456], [.45678, .67891]], np.float32), "w")])
        model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 18)], ir_version=10)
        with tempfile.TemporaryDirectory() as tmp:
            source, packed = Path(tmp) / "original.onnx", Path(tmp) / "packed.onnx"
            onnx.save(model, source)
            pack(source, packed)
            options = ort.SessionOptions(); options.intra_op_num_threads = 1
            original = ort.InferenceSession(str(source), options, providers=["CPUExecutionProvider"])
            converted = ort.InferenceSession(str(packed), options, providers=["CPUExecutionProvider"])
            image = {"x": np.array([[1.2, -.8]], np.float32)}
            np.testing.assert_allclose(converted.run(None, image)[0], original.run(None, image)[0], atol=.001)
            self.assertEqual(converted.get_inputs()[0].type, "tensor(float)")
            self.assertEqual(converted.get_outputs()[0].type, "tensor(float)")


if __name__ == "__main__":
    unittest.main()
