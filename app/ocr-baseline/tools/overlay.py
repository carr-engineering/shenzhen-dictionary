"""Draws ML Kit's and the own recogniser's results side by side on each image.

  python3 overlay.py <image dir> <result dir (BaselineRun JSON)> <output dir> [panel height]

Left panel: ML Kit (blocks grey, lines blue, symbols red/green). Right panel: own recogniser
(lines blue, characters red/green). Needs Pillow.
"""
import json, sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageOps

images, results, out = map(Path, sys.argv[1:4])
panel = int(sys.argv[4]) if len(sys.argv) > 4 else 1400
out.mkdir(parents=True, exist_ok=True)


def poly(d, box, s, colour, width):
    if len(box) == 8:
        p = [(box[i] * s, box[i + 1] * s) for i in range(0, 8, 2)]
        d.line(p + [p[0]], fill=colour, width=width)


for path in sorted(results.glob("*.json")):
    r = json.loads(path.read_text())
    src = ImageOps.exif_transpose(Image.open(images / r["file"])).convert("RGB")
    s = panel / max(r["width"], r["height"])
    base = src.resize((round(r["width"] * s), round(r["height"] * s)))
    left, right = base.copy(), base.copy()
    d = ImageDraw.Draw(left)
    for block in r.get("mlkit", {}).get("blocks", []):
        poly(d, block["box"], s, (150, 150, 150), 1)
        for line in block["lines"]:
            i = 0
            for element in line["elements"]:
                for symbol in element["symbols"]:
                    poly(d, symbol["box"], s, (255, 0, 0) if i % 2 == 0 else (0, 170, 0), 1)
                    i += 1
            poly(d, line["box"], s, (0, 110, 255), 2)
    d = ImageDraw.Draw(right)
    for line in r.get("ours", {}).get("lines", []):
        for i, c in enumerate(line["chars"]):
            poly(d, c["box"], s, (255, 0, 0) if i % 2 == 0 else (0, 170, 0), 1)
        poly(d, line["box"], s, (255, 140, 0) if line["vertical"] else (0, 110, 255), 2)
    both = Image.new("RGB", (base.width * 2 + 12, base.height), "white")
    both.paste(left, (0, 0))
    both.paste(right, (base.width + 12, 0))
    both.save(out / (Path(r["file"]).stem + "-overlay.jpg"), quality=85)
    print(out / (Path(r["file"]).stem + "-overlay.jpg"))
