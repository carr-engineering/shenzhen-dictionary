#!/usr/bin/env python3
"""Draws the Google Play device frames from the Android SDK's own emulator skins (Pixel 9, Pixel Fold, Pixel Tablet).

  python3 tools/android_frames.py frames

Writes <kind>.png per device and frames-android.js, which tells template.html where the screen sits. Each skin
is the device's picture with the screen cut out; the capture is placed under it. The artwork is Google's and
comes from the local Android SDK, so the output is not kept in the repository.
"""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

SKINS = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk")) / "skins"
# Skin, and the corner of the capture under it: small enough to reach under the bezel, and never past the body.
KINDS = {"phone": ("pixel_9", 80), "foldopen": ("pixel_fold/default", 30), "foldclosed": ("pixel_fold/closed", 50),
         "tablet10": ("pixel_tablet", 20), "tablet7": ("pixel_tablet", 20)}
# The small tablet is the same one held upright: its picture turned a quarter clockwise.
UPRIGHT = {"tablet7"}
# The SDK has the tablet in white only, which is lost on the light slides and beside the black phones. This table
# (new grey per old grey, 0 to 255) gives it a dark finish: black bezel, lighter rim, the camera darker still.
DARK = {"tablet7", "tablet10"}
DARK_GREYS = [round(v * .15) if v < 150 else min(92, round(20 + (250 - min(v, 250)) * 3.2)) for v in range(256)]

out = Path(sys.argv[1] if len(sys.argv) > 1 else "frames")
out.mkdir(parents=True, exist_ok=True)
frames = {}
for kind, (skin, corner) in KINDS.items():
    layout = (SKINS / skin / "layout").read_text()
    numbers = lambda pattern: tuple(map(int, re.search(pattern, layout).groups()))
    width, height = numbers(r"display\s*{\s*width\s+(\d+)\s+height\s+(\d+)")
    x, y = numbers(r"name\s+device\s+x\s+(\d+)\s+y\s+(\d+)")
    turn = ["-rotate", "90", "+repage"] if kind in UPRIGHT else []
    tint = []
    if kind in DARK:
        table = out / "dark.pgm"
        table.write_text(f"P2 256 1 255 {' '.join(map(str, DARK_GREYS))}\n")
        tint = ["-colorspace", "Gray", "-channel", "RGB", str(table), "-clut", "+channel"]
    canvas = subprocess.run(["magick", str(SKINS / skin / "back.webp"), *turn, *tint, "-format", "%w %h", "-write", str(out / f"{kind}.png"), "info:"],
                            check=True, capture_output=True, text=True).stdout.split()
    w, h = map(int, canvas)
    if kind in UPRIGHT:
        x, y, width, height = w - y - height, x, height, width
    frames[kind] = {"canvas": {"w": w, "h": h}, "body": {"x": 0, "y": 0, "w": w, "h": h},
                    "screen": {"x": x, "y": y, "w": width, "h": height}, "corners": [corner] * 4}
(out / "dark.pgm").unlink(missing_ok=True)
(out / "frames-android.js").write_text(
    "// Written by tools/android_frames.py: where the screen sits in each frame image, in its pixels.\n"
    f"window.FRAMES = Object.assign(window.FRAMES || {{}}, {json.dumps(frames, indent=2)});\n")
