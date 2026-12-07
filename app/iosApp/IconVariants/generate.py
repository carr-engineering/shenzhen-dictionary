#!/usr/bin/env python3
"""Icon Composer (.icon) variants of the app icon, for choosing glass settings.

Draws each card's parts as full-canvas SVG layers from the Android launcher vectors (same placement
as the shipped icon), writes one .icon per variant, renders every appearance with Icon Composer's
ictool and assembles a comparison sheet. Run from anywhere: python3 generate.py
"""
import json
import math
import shutil
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
DRAWABLES = HERE.parent.parent / "composeApp/src/androidMain/res/drawable"
OUT = HERE / "out"
ICTOOL = "/Applications/Xcode.app/Contents/Applications/Icon Composer.app/Contents/Executables/ictool"
A = "{http://schemas.android.com/apk/res/android}"
CANVAS = 1024
MARK_SIZE = 0.80  # same as generateIosAppIcon

RENDITIONS = [
    ("Default", "Light"),
    ("Dark", "Dark"),
    ("ClearLight", "Clear light"),
    ("ClearDark", "Clear dark"),
    ("TintedLight", "Tinted light"),
    ("TintedDark", "Tinted dark"),
]


def srgb(hex_color, alpha=1.0):
    h = hex_color.lstrip("#")
    r, g, b = (int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))
    return f"srgb:{r:.5f},{g:.5f},{b:.5f},{alpha:.5f}"


# ---- Android vectors -> SVG layers -------------------------------------------------------------

def group_transform(g):
    tx, ty = float(g.get(A + "translateX", 0)), float(g.get(A + "translateY", 0))
    rot = float(g.get(A + "rotation", 0))
    sx, sy = float(g.get(A + "scaleX", 1)), float(g.get(A + "scaleY", 1))
    return tx, ty, rot, sx, sy


def apply(t, x, y):
    tx, ty, rot, sx, sy = t
    x, y = x * sx, y * sy
    c, s = math.cos(math.radians(rot)), math.sin(math.radians(rot))
    return tx + x * c - y * s, ty + x * s + y * c


def paint(path, gid):
    """Returns (fill attribute, <defs> markup)."""
    color = path.get(A + "fillColor")
    if color:
        return f'fill="{color}"', ""
    grad = path.find("{http://schemas.android.com/aapt}attr/gradient")
    stops = "".join(f'<stop offset="{i.get(A + "offset")}" stop-color="{i.get(A + "color")}"/>' for i in grad)
    n = lambda k: grad.get(A + k)
    if grad.get(A + "type") == "radial":
        d = f'<radialGradient id="{gid}" gradientUnits="userSpaceOnUse" cx="{n("centerX")}" cy="{n("centerY")}" r="{n("gradientRadius")}">{stops}</radialGradient>'
    else:
        d = f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{n("startX")}" y1="{n("startY")}" x2="{n("endX")}" y2="{n("endY")}">{stops}</linearGradient>'
    return f'fill="url(#{gid})"', d


def build_layers(assets):
    root = ET.parse(DRAWABLES / "ic_launcher_foreground.xml").getroot()
    groups = root.findall("group")
    # Fit the two cards to MARK_SIZE of the canvas, centred, like the PNG generator.
    pts = [apply(group_transform(g), x, y) for g in groups for x in (-245, 245) for y in (-296.5, 296.5)]
    xs, ys = [p[0] for p in pts], [p[1] for p in pts]
    k = MARK_SIZE * CANVAS / max(max(xs) - min(xs), max(ys) - min(ys))
    cx, cy = (max(xs) + min(xs)) / 2, (max(ys) + min(ys)) / 2
    outer = f"translate({CANVAS / 2} {CANVAS / 2}) scale({k:.6f}) translate({-cx:.3f} {-cy:.3f})"
    names = []
    for g in groups:
        tx, ty, rot, sx, sy = group_transform(g)
        inner = f"translate({tx} {ty}) rotate({rot}) scale({sx} {sy})"
        for p in g.findall("path"):
            name = p.get(A + "name")
            fill, defs = paint(p, name + "_g")
            rule = ' fill-rule="evenodd"' if p.get(A + "fillType") == "evenOdd" else ""
            svg = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{CANVAS}" height="{CANVAS}" viewBox="0 0 {CANVAS} {CANVAS}">'
                   f'<defs>{defs}</defs><g transform="{outer}"><g transform="{inner}">'
                   f'<path d="{p.get(A + "pathData")}" {fill}{rule}/></g></g></svg>\n')
            (assets / f"{name}.svg").write_text(svg)
            names.append(name)
    return names


# ---- Variants -----------------------------------------------------------------------------------

# Dark appearance palette, shared by every variant so only the glass settings differ.
DARK = {
    "face": "#3B352E", "edge": "#6B5F52",
    "card_front_glyph": "#F07A6B", "card_front_rule": "#8E4A42",
    "card_back_glyph": "#6FA8E4", "card_back_rule": "#3D5A7A",
}
BG_LIGHT, BG_DARK = "#FAF6EC", "#26221D"

# Each variant: glass on the cards, front/back group settings. translucency and blur 0..1;
# shadow kind neutral|layer-color (chromatic) with opacity 0..1.
VARIANTS = [
    dict(key="A", title="A  Flat (today's look)", glass=False, specular=False,
         front=dict(translucency=0, blur=0, shadow=("neutral", 0)),
         back=dict(translucency=0, blur=0, shadow=("neutral", 0))),
    dict(key="B", title="B  Solid glass, soft shadow", glass=True, specular=True,
         front=dict(translucency=0, blur=0, shadow=("neutral", 0.35)),
         back=dict(translucency=0, blur=0, shadow=("neutral", 0.35))),
    dict(key="C", title="C  Light translucency", glass=True, specular=True,
         front=dict(translucency=0.25, blur=0.3, shadow=("neutral", 0.5)),
         back=dict(translucency=0.15, blur=0.3, shadow=("neutral", 0.4))),
    dict(key="D", title="D  Frosted", glass=True, specular=True,
         front=dict(translucency=0.5, blur=0.7, shadow=("layer-color", 0.5)),
         back=dict(translucency=0.3, blur=0.6, shadow=("layer-color", 0.4))),
    dict(key="E", title="E  See-through", glass=True, specular=True,
         front=dict(translucency=0.75, blur=0.2, shadow=("layer-color", 0.6)),
         back=dict(translucency=0.5, blur=0.2, shadow=("layer-color", 0.5))),
    dict(key="F", title="F  Flat edges, frosted", glass=True, specular=True, flat_edges=True,
         front=dict(translucency=0.4, blur=0.5, shadow=("neutral", 0.6)),
         back=dict(translucency=0.25, blur=0.5, shadow=("neutral", 0.5))),
    dict(key="G", title="G  Frosted, crisp glyphs", glass=True, specular=True, crisp_glyphs=True,
         front=dict(translucency=0.5, blur=0.7, shadow=("layer-color", 0.5)),
         back=dict(translucency=0.3, blur=0.6, shadow=("layer-color", 0.4))),
]


def layer(name, glass, v):
    part = name.split("_")[-1]
    if v.get("crisp_glyphs") and part in ("glyph", "rule"):
        glass = False
    entry = {"image-name": f"{name}.svg", "name": name, "glass": glass}
    specs = []
    if v.get("flat_edges") and part == "edge":
        specs.append({"value": {"solid": srgb("#CDBFAC")}})  # a plain fill would also win in Dark
    dark = DARK.get(name) or DARK.get(part)
    if dark:
        specs.append({"appearance": "dark", "value": {"solid": srgb(dark)}})
    if specs:
        entry["fill-specializations"] = specs
    return entry


def group(card, settings, v):
    parts = ["glyph", "rule", "edge", "face"]  # first is frontmost
    kind, opacity = settings["shadow"]
    return {
        "name": card,
        "layers": [layer(f"{card}_{p}", v["glass"], v) for p in parts],
        "shadow": {"kind": kind, "opacity": opacity},
        "specular": v["specular"],
        "translucency": {"enabled": settings["translucency"] > 0, "value": settings["translucency"]},
        "blur-material": settings["blur"],
        "lighting": "individual",
    }


def write_icon(v, assets):
    doc = OUT / f"AppIcon-{v['key']}.icon"
    shutil.rmtree(doc, ignore_errors=True)
    shutil.copytree(assets, doc / "Assets")
    icon = {
        "fill": {"automatic-gradient": srgb(BG_LIGHT)},
        "fill-specializations": [{"appearance": "dark", "value": {"automatic-gradient": srgb(BG_DARK)}}],
        "groups": [group("card_front", v["front"], v), group("card_back", v["back"], v)],
        "supported-platforms": {"squares": "shared"},
    }
    (doc / "icon.json").write_text(json.dumps(icon, indent=2) + "\n")
    return doc


# ---- Rendering ----------------------------------------------------------------------------------

def render(doc, rendition, size, dest):
    cmd = [ICTOOL, str(doc), "--export-image", "--output-file", str(dest), "--platform", "iOS",
           "--rendition", rendition, "--width", str(size), "--height", str(size), "--scale", "1"]
    if rendition.startswith("Tinted"):
        cmd += ["--tint-color", "0.58", "--tint-strength", "0.8"]  # a blue-teal tint
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode or not dest.exists():
        raise SystemExit(f"ictool failed for {doc.name} {rendition}:\n{r.stdout}{r.stderr}")


def wallpaper(kind, w, h):
    """Home-screen-like backdrop: light, dark, or a colourful one for Clear."""
    img = Image.new("RGB", (w, h))
    px = img.load()
    for y in range(h):
        for x in range(w):
            t, u = x / w, y / h
            if kind == "light":
                c = (int(232 - 20 * u), int(228 - 14 * u), int(240 - 6 * t))
            elif kind == "dark":
                c = (int(28 + 14 * t), int(30 + 8 * u), int(44 + 20 * u))
            else:  # clear: saturated photo-like gradient
                c = (int(60 + 170 * t), int(90 + 80 * (1 - u)), int(200 - 120 * t * u))
            px[x, y] = c
    return img


def font(size):
    for f in ("/System/Library/Fonts/SFNS.ttf", "/System/Library/Fonts/Helvetica.ttc"):
        try:
            return ImageFont.truetype(f, size)
        except OSError:
            pass
    return ImageFont.load_default()


def sheet(rows, path, icon=220, small=60):
    pad, label_w, head_h = 28, 300, 60
    cell = icon + 2 * pad
    w = label_w + cell * len(RENDITIONS)
    h = head_h + len(rows) * cell
    img = Image.new("RGB", (w, h), (250, 250, 250))
    d = ImageDraw.Draw(img)
    f_head, f_label = font(22), font(24)
    for i, (_, label) in enumerate(RENDITIONS):
        d.text((label_w + i * cell + cell / 2, head_h / 2), label, fill=(40, 40, 40), font=f_head, anchor="mm")
    for r, (v, files) in enumerate(rows):
        y0 = head_h + r * cell
        d.text((pad, y0 + cell / 2), v["title"].replace("  ", "\n"), fill=(20, 20, 20), font=f_label, anchor="lm")
        for i, (rend, _) in enumerate(RENDITIONS):
            kind = "light" if rend in ("Default", "TintedLight") else "dark" if rend in ("Dark", "TintedDark") else "clear"
            x0 = label_w + i * cell
            img.paste(wallpaper(kind, cell, cell), (x0, y0))
            big = Image.open(files[rend]).convert("RGBA").resize((icon, icon), Image.LANCZOS)
            img.paste(big, (x0 + pad, y0 + pad - 12), big)
            tiny = Image.open(files[rend]).convert("RGBA").resize((small, small), Image.LANCZOS)
            img.paste(tiny, (x0 + cell - small - 6, y0 + cell - small - 6), tiny)
    img.save(path)


def detail(rows, path, icon=360):
    """Light and Dark at a larger size, where blur, shadow and edge highlights are visible."""
    pad, head_h = 24, 56
    cell = icon + 2 * pad
    img = Image.new("RGB", (cell * len(rows), head_h + 2 * cell), (250, 250, 250))
    d = ImageDraw.Draw(img)
    for c, (v, files) in enumerate(rows):
        d.text((c * cell + cell / 2, head_h / 2), v["title"].replace("  ", " · "), fill=(20, 20, 20), font=font(22), anchor="mm")
        for r, (rend, kind) in enumerate((("Default", "light"), ("Dark", "dark"))):
            x0, y0 = c * cell, head_h + r * cell
            img.paste(wallpaper(kind, cell, cell), (x0, y0))
            im = Image.open(files[rend]).convert("RGBA").resize((icon, icon), Image.LANCZOS)
            img.paste(im, (x0 + pad, y0 + pad), im)
    img.save(path)


def main():
    OUT.mkdir(exist_ok=True)
    assets = OUT / "layers"
    shutil.rmtree(assets, ignore_errors=True)
    assets.mkdir()
    build_layers(assets)
    renders = OUT / "renders"
    renders.mkdir(exist_ok=True)
    rows = []
    for v in VARIANTS:
        doc = write_icon(v, assets)
        files = {}
        for rend, _ in RENDITIONS:
            dest = renders / f"{v['key']}-{rend}.png"
            render(doc, rend, 512, dest)
            files[rend] = dest
        rows.append((v, files))
        print("rendered", doc.name)
    sheet(rows, HERE / "comparison.png")
    detail(rows, HERE / "detail.png")
    print("wrote", HERE / "comparison.png")


if __name__ == "__main__":
    main()
