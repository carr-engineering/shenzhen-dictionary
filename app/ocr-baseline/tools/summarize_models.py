"""Assemble complete benchmark results into JSON, TSV and a local HTML report."""
import argparse
import csv
import html
import json
from pathlib import Path

from benchmark_models import ROOT, CANDIDATES, metrics
from score import Tally


LABELS = {
    "v6-tiny": "PP-OCRv6 Tiny",
    "v4-mobile": "PP-OCRv4 Mobile",
    "v6-small-det-tiny-rec": "v6 Small detector + Tiny recognizer",
    "v6-tiny-det-v5-rec": "v6 Tiny detector + v5 recognizer",
    "v5-mobile": "PP-OCRv5 Mobile",
    "v6-small": "PP-OCRv6 Small",
    "v6-small-fp16-storage": "PP-OCRv6 Small (FP16 weight storage)",
    "openocr-mobile": "OpenOCR Mobile",
    "openocr-fp16-storage": "OpenOCR Mobile (FP16 weight storage)",
    "v4-det-v5-fp16-rec": "v4 detector + v5 recognizer (FP16 storage)",
    "v4-det-v6-small-fp16-rec": "v4 detector + v6 Small recognizer (FP16 storage)",
    "openocr-det-v6-small-fp16-rec": "OpenOCR detector + v6 Small recognizer (FP16 storage)",
    "openocr-det-v6-small-fp16-rec-hires": "OpenOCR detector + v6 Small recognizer (FP16 storage, higher resolution)",
}
KEYS = ["line_precision", "line_recall", "line_f", "line_text", "char_found",
        "char_top1", "char_top5", "char_iou", "junk_chars", "ms_image"]
HEADINGS = ["Line P %", "Line R %", "Line F %", "Line text %", "Han found %",
            "Han top-1 %", "Han top-5 %", "Char box IoU", "Junk %", "ms/image"]


def table(headers, rows):
    return "<div class='scroll'><table><thead><tr>" + "".join(f"<th>{html.escape(h)}</th>" for h in headers) + \
        "</tr></thead><tbody>" + "".join("<tr>" + "".join(f"<td>{html.escape(str(c))}</td>" for c in row) + "</tr>" for row in rows) + "</tbody></table></div>"


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--root", type=Path, default=ROOT / "results/model-bench")
    ap.add_argument("--selected", choices=CANDIDATES, required=True)
    args = ap.parse_args()
    root = args.root
    sample = (ROOT / "results/rects-0-before/sample.txt").read_text().splitlines()
    rows = []
    baseline = json.loads((ROOT / "results/rects-0-before/metadata/tallies.json").read_text())
    for engine, label in [("ours", "Current shared pipeline"), ("mlkit", "ML Kit reference")]:
        tally = Tally(); tally.__dict__.update(baseline[engine])
        weights = (sum(p.stat().st_size for p in (ROOT.parent / "recognition/src/androidMain/assets/models/ocr").glob("*.tflite"))
                   if engine == "ours" else json.loads((root / "mlkit-size.json").read_text())["network_bytes"])
        rows.append({"candidate": engine, "name": label, "model_bytes": weights,
                     "timing_host": "Android emulator", **metrics(tally)})
    for candidate in CANDIDATES:
        directory = root / candidate / "rects"
        score = json.loads((directory / "metadata/scores.json").read_text())
        run = json.loads((directory / "metadata/run.json").read_text())
        assert score["images"] == 500 and run["sample"] == sample, candidate
        assert len(list(directory.glob("*.json"))) == 500, candidate
        assert len(list((root / candidate / "photos").glob("*.json"))) == 6, candidate
        rows.append({"candidate": candidate, "name": LABELS[candidate], "model_bytes": run["model_bytes"],
                     "timing_host": run["host"], **score})
    (root / "summary.json").write_text(json.dumps(rows, ensure_ascii=False, indent=2) + "\n")
    with (root / "summary.tsv").open("w") as f:
        writer = csv.writer(f, delimiter="\t")
        writer.writerow(["candidate", "name", "weight_MB_decimal", "images", *KEYS, "timing_host"])
        for row in rows:
            writer.writerow([row["candidate"], row["name"], row["model_bytes"] / 1e6 if row["model_bytes"] else "unknown", row["images"], *[row[k] for k in KEYS], row["timing_host"]])
    display = []
    for row in rows:
        values = [f"{row[k]:.2f}" if k == "char_iou" else f"{row[k]:.0f}" if k == "ms_image" else f"{row[k]*100:.1f}" for k in KEYS]
        size = f"{row['model_bytes']/1e6:.3f}" if row["model_bytes"] else "not measured"
        display.append([row["name"], size, *values, "Emulator" if row["candidate"] in ("ours", "mlkit") else "Mac CPU"])
    parts = ["""<!doctype html><html lang='en'><meta charset='utf-8'><meta name='viewport' content='width=device-width, initial-scale=1'>
<title>Chinese scene OCR: local model benchmark</title><style>
body{font:16px/1.6 system-ui,sans-serif;max-width:1600px;margin:40px auto;padding:0 24px;color:#17202a;background:#fafafa}
h1{font-size:32px}h2{margin-top:36px}p{max-width:1100px}.scroll{overflow:auto}table{border-collapse:collapse;background:white;font-size:14px}th,td{padding:9px 12px;border-bottom:1px solid #ddd;text-align:right;white-space:nowrap}th:first-child,td:first-child{text-align:left}th{background:#e8eef4}img{max-width:100%;height:auto}figure{margin:28px 0}figcaption{font-size:14px;color:#46515c}pre{white-space:pre-wrap;background:#edf0f3;padding:16px}a{color:#085ca6}details{margin:10px 0}summary{cursor:pointer}code{background:#edf0f3;padding:2px 5px}</style>
<h1>Chinese scene OCR: local model benchmark</h1>
<p>500 fixed ReCTS images, plus six personal photos. Model weights were downloaded from Chinese OCR projects and evaluated locally using ONNX Runtime CPU and RapidOCR 3.10.0. No application OCR code or weights were replaced. All sizes below are decimal MB (1,000,000 bytes), and include detector, recognizer and the shared 0/180-degree orientation model. Runtime libraries and working memory are additional.</p>
<h2>End-to-end results</h2><p>Higher is better except junk and time. The baseline timings are from the Android emulator; the new timings are from this Mac, with four ONNX CPU threads. They cannot establish relative speed against the existing app. The model runs used one warmup image and ran sequentially. Timing includes preprocessing, inference, CTC alternatives and character boxes; excludes file decode and model loading.</p>"""]
    parts.append(table(["Configuration", "Weights MB", *HEADINGS, "Timing host"], display))
    selected_row = next(row for row in rows if row["candidate"] == args.selected)
    selection = (f"Selected for the next prototype: {selected_row['name']}, "
                 f"{selected_row['model_bytes']/1e6:.3f} MB of weights; "
                 f"line F {selected_row['line_f']*100:.2f}%, "
                 f"Han top-1 {selected_row['char_top1']*100:.2f}%, "
                 f"Han top-5 {selected_row['char_top5']*100:.2f}%. "
                 "This is an evaluation recommendation; the application remains unchanged.")
    parts.append(f"<p><strong>{html.escape(selection)}</strong></p>")
    if (root / "selection.json").exists():
        note = json.loads((root / "selection.json").read_text())
        for text in note.get("notes", []):
            parts.append(f"<p>{html.escape(text)}</p>")
    parts.append("""<p>Line P/R/F matches polygons one-to-one at IoU ≥ 0.5. “Line text” is the normalized edit similarity on matched lines, divided by all GT lines; missed lines score zero. Character columns score 7,303 labelled Han characters: top-1 and top-5 include detection misses. “Found” requires a predicted character centre inside a GT character. Char box IoU is averaged over found characters. Junk means a character centre outside every labelled or ignored text region. ML Kit exposes only top-1, so its top-5 equals top-1.</p>
<p>The sample contains 2,857 valid, non-ignored GT lines. Two missing-box sentinel lines are excluded. ReCTS is the public training split, and overlap with pretrained model training data is unknown. This is a useful local comparison, not a claim of held-out benchmark performance. Strict line scoring penalizes merging or splitting labels even when the text remains readable.</p>
<h2>Recognition with detection removed</h2><p>The same labelled quadrilaterals were perspective-cropped for each recognizer. This separates reading quality from detection quality. Exact line accuracy and edit distance use NFKC folding with spaces removed; CER counts insertions, substitutions and deletions. Aligned Han top-5 uses the original top-1 edit alignment and frame alternatives, not a beam search. These numbers have a different denominator and method from spatial end-to-end scoring: GT line strings contain 7,304 Han characters, while the valid character-box labels contain 7,303.</p>""")
    oracle_rows = []
    for path in sorted(root.glob("*/oracle/scores.json")):
        s = json.loads(path.read_text())
        if s["counts"]["images"] != 500:
            continue
        oracle_rows.append([LABELS[s["candidate"]], s["counts"]["lines"], *[f"{s[k]*100:.2f}" for k in ["exact_line_accuracy", "cer", "han_cer", "han_top1_aligned", "han_top5_aligned"]]])
    assert len(oracle_rows) == 7, "Recognition-only comparisons are incomplete"
    parts.append(table(["Configuration", "GT crops", "Exact line %", "CER % ↓", "Han CER % ↓", "Aligned Han top-1 %", "Aligned Han top-5 %"], oracle_rows))
    parts.append("""<h2>Preprocessing, decoding and size reduction</h2>
<p>Source images are EXIF-oriented, converted to BGR and capped at 2,560 pixels on the longest side, matching the baseline coordinate frame. Paddle detectors use a 736-pixel minimum-side resize policy with dimensions rounded to multiples of 32; OpenOCR uses its published 960-pixel maximum-side policy. The final higher-resolution OpenOCR/v6 pair changes only this detector resize policy to the same 736-pixel minimum-side policy, retaining larger source images. This variant was added after the six photos showed missed distant text at 960 pixels. Detector inputs use (pixel/255 − mean)/std with mean [0.485,0.456,0.406] and std [0.229,0.224,0.225]. This deliberately overrides RapidOCR’s different default normalization.</p>
<p>DB postprocessing: v4/v5 use pixel threshold 0.3, box threshold 0.6, unclip 1.5 and at most 1,000 candidates. v6 uses 0.2 / 0.4 / 1.4 / 3,000. OpenOCR uses 0.3 / 0.6 / 1.5 / 1,000, with slow contour scoring from its config; Paddle variants use fast box scoring. No dilation. Perspective line crops use the shared orientation model, then 48-pixel-high BGR recognition tensors normalized to [−1,1] and padded by batch width. Lines below mean recognition confidence 0.5 are removed. These are explicitly configured model evaluations through a common wrapper, not the projects’ complete native application benchmarks.</p>
<p>The decoder keeps upstream greedy CTC top-1 unchanged and records the top eight non-blank candidates at each emitted frame. The scored top-5 is therefore available for a future OcrChar.alternatives adapter. These are per-frame alternatives, not calibrated character confidence or beam-ranked sequences. Character boxes come from upstream CTC alignment heuristics; they are not a separate learned character detector.</p>
<p>“FP16 weight storage” rounds finite float32 initializers to float16 and inserts standard ONNX Cast operations back to float32. Model inputs, outputs and computation remain float32. This cuts stored/downloaded weights, not runtime RAM. Every packed configuration was evaluated separately; no assumption of unchanged accuracy is made. Original files, modified files and SHA-256 provenance are retained locally.</p>
<h2>Vocabulary coverage</h2><p>Character set coverage is a hard limit even when image recognition is strong. The following counts check the unique Han characters present in this 500-image sample, not all Chinese characters.</p>""")
    coverage = json.loads((root / "charset-coverage.json").read_text())
    parts.append(table(["Recognizer", "Output classes", "Unique GT Han", "Missing GT Han"], [[s["model"], s["classes"], s["gt_unique_han"], "".join(s["missing_gt_han"]) or "None"] for s in coverage]))
    parts.append("""<h2>Android, iOS and web</h2><p>All evaluated artifacts use standard ONNX operators; no custom operator domain was found. ONNX Runtime has native Android/iOS and browser WASM runtimes, providing a plausible shared-weight deployment path. These graphs were tested here on Mac CPU only. Mobile/browser execution, peak RAM, startup cost and added runtime bundle size still require verification. They are not drop-in replacements for the current TFLite models; Kotlin preprocessing/postprocessing and platform inference adapters would be needed. Browser WASM is the broad compatibility target; GPU coverage varies by browser and operator.</p>
<h2>Visual inspection</h2><p>The first ten fixed-sample images were inspected against GT, ML Kit and the existing pipeline. Large signs are recovered, but some adjacent labels still merge, some lettering is missed, and character geometry remains approximate. Blue marks line polygons, thin red marks character polygons. Personal photos have no complete ground truth: the pictures and transcriptions below are qualitative checks, not accuracy percentages.</p>""")
    selected = args.selected
    for group in ["rects", "photos"]:
        for path in sorted((root / selected / "overlays" / group).glob("*.jpg")):
            href = path.relative_to(root).as_posix()
            parts.append(f"<figure><a href='{html.escape(href)}'><img loading='lazy' src='{html.escape(href)}'></a><figcaption>{html.escape(path.name)} — {html.escape(LABELS[selected])}</figcaption></figure>")
    parts.append("<h2>Six photo transcriptions</h2>")
    photos = sorted((root / selected / "photos").glob("*.json"))
    for photo in photos:
        name = photo.name
        parts.append(f"<h3>{html.escape(name.removesuffix('.json'))}</h3>")
        sources = [("ML Kit", ROOT / "results/photos-0-before" / name, "mlkit"),
                   ("Current shared pipeline", ROOT / "results/photos-0-before" / name, "ours")] + [(LABELS[c], root / c / "photos" / name, "ours") for c in CANDIDATES]
        for label, path, engine in sources:
            result = json.loads(path.read_text())
            lines = ([line for block in result["mlkit"]["blocks"] for line in block["lines"]]
                     if engine == "mlkit" else result["ours"]["lines"])
            text = "\n".join(line["text"] for line in lines)
            host = "Android emulator" if path.parent == ROOT / "results/photos-0-before" else "Mac CPU"
            caption = f"{label} — {len(lines)} lines, {result[engine]['ms']:.0f} ms ({host})"
            parts.append(f"<details><summary>{html.escape(caption)}</summary><pre>{html.escape(text)}</pre></details>")
    parts.append("""<h2>Sources and reproduction</h2>
<p>Primary sources: <a href='https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/model_list.md'>PaddleOCR model catalog (Chinese)</a>, <a href='https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/algorithm/PP-OCRv6/PP-OCRv6.md'>PP-OCRv6 design</a>, <a href='https://github.com/RapidAI/RapidOCR/blob/main/python/rapidocr/default_models.yaml'>RapidOCR weight registry</a>, <a href='https://rapidai.github.io/RapidOCRDocs/main/en/model_licenses/'>RapidOCR model license declarations</a>, <a href='https://github.com/Topdu/OpenOCR'>OpenOCR project and Apache-2.0 license</a>, <a href='https://github.com/Topdu/OpenOCR/releases/tag/develop0.0.1'>OpenOCR model release</a>, <a href='https://onnxruntime.ai/docs/tutorials/mobile/'>ONNX Runtime mobile</a>, <a href='https://onnxruntime.ai/docs/get-started/with-javascript/web.html'>ONNX Runtime web</a>.</p>
<p>Paddle/RapidOCR and OpenOCR sources declare Apache-2.0. Shipping derived weights requires retaining applicable license and attribution notices. ChineseOCR Lite was also researched, but its GPL-2.0 LICENSE conflicts with the Apache-2.0 packaging declaration; it was not included in the benchmark recommendation. Larger ModelScope/document VLM families were investigated but not downloaded or benchmarked.</p>
<p>Reproduction tools are in <code>app/ocr-baseline/tools</code>: <code>fetch_benchmark_models.py</code> and <code>candidate_weights.json</code> pin downloads, <code>pack_onnx_fp16_weights.py</code> creates smaller storage artifacts, <code>benchmark_models.py</code> runs complete images, <code>benchmark_oracle.py</code> runs GT crops, and <code>check_benchmark_adapter.py</code> verifies unchanged upstream predictions. The isolated environment is pinned in <code>requirements-model-bench.txt</code>. OpenOCR’s dictionary is <code>tools/utils/ppocr_keys_v1.txt</code> from its repository. Exact inference configurations, model hashes, host details, sample filenames and adapter source snapshots are in each run’s <code>metadata</code> folder. Raw per-image JSON, details TSV and all original weights remain in git-ignored results/data folders. <a href='summary.tsv'>Download metrics TSV</a> · <a href='summary.json'>Full metrics and tallies JSON</a>.</p>
</html>""")
    (root / "report.html").write_text("\n".join(parts))
    print(root / "report.html")


if __name__ == "__main__":
    main()
