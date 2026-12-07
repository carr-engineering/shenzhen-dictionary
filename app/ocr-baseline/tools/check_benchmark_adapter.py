"""Check that recording CTC alternatives leaves upstream OCR output unchanged.

Uses already-downloaded local weights; does not fetch models. Run outside timed
benchmark runs. This verifies the adapter, not equivalence to Paddle's full app.
"""
import argparse
import json

import cv2
import numpy as np
import onnxruntime as ort
from rapidocr import RapidOCR

from benchmark_models import ROOT, CANDIDATES, configuration, make_engine, decode_image


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--candidate", choices=CANDIDATES, required=True)
    ap.add_argument("--limit", type=int, default=3)
    args = ap.parse_args()
    ort.disable_telemetry_events()
    cv2.setNumThreads(1)
    upstream = RapidOCR(params=configuration(args.candidate, 4))
    measured = make_engine(args.candidate, 4)
    names = (ROOT / "results/rects-0-before/sample.txt").read_text().splitlines()[:args.limit]
    for name in names:
        image, _ = decode_image(ROOT / "data/rects/img" / name)
        measured.line_emissions = []
        expected = upstream(image, use_det=True, use_cls=True, use_rec=True)
        actual = measured(image, use_det=True, use_cls=True, use_rec=True)
        assert expected.txts == actual.txts, name
        np.testing.assert_array_equal(expected.boxes, actual.boxes, err_msg=name)
        np.testing.assert_allclose(expected.scores, actual.scores, rtol=0, atol=0, err_msg=name)
        for a, b in zip(expected.word_results, actual.word_results):
            assert len(a) == len(b), name
            for ca, cb in zip(a, b):
                assert ca[0] == cb[0], name
                np.testing.assert_array_equal(ca[2], cb[2], err_msg=name)
    print(json.dumps({"candidate": args.candidate, "images": len(names),
                      "checks": ["line text", "line boxes", "line scores", "character text", "character boxes"],
                      "identical": True}))


if __name__ == "__main__":
    main()
