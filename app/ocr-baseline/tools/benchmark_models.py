"""Local ONNX candidate evaluation. No application dependencies or code are changed.

Run with the isolated data/model-bench/venv Python. Model files and their pinned
source/hash records live in data/model-bench/model-manifest.json. Results use
the existing BaselineRun JSON contract so score.py/overlay.py remain unchanged.
"""
import argparse
import copy
import hashlib
import json
import platform
import time
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps
from rapidocr import OCRVersion, ModelType, RapidOCR

from score import Tally, score, fold, edit, area, poly


ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "data/model-bench"
MODELS = DATA / "models"
CLS = "ch_ppocr_mobile_v2.0_cls_mobile.onnx"
CANDIDATES = {
    "v6-tiny": ("PP-OCRv6_det_tiny.onnx", "PP-OCRv6_rec_tiny.onnx", "v6"),
    "v4-mobile": ("ch_PP-OCRv4_det_mobile.onnx", "ch_PP-OCRv4_rec_mobile.onnx", "v4"),
    "v6-small-det-tiny-rec": ("PP-OCRv6_det_small.onnx", "PP-OCRv6_rec_tiny.onnx", "v6"),
    "v6-tiny-det-v5-rec": ("PP-OCRv6_det_tiny.onnx", "ch_PP-OCRv5_rec_mobile.onnx", "v6"),
    "v5-mobile": ("ch_PP-OCRv5_det_mobile.onnx", "ch_PP-OCRv5_rec_mobile.onnx", "v5"),
    "v6-small": ("PP-OCRv6_det_small.onnx", "PP-OCRv6_rec_small.onnx", "v6"),
    "v6-small-fp16-storage": ("PP-OCRv6_det_small-fp16-storage.onnx", "PP-OCRv6_rec_small-fp16-storage.onnx", "v6"),
    "openocr-mobile": ("openocr_det_model.onnx", "openocr_rec_model.onnx", "openocr"),
    "openocr-fp16-storage": ("openocr_det_model-fp16-storage.onnx", "openocr_rec_model-fp16-storage.onnx", "openocr"),
    "v4-det-v5-fp16-rec": ("ch_PP-OCRv4_det_mobile.onnx", "ch_PP-OCRv5_rec_mobile-fp16-storage.onnx", "v4"),
    "v4-det-v6-small-fp16-rec": ("ch_PP-OCRv4_det_mobile.onnx", "PP-OCRv6_rec_small-fp16-storage.onnx", "v4"),
    "openocr-det-v6-small-fp16-rec": ("openocr_det_model-fp16-storage.onnx", "PP-OCRv6_rec_small-fp16-storage.onnx", "openocr"),
    "openocr-det-v6-small-fp16-rec-hires": ("openocr_det_model-fp16-storage.onnx", "PP-OCRv6_rec_small-fp16-storage.onnx", "openocr-hires"),
}


def ctc_emissions(probabilities, labels, topk=8):
    """Keep the upstream greedy CTC top-1 and candidates at its emission frame."""
    indices = probabilities.argmax(axis=-1)
    emissions = []
    for frame, token in enumerate(indices):
        token = int(token)
        if token == 0 or (frame and token == indices[frame - 1]):
            continue
        row = probabilities[frame]
        candidates = np.argpartition(row[1:], -min(topk, len(row) - 1))[-topk:] + 1
        candidates = sorted(candidates, key=lambda k: (-float(row[k]), k != token, int(k)))
        # Preserve argmax tie-breaking and the original greedy character exactly.
        candidates = [token] + [int(k) for k in candidates if k != token]
        emissions.append({"text": labels[token], "frame": frame,
                          "alts": [[labels[k], float(row[k])] for k in candidates[:topk]]})
    return emissions


class RecordingDecoder:
    """Attach candidates to upstream WordInfo objects without changing decoding."""
    def __init__(self, delegate):
        self.delegate = delegate

    def __call__(self, predictions, return_word_box=False, **kwargs):
        result = self.delegate(predictions, return_word_box, **kwargs)
        if return_word_box:
            for line, word_info, probs in zip(result[0], result[1], predictions):
                emissions = ctc_emissions(probs, self.delegate.character)
                assert "".join(e["text"] for e in emissions) == line[0]
                word_info.ctc_emissions = emissions
        return result


class MeasuredRapidOCR(RapidOCR):
    def calc_word_boxes(self, imgs, dt_boxes, rec_res):
        self.line_emissions = [[e for e in info.ctc_emissions if not e["text"].isspace()]
                               for info in rec_res.word_results]
        return super().calc_word_boxes(imgs, dt_boxes, rec_res)

    def filter_by_text_score(self, output):
        self.final_emissions = [self.line_emissions[i] for i, conf in enumerate(output.scores)
                                if conf >= self.text_score]
        return super().filter_by_text_score(output)


def configuration(candidate, threads):
    det, rec, generation = CANDIDATES[candidate]
    v6 = generation == "v6"
    config = {
        "Global.model_root_dir": str(MODELS),
        "Global.max_side_len": 2560,
        "Global.return_word_box": True,
        "Global.return_single_char_box": True,
        "Global.log_level": "warning",
        "Global.use_cls": True,
        "EngineConfig.onnxruntime.intra_op_num_threads": threads,
        "EngineConfig.onnxruntime.inter_op_num_threads": 1,
        "Det.model_path": str(MODELS / det),
        "Rec.model_path": str(MODELS / rec),
        "Cls.model_path": str(MODELS / CLS),
        # The published Paddle model configs use BGR with ImageNet normalization.
        "Det.mean": [.485, .456, .406],
        "Det.std": [.229, .224, .225],
        # Common published RapidOCR resize policy, fixed before inspecting labels.
        "Det.limit_side_len": 736,
        "Det.limit_type": "min",
        "Det.thresh": .2 if v6 else .3,
        "Det.box_thresh": .4 if v6 else .6,
        "Det.max_candidates": 3000 if v6 else 1000,
        "Det.unclip_ratio": 1.4 if v6 else 1.5,
        "Det.use_dilation": False,
    }
    if generation.startswith("openocr"):
        high_resolution = generation.endswith("hires")
        config.update({"Det.limit_side_len": 736 if high_resolution else 960,
                       "Det.limit_type": "min" if high_resolution else "max",
                       "Det.score_mode": "slow"})
        if rec.startswith("openocr"):
            config["Rec.rec_keys_path"] = str(DATA / "research/openocr-dict.txt")
    return config


def make_engine(candidate, threads):
    engine = MeasuredRapidOCR(params=configuration(candidate, threads))
    engine._load_det_model()
    engine._load_cls_model()
    rec = engine._load_rec_model()
    rec.postprocess_op = RecordingDecoder(rec.postprocess_op)
    return engine


def decode_image(path, max_side=2560):
    image = ImageOps.exif_transpose(Image.open(path)).convert("RGB")
    scale = min(1.0, max_side / max(image.size))
    if scale != 1:
        image = image.resize(tuple(round(s * scale) for s in image.size), Image.Resampling.BILINEAR)
    return cv2.cvtColor(np.asarray(image), cv2.COLOR_RGB2BGR), scale


def infer(engine, image):
    engine.line_emissions = []
    engine.final_emissions = []
    start = time.perf_counter()
    result = engine(image, use_det=True, use_rec=True, use_cls=True)
    lines = []
    if result.txts is not None:
        for box, text, words, emissions in zip(result.boxes, result.txts, result.word_results, engine.final_emissions):
            chars = []
            assert len(words) == len(emissions), (text, len(words), len(emissions))
            for (char, _, char_box), emission in zip(words, emissions):
                assert char == emission["text"], (char, emission)
                chars.append({"text": char, "box": np.asarray(char_box).reshape(-1).tolist(),
                              "conf": emission["alts"][0][1], "alts": emission["alts"]})
            assert fold("".join(c["text"] for c in chars)) == fold(text)
            q = np.asarray(box)
            lines.append({"text": text, "box": q.reshape(-1).tolist(), "chars": chars,
                          "vertical": bool(np.linalg.norm(q[0] - q[3]) > np.linalg.norm(q[0] - q[1]) * 1.5)})
    return {"ms": (time.perf_counter() - start) * 1000, "lines": lines}


def metrics(t):
    precision = t.hit_lines / max(1, t.det_lines)
    recall = t.hit_lines / max(1, t.gt_lines)
    return {
        "images": t.images, "line_precision": precision, "line_recall": recall,
        "line_f": 2 * precision * recall / max(1e-9, precision + recall),
        "line_text": t.text / max(1, t.gt_lines), "char_found": t.found / max(1, t.gt_chars),
        "char_top1": t.top1 / max(1, t.gt_chars), "char_top5": t.topk / max(1, t.gt_chars),
        "char_iou": t.box / max(1, t.found), "junk_chars": t.junk / max(1, t.det_chars),
        "ms_image": t.ms / max(1, t.images), "tallies": vars(t),
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--candidate", choices=CANDIDATES, required=True)
    ap.add_argument("--images", type=Path, default=ROOT / "data/rects/img")
    ap.add_argument("--sample", type=Path, default=ROOT / "results/rects-0-before/sample.txt")
    ap.add_argument("--gt", type=Path, default=ROOT / "data/rects/gt")
    ap.add_argument("--baseline", type=Path, default=ROOT / "results/rects-0-before")
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--photos", action="store_true")
    args = ap.parse_args()
    ort.disable_telemetry_events()
    cv2.setNumThreads(1)
    names = (sorted(p.name for p in args.images.iterdir() if p.suffix.lower() in (".png", ".jpg", ".jpeg"))
             if args.photos else args.sample.read_text().splitlines())
    if args.limit:
        names = names[:args.limit]
    args.out.mkdir(parents=True, exist_ok=True)
    metadata = args.out / "metadata"
    metadata.mkdir(exist_ok=True)
    config = configuration(args.candidate, args.threads)
    model_paths = [MODELS / name for name in (*CANDIDATES[args.candidate][:2], CLS)]
    manifest = {"candidate": args.candidate, "configuration": config,
                "model_bytes": sum(p.stat().st_size for p in model_paths),
                "model_hashes": {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in model_paths},
                "host": platform.platform(), "threads": args.threads,
                "sample": names, "adapter_sha256": hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
                "timing": "host CPU wall time including preprocessing, inference, boxes and alternatives; excludes image decode and model load"}
    previous_path = metadata / "run.json"
    if previous_path.exists():
        previous = json.loads(previous_path.read_text())
        for key in ("candidate", "configuration", "model_hashes", "sample", "adapter_sha256", "host", "threads"):
            if previous.get(key) != manifest[key]:
                raise ValueError(f"Refusing to mix different benchmark runs ({key}); choose a new output folder")
    elif any(args.out.glob("*.json")):
        raise ValueError("Existing results have no run metadata; choose a new output folder")
    (metadata / "run.json").write_text(json.dumps(manifest, indent=2) + "\n")
    (metadata / "benchmark_models.py").write_bytes(Path(__file__).read_bytes())
    engine = make_engine(args.candidate, args.threads)
    warm_image, _ = decode_image(args.images / names[0])
    infer(engine, warm_image)
    tally = Tally()
    started = time.perf_counter()
    with (args.out / "details.tsv").open("w") as details:
        for i, name in enumerate(names):
            path = args.out / (name + ".json")
            if path.exists():
                result = json.loads(path.read_text())
            else:
                image, scale = decode_image(args.images / name)
                result = {"file": name, "width": image.shape[1], "height": image.shape[0],
                          "scale": scale, "ours": infer(engine, image), "candidate": args.candidate}
                baseline_path = args.baseline / (name + ".json")
                if baseline_path.exists():
                    reference = json.loads(baseline_path.read_text())
                    assert (reference["width"], reference["height"]) == (result["width"], result["height"])
                    result["mlkit"] = reference["mlkit"]
                path.write_text(json.dumps(result, ensure_ascii=False) + "\n")
            gt_path = args.gt / (Path(name).stem + ".json")
            if not args.photos:
                gt = json.loads(gt_path.read_text())
                score(gt, result, "ours", tally, argparse.Namespace(iou=.5, all_chars=False, topk=5), details)
            if (i + 1) % 10 == 0 or i + 1 == len(names):
                print(f"{args.candidate} {i+1}/{len(names)} elapsed={time.perf_counter()-started:.1f}s line_F={metrics(tally)['line_f']:.4f}", flush=True)
    (metadata / "scores.json").write_text(json.dumps(metrics(tally), indent=2) + "\n")
    print(json.dumps(metrics(tally)), flush=True)


if __name__ == "__main__":
    main()
