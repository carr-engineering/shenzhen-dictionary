"""SZ Dict practice sheet, prototype v2: HTML + inline SVG, printed to PDF by headless Chrome.

    python3 -I make_sheet.py <simplified> <traditional> <hans|hant> <A4|Letter> <out.html>

Reads stroke outlines from the animator's source fixture, glosses from CC-CEDICT (refs/), HSK
level and part of speech from the pipeline's mandarin.db, and a QR code from ./qr (CoreImage).
"""
import gzip
import json
import math
import re
import sqlite3
import subprocess
import sys
import urllib.parse
from pathlib import Path

ROOT = Path("/Users/marc/Documents/code/shenzhen-dictionary")
HERE = Path(__file__).resolve().parent
DATA = json.load(gzip.open("/Users/marc/Documents/code/shenzhen_hanzi_animator_kmp/tools/fixtures/source-data.json.gz"))
FONT = ROOT / "app/composeApp/src/commonMain/composeResources/font"
QR_BIN = Path("/private/tmp/claude-501/s/607592439677/scratchpad/sheet/qr")

# ---------------------------------------------------------------- dictionary data

CEDICT = {}
for line in open(ROOT / "refs/cedict_ts.u8", encoding="utf-8"):
    if line.startswith("#"):
        continue
    m = re.match(r"(\S+) (\S+) \[([^\]]+)\] /(.*)/", line)
    if m:
        trad, simp, py, senses = m.groups()
        CEDICT.setdefault(simp, []).append((trad, py, senses.split("/")))
        if trad != simp:
            CEDICT.setdefault(trad, []).append((trad, py, senses.split("/")))

SKIP = re.compile(r"^(CL:|surname |variant of|old variant|see |used in |abbr\. for|\(bound form\) *$)")


def clean(senses):
    out = []
    for s in senses:
        s = re.sub(r"\[[^\]]*\]", "", s).replace("|", "/").strip()
        s = re.sub(r"^\(bound form\) *", "", s)
        if s and not SKIP.match(s) and s not in out:
            out.append(s)
    return out


def lookup(form, reading=None):
    """Readings and cleaned senses of a word or character; with [reading], only matching entries."""
    rows = CEDICT.get(form, [])
    if reading:
        rows = [r for r in rows if r[1].lower() == reading.lower()] or rows
    py = next((r[1] for r in rows if r[1].islower()), rows[0][1] if rows else "")
    senses = []
    for r in rows:
        senses += [s for s in clean(r[2]) if s not in senses]
    return py, senses


DB = sqlite3.connect(ROOT / "pipeline/out/mandarin.db")
POS = {"名": "noun", "动": "verb", "形": "adjective", "副": "adverb", "代": "pronoun", "量": "measure word",
       "数": "number", "介": "preposition", "连": "conjunction", "助": "particle", "叹": "interjection"}


def hsk(simp):
    row = DB.execute("SELECT hsk FROM entry WHERE simp = ? AND hsk IS NOT NULL AND hsk != ''", (simp,)).fetchone()
    if not row:
        return None, []
    info = json.loads(row[0])[0]
    return info["l"], [POS.get(p, p) for p in info.get("pos", [])]


MARKS = {"a": "āáǎà", "e": "ēéěè", "i": "īíǐì", "o": "ōóǒò", "u": "ūúǔù", "ü": "ǖǘǚǜ"}


def tone_of(syl):
    return int(syl[-1]) if syl[-1].isdigit() else 5


def marked(syl):
    syl = syl.replace("u:", "ü").replace("v", "ü")
    tone, body = tone_of(syl), syl.rstrip("012345")
    if tone == 5:
        return body
    low = body.lower()
    i = low.index("a") if "a" in low else low.index("e") if "e" in low else low.index("o") if "ou" in low else \
        max(j for j, ch in enumerate(low) if ch in "aeiouü")
    return body[:i] + MARKS[low[i]][tone - 1] + body[i + 1:]


# ---------------------------------------------------------------- look (the app's Ink & brick palette)

INK = "#221F1A"
MUTED = "#6F695E"
LINE = "#D3CBBC"        # box borders: warm, light
GUIDE = "#DDD6C8"       # centre and diagonal guides
TRACE = "#CFC8BB"       # tracing glyphs, about 20 % ink: survives toner saving, quiet under your own ink
DONE = "#A39B8C"        # strokes already written, in the step strip
FUTURE = "#EEE9DF"      # strokes still to come
BRICK = "#A53A2B"
TONES = {1: "#B3382C", 2: "#B07514", 3: "#33803F", 4: "#2B5F9E", 5: "#8A857C"}
LEVELS = ["#33803F", "#1F7F74", "#2B5F9E", "#5D4D9C", "#9C3F74", "#B3382C", "#7A5A24"]
PAD = 70


def glyph(ch, x, y, size, fill=INK, upto=None, opacity=1.0):
    rec = DATA[ch]
    out = [f'<svg x="{x:.2f}" y="{y:.2f}" width="{size}" height="{size}" viewBox="{-PAD} {-PAD} {1024 + 2 * PAD} {1024 + 2 * PAD}" overflow="visible">',
           '<g transform="scale(1,-1) translate(0,-900)">']
    op = f' fill-opacity="{opacity}"' if opacity < 1 else ""
    for i, d in enumerate(rec["strokes"]):
        col = fill if upto is None else DONE if i < upto else INK if i == upto else FUTURE
        out.append(f'<path d="{d}" fill="{col}"{op}/>')
    if upto is not None:
        out.append(direction(rec["medians"][upto]))
    out.append("</g></svg>")
    return "".join(out)


def part_svg(ch, part, fill="#8A857C"):
    """One part of [ch] drawn from its own strokes, trimmed to the ground they cover, for running
    text. A font's side form (糹, 亻, 氵) sits in the left of a full-width square and leaves a gap
    after it; drawn this way each part is only as wide as it is in the character. Bounds come from
    the stroke medians, padded by about half a stroke's width."""
    rec = DATA[ch]
    idx = [i for i, c in enumerate(rec.get("strokeComponents", [])) if c == part]
    pts = [pt for i in idx for pt in rec["medians"][i]]
    if not pts:
        return ""
    pad = 46
    x0, x1 = min(p[0] for p in pts) - pad, max(p[0] for p in pts) + pad
    y0, y1 = 900 - max(p[1] for p in pts) - pad, 900 - min(p[1] for p in pts) + pad
    w, h = x1 - x0, y1 - y0
    k = 1.22 / max(w, h)                       # the longer side spans 1.22 em
    paths = "".join(f'<path d="{rec["strokes"][i]}"/>' for i in idx)
    return (f'<svg class="pt" viewBox="{x0} {y0} {w} {h}" style="width:{w * k:.3f}em;height:{h * k:.3f}em">'
            f'<g fill="{fill}" transform="scale(1,-1) translate(0,-900)">{paths}</g></svg>')


def direction(pts):
    """A start ring on the new stroke and a thin arrow beside it, in brick."""
    seg = [math.dist(pts[i], pts[i + 1]) for i in range(len(pts) - 1)]
    total = sum(seg) or 1
    want = max(total * 0.7, min(total, 160))
    path, run = [pts[0]], 0.0
    for i, s in enumerate(seg):
        if run + s >= want:
            t = (want - run) / s if s else 0
            path.append((pts[i][0] + (pts[i + 1][0] - pts[i][0]) * t, pts[i][1] + (pts[i + 1][1] - pts[i][1]) * t))
            break
        path.append(pts[i + 1])
        run += s
    shifted = []
    for i, (px, py) in enumerate(path):
        a, b = path[max(i - 1, 0)], path[min(i + 1, len(path) - 1)]
        dx, dy = b[0] - a[0], b[1] - a[1]
        ln = math.hypot(dx, dy) or 1
        shifted.append((px - dy / ln * 95, py + dx / ln * 95))
    if len(shifted) > 2:
        shifted = shifted[1:]
    (x0, y0), (x1, y1) = shifted[-2], shifted[-1]
    ang = math.atan2(y1 - y0, x1 - x0)
    a1 = (x1 - 60 * math.cos(ang - .55), y1 - 60 * math.sin(ang - .55))
    a2 = (x1 - 60 * math.cos(ang + .55), y1 - 60 * math.sin(ang + .55))
    line = " ".join(f"{px:.0f},{py:.0f}" for px, py in shifted)
    sx, sy = pts[0]
    st = f'fill="none" stroke="{BRICK}" stroke-width="20" stroke-linecap="round" stroke-linejoin="round"'
    return (f'<polyline points="{line}" {st}/><polyline points="{a1[0]:.0f},{a1[1]:.0f} {x1:.0f},{y1:.0f} {a2[0]:.0f},{a2[1]:.0f}" {st}/>'
            f'<circle cx="{sx}" cy="{sy}" r="38" fill="#fff" stroke="{BRICK}" stroke-width="18"/>')


def box(x, y, s, mi=True):
    g = [f'<rect x="{x:.2f}" y="{y:.2f}" width="{s}" height="{s}" fill="none" stroke="{LINE}" stroke-width="0.22"/>',
         f'<path d="M{x:.2f} {y + s / 2:.2f}h{s}M{x + s / 2:.2f} {y:.2f}v{s}" stroke="{GUIDE}" stroke-width="0.2" stroke-dasharray="0.9 0.7"/>']
    if mi:
        g.append(f'<path d="M{x:.2f} {y:.2f}l{s} {s}M{x + s:.2f} {y:.2f}l{-s} {s}" stroke="{GUIDE}" stroke-width="0.22" stroke-dasharray="0.2 0.9" stroke-linecap="round"/>')
    return "".join(g)


def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def qr_svg(url, x, y, size):
    rows = subprocess.run([str(QR_BIN), url], capture_output=True, text=True, check=True).stdout.split()
    n = len(rows)
    m = size / n
    d = "".join(f"M{x + c * m:.3f} {y + r * m:.3f}h{m:.3f}v{m:.3f}h{-m:.3f}z" for r, row in enumerate(rows) for c, v in enumerate(row) if v == "1")
    return f'<path d="{d}" fill="{INK}"/>'


LOGO = f'<img src="{(HERE / "logo-mono.svg").as_uri()}" alt="">'

# ---------------------------------------------------------------- layout (mm)

PAPER = {"A4": (210.0, 297.0), "Letter": (215.9, 279.4)}
COLS, CELL = 10, 18.0
TOP, BOTTOM = 11.0, 10.0


def char_block(ch, syl, x, width, extra=0):
    """Model, reading and gloss, numbered stroke-order strip, then rows from tracing to recall;
    [extra] blank recall rows fill space the page would otherwise leave empty."""
    rec = DATA[ch]
    n = len(rec["strokes"])
    if tone_of(syl) == 5:                      # a neutral tone in the word: show the character's own reading
        syl = lookup(ch)[0] or syl
    _, senses = lookup(ch, syl)
    svg, html = [], []
    model = 24.0
    svg.append(box(x, 0, model) + glyph(ch, x, 0, model))
    tx = x + model + 5
    parts = [part_svg(ch, k) for k, c in enumerate(rec.get("components", [])) if c]
    parts = [p for p in parts if p]
    meta = esc(f"{n} strokes") + (" · " + '<i class="plus">+</i>'.join(parts) if len(parts) > 1 else "")
    html.append(f'<div class="ch" style="left:{tx}mm;top:-0.6mm;width:{x + width - tx}mm">'
                f'<b style="color:{TONES[tone_of(syl)]}">{marked(syl)}</b><span class="gl">{esc("; ".join(senses[:4]))}</span>'
                f'<span class="mt">{meta}</span></div>')
    gap, avail, step = 1.0, x + width - tx, 13.0
    if n > int((avail + gap) // (step + gap)):
        step = 12.0
    max_line = int((avail + gap) // (step + gap))
    lines = -(-n // max_line)
    per_line = -(-n // lines)
    sy = 7.6
    for k in range(n):
        line, col = divmod(k, per_line)
        bx, by = tx + col * (step + gap), sy + line * (step + 3.4)
        svg.append(box(bx, by, step, mi=False) + glyph(ch, bx, by, step, upto=k))
        svg.append(f'<text x="{bx + 0.6:.2f}" y="{by + step + 2.5:.2f}" class="n">{k + 1}</text>')
    y = max(model, sy + lines * (step + 3.4) - 1.0) + 4.0
    fades = [1, 1, 1, .7, .45, .22, 0, 0, 0, 0]
    for row in [[1] * COLS, fades, [1] + [0] * (COLS - 1)] + [[0] * COLS] * extra:
        for c, op in enumerate(row):
            svg.append(box(x + c * CELL, y, CELL) + (glyph(ch, x + c * CELL, y, CELL, fill=TRACE, opacity=op) if op else ""))
        y += CELL
    return "".join(svg), "".join(html), y


def word_height(rows):
    return 5.0 + rows * CELL + (rows - 1) * 2.0


def word_block(word, x, rows):
    """The whole word in groups: traced, then one model per row, then from memory."""
    n = len(word)
    groups, c = [], 0
    while c + n <= COLS:
        groups.append(c)
        c += n + 1
    full, first, blank = [True] * len(groups), [True] + [False] * (len(groups) - 1), [False] * len(groups)
    pattern = [first] if rows == 1 else [full, first] + [blank] * (rows - 2)
    svg = []
    html = f'<div class="lab" style="left:{x}mm;top:0">The whole word</div>'
    y = 5.0
    for row in pattern:
        for gi, start in enumerate(groups):
            for i, ch in enumerate(word):
                cx = x + (start + i) * CELL
                svg.append(box(cx, y, CELL) + (glyph(ch, cx, y, CELL, fill=TRACE) if row[gi] else ""))
        y += CELL + 2.0
    return "".join(svg), html, y - 2.0


def pos_label(pos):
    names = [p[:1].upper() + p[1:] for p in pos]
    return names[0] if len(names) == 1 else ", ".join(names[:-1]) + " & " + names[-1] if names else ""


def header(word, py_num, senses, level, pos, x, w):
    """Page one only: the word drawn from its own strokes, tone-coloured reading, one badge for level
    and part of speech, and a fixed two-line definition."""
    svg, html = [], []
    size = 19.0
    for i, ch in enumerate(word):
        svg.append(glyph(ch, x - 1.2 + i * (size - 2.6), 0, size))
    sx = x + len(word) * (size - 2.6) + 4.5
    sylls = py_num.split()
    py = "<span>" + "".join(f'<span style="color:{TONES[tone_of(s)]}">{marked(s)}</span>' for s in sylls) + "</span>"
    badge = ""
    if level:
        tag = f"HSK {level}" + (f"<i>{esc(pos_label(pos))}</i>" if pos else "")
        badge = f'<span class="lv" style="color:{LEVELS[level - 1]};border-color:{LEVELS[level - 1]}">{tag}</span>'
    html.append(f'<div class="hd" style="left:{sx}mm;top:0.6mm;width:{x + w - sx}mm">'
                f'<div class="py">{py}{badge}</div>'
                f'<div class="def">{esc("; ".join(senses))}</div></div>')
    return "".join(svg), "".join(html), size + 7.0


GAP = 7.0          # between blocks
WORD_ROWS_MAX = 4  # past this, spare room goes to the characters' recall rows


def plan(heights, word_len, avail_first, avail_rest):
    """Which character blocks go on which page, whether the word rows come, and how spare room is
    spent: [(page blocks, extra rows per block, word rows)]. Blocks are never split; the word rows
    sit alone on a page only when no character can join them; a one-page word never gets a second
    page just for its word rows."""
    pages, cur, used = [], [], 0.0
    for i, h in enumerate(heights):
        avail = avail_first if not pages else avail_rest
        if cur and used + GAP + h > avail:
            pages.append(cur)
            cur, used = [], 0.0
        used += (GAP if cur else 0) + h
        cur.append(i)
    pages.append(cur)
    with_word = word_len > 1
    if with_word:
        avail = avail_first if len(pages) == 1 else avail_rest
        used = sum(heights[i] for i in pages[-1]) + GAP * (len(pages[-1]) - 1)
        if used + GAP + word_height(1) > avail:
            if len(pages) == 1:
                with_word = False                       # stay on one page
            else:
                # no room on the last page: start one more page for the word rows, taking the previous
                # page's last character along when it can spare one, so the new page is never word rows alone
                pages.append([pages[-1].pop()] if len(pages[-1]) > 1 else [])
    result = []
    for n, page in enumerate(pages):
        avail = avail_first if n == 0 else avail_rest
        spare = avail - sum(heights[i] for i in page) - GAP * max(len(page) - 1, 0)
        extra = [0] * len(page)
        rows = 0
        if with_word and n == len(pages) - 1:
            spare -= (GAP if page else 0) + word_height(1)
            rows = 1
            while rows < WORD_ROWS_MAX and spare >= CELL + 2.0:
                rows += 1
                spare -= CELL + 2.0
        k = 0
        while page and spare >= CELL:                    # round-robin, last block first: it sits nearest the gap
            extra[len(page) - 1 - k % len(page)] += 1
            spare -= CELL
            k += 1
        if rows and not page:
            while spare >= CELL + 2.0:
                rows += 1
                spare -= CELL + 2.0
        result.append((page, extra, rows))
    return result


def pages(simp, trad, script, paper):
    W, H = PAPER[paper]
    word = simp if script == "hans" else trad
    py_num, senses = lookup(word)
    sylls = py_num.split()
    level, pos = hsk(simp)
    slug = "".join(marked(s).lower() for s in sylls)
    slug = slug.translate(str.maketrans("āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜü", "aaaaeeeeiiiioooouuuuvvvvv"))
    url = f"https://szdict.com/zh-{script}/word/{urllib.parse.quote(word)}/{slug}"
    grid_w = COLS * CELL
    x = (W - grid_w) / 2
    qr = 13.0
    bottom = H - TOP - BOTTOM - qr - 7.0          # content height above the footer
    chars, seen = [], []
    for ch, syl in zip(word, sylls):
        if ch not in seen and ch in DATA:
            seen.append(ch)
            chars.append((ch, syl))
    heights = [char_block(ch, syl, x, grid_w)[2] for ch, syl in chars]
    hsvg, hhtml, hh = header(word, py_num, senses, level, pos, x, grid_w)
    layout = plan(heights, len(word), bottom - hh, bottom)
    out = []
    for n, (page, extra, rows) in enumerate(layout):
        svg, html, y = ([hsvg], [hhtml], hh) if n == 0 else ([], [], 0.0)
        for j, i in enumerate(page):
            s_, h_, height = char_block(*chars[i], x, grid_w, extra[j])
            svg.append(f'<g transform="translate(0,{y:.2f})">{s_}</g>')
            html.append(f'<div class="blk" style="top:{y:.2f}mm">{h_}</div>')
            y += height + GAP
        if rows:
            s_, h_, height = word_block(word, x, rows)
            svg.append(f'<g transform="translate(0,{y:.2f})">{s_}</g>')
            html.append(f'<div class="blk" style="top:{y:.2f}mm">{h_}</div>')
        out.append((svg, html))
    result = []
    reading = "".join(marked(s) for s in sylls)
    for i, (s, h) in enumerate(out):
        fy = H - BOTTOM - qr
        where = f"{esc(word)} {reading}" + (f" · page {i + 1} of {len(out)}" if len(out) > 1 else "")
        sig = (f'<div class="foot" style="left:{x}mm;width:{grid_w}mm;top:{fy}mm;height:{qr}mm">'
               f'<div class="logo">{LOGO}</div><div class="name"><b>Shenzhen Dictionary</b><span>Stroke order practice · {where}</span></div>'
               f'<span class="cap"><b>Watch it written</b><span>Scan to open {esc(word)} in Shenzhen Dictionary</span></span></div>')
        result.append(f'<section class="page" style="width:{W}mm;height:{H}mm">'
                      f'<svg class="grid" width="{W}mm" height="{H}mm" viewBox="0 0 {W} {H}">'
                      f'<path d="M{x} {fy - 3.4:.2f}h{grid_w}" stroke="{INK}" stroke-width="0.3"/>'
                      f'{qr_svg(url, x + grid_w - qr, fy, qr)}'
                      f'<g transform="translate(0,{TOP})">{"".join(s)}</g></svg>'
                      f'<div class="layer" style="top:{TOP}mm">{"".join(h)}</div>{sig}</section>')
    return result, word


CSS = """
@font-face{font-family:SS3;src:url('FONT/source_sans_3_regular.otf');font-weight:400}
@font-face{font-family:SS3;src:url('FONT/source_sans_3_medium.otf');font-weight:500}
@font-face{font-family:SS3;src:url('FONT/source_sans_3_semibold.otf');font-weight:600}
@font-face{font-family:SS3;src:url('FONT/source_sans_3_bold.otf');font-weight:700}
@page{size:PWmm PHmm;margin:0}
html,body{margin:0;padding:0}
body{font-family:SS3,'Source Sans 3',sans-serif;color:#221F1A;-webkit-print-color-adjust:exact;print-color-adjust:exact}
.page{position:relative;overflow:hidden;break-after:page}.page:last-child{break-after:auto}
.grid{position:absolute;left:0;top:0}
.layer{position:absolute;left:0;right:0}
.blk{position:absolute;left:0;right:0}
.blk>div{position:absolute}
.n{font:2.3px SS3;fill:#8A857C}
.hd{position:absolute}
.py{font-size:15pt;font-weight:600;line-height:1.1;display:flex;align-items:center;gap:2.6mm;white-space:nowrap}
.lv{font-size:7.5pt;font-weight:600;border:0.25mm solid;border-radius:1.6mm;padding:0 1.4mm;line-height:1.4}
.lv i{font-style:normal}.lv i::before{content:'·';margin:0 1mm}
.def{margin-top:1.8mm;font-size:10pt;line-height:1.32;height:calc(10pt*1.32*2);overflow:hidden;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical}
.ch{display:flex;align-items:baseline;font-size:8.5pt;line-height:1.2;white-space:nowrap;color:#6F695E}
.ch b{font-size:12pt;font-weight:600;margin-right:2mm;flex:none}
.ch .gl{flex:0 1 auto;overflow:hidden;text-overflow:ellipsis}
.ch .mt{flex:none;margin-left:2.2mm;color:#8A857C}
.ch .mt::before{content:'·';margin-right:2.2mm}
.ch .mt .pt{display:inline-block;vertical-align:middle;margin-top:-.15em;overflow:visible}
.ch .mt .plus{font-style:normal;margin:0 .3em 0 .42em}
.lab{font-size:8.5pt;font-weight:600;color:#6F695E}
.foot{position:absolute;display:flex;align-items:center;gap:2.4mm}
.foot .logo{width:9mm;height:9mm;flex:none}.foot .logo img{width:100%;height:100%;display:block}
.foot .name{flex:1;display:flex;flex-direction:column;line-height:1.15}
.foot .name b{font-size:10pt;font-weight:700}
.foot .name span{font-size:7pt;color:#6F695E;margin-top:.4mm}
.foot .cap{display:flex;flex-direction:column;align-items:flex-end;margin-right:15.5mm;line-height:1.25;font-size:6.5pt;color:#8A857C}
.foot .cap b{font-size:7.5pt;font-weight:600;color:#221F1A}
"""


def main():
    simp, trad, script, paper, out = sys.argv[1:6]
    W, H = PAPER[paper]
    secs, word = pages(simp, trad, script, paper)
    css = CSS.replace("FONT", FONT.as_uri()).replace("PW", str(W)).replace("PH", str(H))
    html = (f"<!DOCTYPE html><html lang='zh'><head><meta charset='utf-8'><title>{word} · stroke order practice · Shenzhen Dictionary</title>"
            f"<style>{css}</style></head><body>{''.join(secs)}</body></html>")
    Path(out).write_text(html, encoding="utf-8")
    print(f"{out}: {len(secs)} page(s)", file=sys.stderr)


if __name__ == "__main__":
    main()
