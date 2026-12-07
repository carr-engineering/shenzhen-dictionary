"""Draw labelled ground truth / current pipeline / candidate comparison panels."""
import argparse
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont, ImageOps

from score import engine_output, poly, area


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--images", type=Path, required=True)
    ap.add_argument("--baseline", type=Path, required=True)
    ap.add_argument("--candidate", type=Path, required=True)
    ap.add_argument("--label", required=True)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--gt", type=Path)
    ap.add_argument("--limit", type=int, default=10)
    ap.add_argument("--panel", type=int, default=800)
    args = ap.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    font = ImageFont.truetype("/System/Library/Fonts/Supplemental/Arial.ttf", 20)
    names = sorted(args.candidate.glob("*.json"))[:args.limit]
    for path in names:
        candidate = json.loads(path.read_text())
        baseline = json.loads((args.baseline / path.name).read_text())
        w, h = candidate["width"], candidate["height"]
        assert (w, h) == (baseline["width"], baseline["height"])
        scale = args.panel / max(w, h)
        src = ImageOps.exif_transpose(Image.open(args.images / candidate["file"])).convert("RGB")
        src = src.resize((round(w * scale), round(h * scale)))
        panels = [("ML Kit", *engine_output(baseline, "mlkit")),
                  ("Previous web pipeline", *engine_output(baseline, "ours")),
                  (args.label, *engine_output(candidate, "ours"))]
        if args.gt:
            gt = json.loads((args.gt / (Path(candidate["file"]).stem + ".json")).read_text())
            lines = [(poly(g["points"], candidate["scale"]), g["transcription"]) for g in gt["lines"]
                     if not g.get("ignore", 0) and area(poly(g["points"])) > 0]
            panels.insert(0, ("Ground truth", lines, []))
        canvas = Image.new("RGB", ((src.width + 8) * len(panels) - 8, src.height + 44), "white")
        for i, (label, lines, chars) in enumerate(panels):
            panel = src.copy()
            draw = ImageDraw.Draw(panel)
            for box, _, _ in chars:
                points = [(x * scale, y * scale) for x, y in box]
                draw.line(points + points[:1], fill=(215, 60, 40), width=1)
            for box, _ in lines:
                points = [(x * scale, y * scale) for x, y in box]
                draw.line(points + points[:1], fill=(0, 105, 245), width=2)
            x = i * (src.width + 8)
            canvas.paste(panel, (x, 44))
            ImageDraw.Draw(canvas).text((x + 8, 11), label, fill=(20, 20, 20), font=font)
        target = args.out / (Path(candidate["file"]).stem + ".jpg")
        canvas.save(target, quality=88)
        print(target)


if __name__ == "__main__":
    main()
