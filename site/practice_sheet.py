"""Stroke order practice sheets (MED-090…MED-092): one PDF per word, drawn on request.

    /{mode}-{script}/word/{headword}/{reading}/practice.pdf            A4
    /{mode}-{script}/word/{headword}/{reading}/practice.pdf?paper=letter

The layout is design/practice-sheet/make_sheet.py's (the reviewed prototype), drawn with reportlab
instead of printed by a browser: per character a model, its reading and gloss, a numbered
stroke-by-stroke strip, then rows from tracing to writing from memory; the whole word after them;
a footer on every page with the logo, the page count and a QR code back to the word page.

Every Han character is drawn from the release's own stroke outlines (strokes/<n>.hzb, the
stroke library's HZB1 archives), so no CJK font is needed; the Latin text is the app's Source Sans 3,
converted once from the release's OpenType (CFF) files to TrueType, which reportlab embeds.

Needs python3-reportlab and python3-fonttools (both Debian packages); the word page service runs
without them and answers 404 for these URLs (see server.py).
"""
from __future__ import annotations

from collections import OrderedDict
from dataclasses import dataclass
import io
import math
import os
from pathlib import Path
import re
import struct
import sys
import tempfile
import threading
import xml.etree.ElementTree as ET

from reportlab.graphics.barcode import qrencoder
from reportlab.lib.colors import HexColor
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen import canvas as pdfcanvas
from reportlab.pdfgen.canvas import FILL_EVEN_ODD, FILL_NON_ZERO

# Bump when the drawing changes: it is part of every cached sheet's name.
VERSION = "2"

HERE = Path(__file__).resolve().parent
LOGO = HERE / "sheet-logo.svg"
FONT_DIR = "composeResources/com.szdict.app.resources/font"
FONTS = {
    "SS3": "source_sans_3_regular.otf",
    "SS3-Medium": "source_sans_3_medium.otf",
    "SS3-Semibold": "source_sans_3_semibold.otf",
    "SS3-Bold": "source_sans_3_bold.otf",
}
PAPERS = {"a4": (210.0, 297.0), "letter": (215.9, 279.4)}

# ---------------------------------------------------------------- look (the app's Ink & brick palette)

INK = "#221F1A"
MUTED = "#6F695E"
FAINT = "#8A857C"
LINE = "#D3CBBC"        # box borders: warm, light
GUIDE = "#DDD6C8"       # centre and diagonal guides
TRACE = "#CFC8BB"       # tracing glyphs, about 20 % ink: survives toner saving, quiet under your own ink
DONE = "#A39B8C"        # strokes already written, in the step strip
FUTURE = "#EEE9DF"      # strokes still to come
BRICK = "#A53A2B"
MANDARIN_TONES = {1: "#B3382C", 2: "#B07514", 3: "#33803F", 4: "#2B5F9E", 5: FAINT}
CANTONESE_TONES = {1: "#B3382C", 2: "#B07514", 3: "#33803F", 4: "#2B5F9E", 5: "#7A5A24", 6: "#5A6478", 0: FAINT}
LEVELS = ["#33803F", "#1F7F74", "#2B5F9E", "#5D4D9C", "#9C3F74", "#B3382C", "#7A5A24"]
PAD = 70                # glyph box margin, in outline units (the em is 1024, the baseline 900)

# ---------------------------------------------------------------- layout (mm, from the page top)

COLS, CELL = 10, 18.0
TOP, BOTTOM = 11.0, 10.0
QR = 13.0
GAP = 7.0               # between blocks
WORD_ROWS_MAX = 4       # past this, spare room goes to the characters' recall rows


# ---------------------------------------------------------------- stroke outlines (HZB1)

@dataclass
class Glyph:
    outlines: list      # per stroke: [(command, coords)], y up, baseline at 900
    medians: list       # per stroke: [(x, y)]
    components: list    # part labels, or []
    memberships: list   # per stroke: index into components, or None


class _Reader:
    def __init__(self, raw: bytes):
        self.raw, self.at = raw, 0

    def take(self, n: int) -> bytes:
        if self.at + n > len(self.raw):
            raise ValueError("truncated record")
        out = self.raw[self.at:self.at + n]
        self.at += n
        return out

    def uv(self) -> int:
        out, shift = 0, 0
        while shift <= 28:
            b = self.take(1)[0]
            out |= (b & 127) << shift
            if b < 128:
                return out
            shift += 7
        raise ValueError("oversized varint")


ARITY = {"M": 2, "L": 2, "Q": 4, "C": 6, "Z": 0}
CODES = "MLQCZ"


def decode_glyph(raw: bytes) -> Glyph:
    """One record of an HZB1 archive (tools/generate_stroke_data.py's encode_record, read back)."""
    r = _Reader(raw)
    count, component_count = r.uv(), r.uv()
    labels = [r.take(r.uv()).decode("utf-8") for _ in range(max(component_count - 1, 0))]
    outlines, medians, memberships = [], [], []
    for _ in range(count):
        flags, info = r.uv(), r.uv()
        memberships.append(None if flags >> 1 == 0 else (flags >> 1) - 1)
        n, scale = info >> 1, 2 if info & 1 else 1
        bits = int.from_bytes(r.take((n * 3 + 7) // 8), "little")
        commands = [CODES[(bits >> (3 * i)) & 7] for i in range(n)]
        axes = []
        for _axis in (0, 1):
            previous, values = 0, []
            for c in commands:
                for _ in range(ARITY[c] // 2):
                    d = r.uv()
                    previous += (d >> 1) ^ -(d & 1)
                    values.append(previous / scale)
            axes.append(iter(values))
        outlines.append([(c, tuple(next(axes[j % 2]) for j in range(ARITY[c]))) for c in commands])
        points, previous = [], [0, 0]
        for _ in range(r.uv()):
            point = []
            for axis in (0, 1):
                v = r.uv()
                if v == 0xFFFFFFFF:
                    current = struct.unpack("<d", r.take(8))[0]
                else:
                    current = previous[axis] + ((v >> 1) ^ -(v & 1))
                point.append(current)
                previous[axis] = int(current)
            points.append(tuple(point))
        medians.append(points)
    return Glyph(outlines, medians, labels, memberships)


STROKE_SHARDS = 4096     # WEB_SHARDS in pipeline/strokes/build.py


class StrokeArchive:
    """The release's strokes/<code point % 4096>.hzb, read as needed. Only the glyphs drawn last are kept:
    a decoded one takes about 80 KB, so all 25,000 characters would take 2 GB of the service's memory."""

    MAX_GLYPHS = 256         # about 20 MB; a sheet asks for each of its few characters several times

    def __init__(self, folder: Path):
        self.folder = folder
        self._glyphs: OrderedDict[str, Glyph | None] = OrderedDict()     # least recently used first
        self._lock = threading.Lock()

    def _read(self, ch: str) -> Glyph | None:
        cp = ord(ch)
        file = self.folder / f"{cp % STROKE_SHARDS}.hzb"
        try:
            raw = file.read_bytes()
        except FileNotFoundError:
            return None
        if raw[:4] != b"HZB1":
            raise ValueError(f"strokes/{file.name} is not HZB1")
        count, dir_len = struct.unpack_from("<II", raw, 4)
        for i in range(count):
            found, offset, length = struct.unpack_from("<III", raw, 20 + 12 * i)
            if found == cp:
                start = 20 + dir_len + offset
                return decode_glyph(raw[start:start + length])
        return None

    def get(self, ch: str) -> Glyph | None:
        with self._lock:
            if ch in self._glyphs:
                self._glyphs.move_to_end(ch)
                return self._glyphs[ch]
            glyph = self._glyphs[ch] = self._read(ch)
            if len(self._glyphs) > self.MAX_GLYPHS:
                self._glyphs.popitem(last=False)
            return glyph


# ---------------------------------------------------------------- fonts

_fonts_lock = threading.Lock()
_fonts_ready = False


def otf_to_ttf(src: Path, dst: Path) -> None:
    """CFF outlines to TrueType quadratics (fontTools' otf2ttf snippet): reportlab embeds TrueType only."""
    from fontTools.pens.cu2quPen import Cu2QuPen
    from fontTools.pens.ttGlyphPen import TTGlyphPen
    from fontTools.ttLib import TTFont as FontFile, newTable

    font = FontFile(str(src))
    order = font.getGlyphOrder()
    glyph_set = font.getGlyphSet()
    font["loca"] = newTable("loca")
    font["glyf"] = glyf = newTable("glyf")
    glyf.glyphOrder, glyf.glyphs = order, {}
    for name in order:
        pen = TTGlyphPen(glyph_set)
        glyph_set[name].draw(Cu2QuPen(pen, 1.0, reverse_direction=True))
        glyf[name] = pen.glyph()
    font["head"].glyphDataFormat = 0
    maxp = font["maxp"] = newTable("maxp")
    maxp.tableVersion = 0x00010000
    for field in ("maxZones", "maxTwilightPoints", "maxStorage", "maxFunctionDefs", "maxInstructionDefs",
                  "maxStackElements", "maxSizeOfInstructions", "maxComponentElements"):
        setattr(maxp, field, 0)
    maxp.maxZones = 1
    post = font["post"]
    post.formatType, post.extraNames, post.mapping, post.glyphOrder = 2.0, [], {}, order
    for tag in ("CFF ", "VORG"):
        if tag in font:
            del font[tag]
    font.sfntVersion = "\x00\x01\x00\x00"
    font.save(str(dst))


def ensure_fonts(release: Path, cache: Path) -> None:
    global _fonts_ready
    with _fonts_lock:
        if _fonts_ready:
            return
        folder = cache / "fonts"
        folder.mkdir(parents=True, exist_ok=True)
        for name, file in FONTS.items():
            src = release / FONT_DIR / file
            stat = src.stat()
            dst = folder / f"{src.stem}-{stat.st_size}-{int(stat.st_mtime)}.ttf"
            if not dst.exists():
                tmp = dst.with_suffix(f".{os.getpid()}.tmp")
                otf_to_ttf(src, tmp)
                os.replace(tmp, dst)
            pdfmetrics.registerFont(TTFont(name, str(dst)))
        _fonts_ready = True


def font_metrics(name: str) -> tuple[float, float]:
    """Ascent and descent (negative) per point of size."""
    face = pdfmetrics.getFont(name).face
    return face.ascent / 1000, face.descent / 1000


PT = 25.4 / 72          # mm per point


def baseline(top: float, line_height: float, font: str, size_pt: float) -> float:
    """Where CSS puts the baseline of a line box [line_height] mm tall starting at [top]."""
    asc, desc = font_metrics(font)
    content = (asc - desc) * size_pt * PT
    return top + (line_height - content) / 2 + asc * size_pt * PT


# ---------------------------------------------------------------- readings

MARKS = {"a": "āáǎà", "e": "ēéěè", "i": "īíǐì", "o": "ōóǒò", "u": "ūúǔù", "ü": "ǖǘǚǜ"}


def tone_of(canonical_syllable: str) -> int:
    return int(canonical_syllable[-1]) if canonical_syllable[-1:].isdigit() else 0


# ---------------------------------------------------------------- the sheet's content


@dataclass
class CharInfo:
    ch: str
    glyph: Glyph
    reading: str        # display form
    tone: int
    gloss: str


@dataclass
class Sheet:
    mode: str           # "zh" or "yue"
    script: str
    word: str
    syllables: list     # [(display, tone)]
    senses: list
    level: int | None
    pos: list
    url: str
    chars: list         # [CharInfo], each distinct character with strokes, in order

    @property
    def tones(self):
        return MANDARIN_TONES if self.mode == "zh" else CANTONESE_TONES

    @property
    def reading(self) -> str:
        sep = "" if self.mode == "zh" else " "
        return sep.join(s for s, _ in self.syllables)


def _senses_of(ds, e) -> list[str]:
    body = ds.body(e)
    return [s["t"].strip() for s in body.get("senses", []) if s.get("t", "").strip()]


def _syllables(e) -> list[tuple[str, int]]:
    canon = e.canonical.split()
    display = e.display.split()
    if len(display) != len(canon):
        display = canon
    tones = []
    for c in canon:
        t = tone_of(c)
        tones.append((5 if t in (0, 5) else t) if e.mode.code == "zh" else t)
    return list(zip(display, tones))


def build_sheet(ds, generate, strokes: StrokeArchive, script: str, head: str, slug: str) -> Sheet | None:
    entries = generate.word_entries(ds, script, head, slug)
    if not entries:
        return None
    e = entries[0]
    word = e.form(script)
    senses = []
    for x in entries:
        senses += [s for s in _senses_of(ds, x) if s not in senses]
    level, pos = None, []
    hsk = [h for h in (e.hsk or ()) if isinstance(h, dict) and h.get("l")]
    if hsk:
        level = min(int(h["l"]) for h in hsk)
        first = next(h for h in hsk if int(h["l"]) == level)
        pos = [ds.pos_labels.get(p, p) for p in first.get("pos", [])]
    syllables = _syllables(e)
    zh = e.mode.code == "zh"
    chars, seen = [], set()
    # One syllable per character when they line up (not for 儿化 or letters).
    per_char = syllables if len(syllables) == len(word) else [None] * len(word)
    for ch, syl in zip(word, per_char):
        if ch in seen or not generate.is_han(ch):
            continue
        glyph = strokes.get(ch)
        if glyph is None or not glyph.outlines:
            continue
        seen.add(ch)
        canon = None
        if syl is not None and not (zh and syl[1] == 5):
            canon = e.canonical.split()[word.index(ch)]
        own = ds.find(ch, canon, script) if canon else None
        own = own or ds.char(ch, script)
        if syl is None or (zh and syl[1] == 5):   # a neutral tone in the word: the character's own reading
            syl = _syllables(own)[0] if own else (syl or ("", 0))
        gloss = "; ".join(_senses_of(ds, own)[:4]) if own else ""
        chars.append(CharInfo(ch, glyph, syl[0], syl[1], gloss))
    if not chars:
        return None
    url = generate.absolute(generate.word_url(e.mode.code, script, word, slug))
    return Sheet(e.mode.code, script, word, syllables, senses, level, pos, url, chars)


def pos_label(pos: list[str]) -> str:
    names = [p[:1].upper() + p[1:] for p in pos]
    if not names:
        return ""
    return names[0] if len(names) == 1 else ", ".join(names[:-1]) + " & " + names[-1]


# ---------------------------------------------------------------- pagination (the prototype's plan())


def word_height(rows: int) -> float:
    return 5.0 + rows * CELL + (rows - 1) * 2.0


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
                with_word = False
            else:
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
        while page and spare >= CELL:
            extra[len(page) - 1 - k % len(page)] += 1
            spare -= CELL
            k += 1
        if rows and not page:
            while spare >= CELL + 2.0:
                rows += 1
                spare -= CELL + 2.0
        result.append((page, extra, rows))
    return result


def strip_geometry(n: int, avail: float) -> tuple[float, int, int]:
    """Step size, steps per line and lines of the stroke-by-stroke strip."""
    gap, step = 1.0, 13.0
    if n > int((avail + gap) // (step + gap)):
        step = 12.0
    max_line = max(int((avail + gap) // (step + gap)), 1)
    lines = -(-n // max_line)
    return step, -(-n // lines), lines


def char_height(n_strokes: int, avail: float, extra: int = 0) -> float:
    step, _, lines = strip_geometry(n_strokes, avail)
    top = max(24.0, 7.6 + lines * (step + 3.4) - 1.0) + 4.0
    return top + (3 + extra) * CELL


# ---------------------------------------------------------------- drawing


_colours: dict = {}


def _hex(c: str):
    if c not in _colours:
        _colours[c] = HexColor(c)
    return _colours[c]


class Painter:
    """A reportlab canvas addressed in mm from the page's top-left corner, as the prototype's SVG."""

    def __init__(self, c, height_mm: float, strokes: StrokeArchive):
        self.c, self.H, self.strokes = c, height_mm, strokes
        self.dy = 0.0                    # block offset, added to every y

    def X(self, x):
        return x * mm

    def Y(self, y):
        return (self.H - (y + self.dy)) * mm

    # -- shapes

    def outline_path(self, outline):
        p = self.c.beginPath()
        cx = cy = 0.0
        for cmd, v in outline:
            if cmd == "M":
                p.moveTo(*v)
                cx, cy = v
            elif cmd == "L":
                p.lineTo(*v)
                cx, cy = v
            elif cmd == "Q":
                qx, qy, x, y = v
                p.curveTo(cx + 2 / 3 * (qx - cx), cy + 2 / 3 * (qy - cy), x + 2 / 3 * (qx - x), y + 2 / 3 * (qy - y), x, y)
                cx, cy = x, y
            elif cmd == "C":
                p.curveTo(*v)
                cx, cy = v[4], v[5]
            else:
                p.close()
        return p

    def glyph(self, glyph: Glyph, x, y, size, fill=INK, upto=None, opacity=1.0):
        """[glyph] in a [size] mm square at (x, y), as the prototype's viewBox (−PAD … 1024 + PAD)."""
        c = self.c
        k = size / (1024 + 2 * PAD)
        c.saveState()
        c.translate(self.X(x + PAD * k), self.Y(y + (900 + PAD) * k))
        c.scale(k * mm, k * mm)
        for i, outline in enumerate(glyph.outlines):
            col = fill if upto is None else DONE if i < upto else INK if i == upto else FUTURE
            c.setFillColor(_hex(col))
            if opacity < 1:
                c.setFillAlpha(opacity)          # after the colour, which resets it
            c.drawPath(self.outline_path(outline), stroke=0, fill=1, fillMode=FILL_NON_ZERO)
        if upto is not None and upto < len(glyph.medians):
            self.direction(glyph.medians[upto])
        c.restoreState()

    def direction(self, pts):
        """A start ring on the new stroke and a thin arrow beside it, in brick (outline units)."""
        c = self.c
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
        # Beside the stroke, offset sideways as in the prototype.
        shifted = []
        for i, (px, py) in enumerate(path):
            a, b = path[max(i - 1, 0)], path[min(i + 1, len(path) - 1)]
            dx, dy = b[0] - a[0], b[1] - a[1]
            ln = math.hypot(dx, dy) or 1
            shifted.append((px - dy / ln * 95, py + dx / ln * 95))
        if len(shifted) > 2:
            shifted = shifted[1:]
        if len(shifted) < 2:
            shifted = [shifted[0], shifted[0]]
        (x0, y0), (x1, y1) = shifted[-2], shifted[-1]
        ang = math.atan2(y1 - y0, x1 - x0)
        a1 = (x1 - 60 * math.cos(ang - .55), y1 - 60 * math.sin(ang - .55))
        a2 = (x1 - 60 * math.cos(ang + .55), y1 - 60 * math.sin(ang + .55))
        c.setStrokeColor(_hex(BRICK))
        c.setLineWidth(20)
        c.setLineCap(1)
        c.setLineJoin(1)
        for line in (shifted, [a1, (x1, y1), a2]):
            p = c.beginPath()
            p.moveTo(*line[0])
            for q in line[1:]:
                p.lineTo(*q)
            c.drawPath(p, stroke=1, fill=0)
        c.setLineWidth(18)
        c.setFillColor(_hex("#FFFFFF"))
        c.circle(pts[0][0], pts[0][1], 38, stroke=1, fill=1)

    def box(self, x, y, s, mi=True):
        c = self.c
        c.saveState()
        c.setStrokeColor(_hex(LINE))
        c.setLineWidth(0.22 * mm)
        c.rect(self.X(x), self.Y(y + s), s * mm, s * mm, stroke=1, fill=0)
        c.setStrokeColor(_hex(GUIDE))
        c.setLineWidth(0.2 * mm)
        c.setDash([0.9 * mm, 0.7 * mm])
        c.line(self.X(x), self.Y(y + s / 2), self.X(x + s), self.Y(y + s / 2))
        c.line(self.X(x + s / 2), self.Y(y), self.X(x + s / 2), self.Y(y + s))
        if mi:
            c.setLineWidth(0.22 * mm)
            c.setLineCap(1)
            c.setDash([0.2 * mm, 0.9 * mm])
            c.line(self.X(x), self.Y(y), self.X(x + s), self.Y(y + s))
            c.line(self.X(x + s), self.Y(y), self.X(x), self.Y(y + s))
        c.restoreState()

    # -- text, with Han characters drawn from their strokes

    def runs_width(self, text: str, font: str, size_pt: float) -> float:
        w = 0.0
        for piece, han in split_han(text):
            w += len(piece) * size_pt * PT * 0.96 if han else pdfmetrics.stringWidth(piece, font, size_pt) / mm
        return w

    def text(self, x, base, text: str, font: str, size_pt: float, color=INK) -> float:
        """Draws [text] with its baseline at [base]; returns its width (mm)."""
        c = self.c
        start = x
        for piece, han in split_han(text):
            if han:
                em = size_pt * PT
                for ch in piece:
                    g = self.strokes.get(ch)
                    if g is not None:
                        # A full-width square sitting on the baseline, a little below it as fonts do.
                        self.glyph(g, x - em * 0.02, base - em * 0.86, em, fill=color)
                    x += em * 0.96
            else:
                c.setFillColor(_hex(color))
                c.setFont(font, size_pt)
                c.drawString(self.X(x), self.Y(base), piece)
                x += pdfmetrics.stringWidth(piece, font, size_pt) / mm
        return x - start

    def fit(self, text: str, font: str, size_pt: float, width: float) -> str:
        """[text], cut with an ellipsis to [width] mm."""
        if self.runs_width(text, font, size_pt) <= width:
            return text
        lo, hi = 0, len(text)
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if self.runs_width(text[:mid].rstrip(" ;,") + "…", font, size_pt) <= width:
                lo = mid
            else:
                hi = mid - 1
        return text[:lo].rstrip(" ;,") + "…"

    def wrap(self, text: str, font: str, size_pt: float, width: float, max_lines: int) -> list[str]:
        words, lines, cur = text.split(" "), [], ""
        for i, word in enumerate(words):
            trial = (cur + " " + word) if cur else word
            if self.runs_width(trial, font, size_pt) <= width or not cur:
                cur = trial
                continue
            lines.append(cur)
            cur = word
            if len(lines) == max_lines:
                cur = ""
                lines[-1] = self.fit(lines[-1] + " " + " ".join(words[i:]), font, size_pt, width)
                return lines
        if cur:
            lines.append(cur)
        return lines

    def part(self, glyph: Glyph, index: int, x, base, size_pt, fill=FAINT) -> float:
        """One part of a character drawn from its own strokes, trimmed to the ground they cover, for
        running text: a font's side form (糹, 亻, 氵) leaves a gap after it. Returns its width."""
        idx = [i for i, m in enumerate(glyph.memberships) if m == index]
        pts = [p for i in idx for p in glyph.medians[i]]
        if not pts:
            return 0.0
        pad, em = 46, size_pt * PT
        x0, x1 = min(p[0] for p in pts) - pad, max(p[0] for p in pts) + pad
        y0, y1 = min(p[1] for p in pts) - pad, max(p[1] for p in pts) + pad
        k = 1.22 * em / max(x1 - x0, y1 - y0)
        mid = base - 0.32 * em
        c = self.c
        c.saveState()
        c.translate(self.X(x - x0 * k), self.Y(mid) - (y0 + y1) / 2 * k * mm)
        c.scale(k * mm, k * mm)
        c.setFillColor(_hex(fill))
        for i in idx:
            c.drawPath(self.outline_path(glyph.outlines[i]), stroke=0, fill=1, fillMode=FILL_NON_ZERO)
        c.restoreState()
        return (x1 - x0) * k


HAN = re.compile(r"([⺀-⿟々〇〡-〩〸-〻㐀-䶿一-鿿豈-﫿\U00020000-\U0003134f]+)")


def split_han(text: str):
    for i, piece in enumerate(HAN.split(text)):
        if piece:
            yield piece, i % 2 == 1


# ---------------------------------------------------------------- logo

_logo_cache = None


def _svg_path(d: str):
    """Absolute and relative M L H V C Q Z (implicit repeats included) as [(command, coords)]."""
    tokens = re.findall(r"[MLHVCQZmlhvcqz]|[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?", d)
    out, i, cmd, cx, cy, sx, sy = [], 0, None, 0.0, 0.0, 0.0, 0.0
    arity = {"M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "Q": 4, "Z": 0}

    def num():
        nonlocal i
        v = float(tokens[i])
        i += 1
        return v

    while i < len(tokens):
        if tokens[i].isalpha():
            cmd = tokens[i]
            i += 1
        elif cmd is None:
            raise ValueError("path without a command")
        up, rel = cmd.upper(), cmd.islower()
        if up == "Z":
            out.append(("Z", ()))
            cx, cy = sx, sy
            continue
        v = [num() for _ in range(arity[up])]
        if up == "H":
            x = v[0] + (cx if rel else 0)
            out.append(("L", (x, cy)))
            cx = x
        elif up == "V":
            y = v[0] + (cy if rel else 0)
            out.append(("L", (cx, y)))
            cy = y
        else:
            if rel:
                v = [val + (cx if j % 2 == 0 else cy) for j, val in enumerate(v)]
            out.append(("L" if up == "L" else up, tuple(v)))
            cx, cy = v[-2], v[-1]
            if up == "M":
                sx, sy = cx, cy
                cmd = "l" if rel else "L"     # further pairs are line-tos
    return out


def logo():
    """(viewBox, [(matrix or None, [(path, fill, evenodd)])]) of sheet-logo.svg."""
    global _logo_cache
    if _logo_cache is None:
        ns = "{http://www.w3.org/2000/svg}"
        root = ET.parse(LOGO).getroot()
        box = [float(v) for v in root.get("viewBox").split()]
        groups = []
        for g in root.iter(f"{ns}g"):
            m = re.match(r"matrix\(([^)]*)\)", g.get("transform", ""))
            matrix = [float(v) for v in re.split(r"[ ,]+", m.group(1).strip())] if m else None
            paths = [(_svg_path(p.get("d")), p.get("fill", INK), p.get("fill-rule") == "evenodd") for p in g.iter(f"{ns}path")]
            groups.append((matrix, paths))
        _logo_cache = (box, groups)
    return _logo_cache


def draw_logo(p: Painter, x, y, size):
    box, groups = logo()
    c = p.c
    c.saveState()
    c.translate(p.X(x), p.Y(y))
    s = size / box[2] * mm
    c.scale(s, -s)                       # SVG: y down
    c.translate(-box[0], -box[1])
    for matrix, paths in groups:
        c.saveState()
        if matrix:
            c.transform(*matrix)
        for path, fill, evenodd in paths:
            c.setFillColor(_hex(fill))
            c.drawPath(p.outline_path(path), stroke=0, fill=1, fillMode=FILL_EVEN_ODD if evenodd else FILL_NON_ZERO)
        c.restoreState()
    c.restoreState()


def draw_qr(p: Painter, url: str, x, y, size):
    code = qrencoder.QRCode(None, qrencoder.QRErrorCorrectLevel.M)
    code.addData(url)
    code.make()
    n = code.getModuleCount()
    m = size / n
    c = p.c
    c.setFillColor(_hex(INK))
    for r in range(n):
        for col in range(n):
            if code.isDark(r, col):
                # A hair larger than the module, so neighbours meet without seams in any viewer.
                c.rect(p.X(x + col * m) - 0.01, p.Y(y + (r + 1) * m) - 0.01, m * mm + 0.02, m * mm + 0.02, stroke=0, fill=1)
    c.linkURL(url, (p.X(x), p.Y(y + size), p.X(x + size), p.Y(y)), relative=0)


# ---------------------------------------------------------------- blocks


def draw_header(p: Painter, s: Sheet, x, w) -> float:
    """Page one only: the word drawn from its own strokes, tone-coloured reading, one badge for
    level and part of speech, and a fixed two-line definition. Returns its height."""
    size = 19.0
    word_glyphs = [p.strokes.get(ch) for ch in s.word]
    for i, g in enumerate(word_glyphs):
        if g is not None:
            p.glyph(g, x - 1.2 + i * (size - 2.6), 0, size)
    sx = x + len(s.word) * (size - 2.6) + 4.5
    # Reading row: 15 pt semibold, line height 1.1, the badge centred on it.
    lh = 15 * 1.1 * PT
    base = baseline(0.6, lh, "SS3-Semibold", 15)
    cx = sx
    for i, (syl, tone) in enumerate(s.syllables):
        if i and s.mode != "zh":
            cx += pdfmetrics.stringWidth(" ", "SS3-Semibold", 15) / mm
        cx += p.text(cx, base, syl, "SS3-Semibold", 15, s.tones.get(tone, FAINT))
    if s.level:
        colour = LEVELS[s.level - 1]
        label = "HSK 7–9" if s.level == 7 else f"HSK {s.level}"
        tag = label + (" · " + pos_label(s.pos) if s.pos else "")
        bw = pdfmetrics.stringWidth(tag, "SS3-Semibold", 7.5) / mm + 2.8 + 0.5
        bh = 7.5 * 1.4 * PT + 0.5
        bx, by = cx + 2.6, 0.6 + (lh - bh) / 2
        c = p.c
        c.saveState()
        c.setStrokeColor(_hex(colour))
        c.setLineWidth(0.25 * mm)
        c.roundRect(p.X(bx + 0.125), p.Y(by + bh - 0.125), (bw - 0.25) * mm, (bh - 0.25) * mm, 1.6 * mm, stroke=1, fill=0)
        c.restoreState()
        p.text(bx + 1.65, baseline(by + 0.25, 7.5 * 1.4 * PT, "SS3-Semibold", 7.5), tag, "SS3-Semibold", 7.5, colour)
    # Definition: 10 pt, line height 1.32, two lines at most.
    dlh = 10 * 1.32 * PT
    top = 0.6 + lh + 1.8
    for i, line in enumerate(p.wrap("; ".join(s.senses), "SS3", 10, x + w - sx, 2)):
        p.text(sx, baseline(top + i * dlh, dlh, "SS3", 10), line, "SS3", 10, INK)
    return size + 7.0


def draw_char(p: Painter, s: Sheet, info: CharInfo, x, width, extra=0) -> float:
    """Model, reading and gloss, numbered stroke-order strip, then rows from tracing to recall;
    [extra] blank recall rows fill space the page would otherwise leave empty. Returns its height."""
    g = info.glyph
    n = len(g.outlines)
    model = 24.0
    p.box(x, 0, model)
    p.glyph(g, x, 0, model)
    tx = x + model + 5
    avail = x + width - tx
    # The line beside the model: reading, gloss, then stroke count and parts, on one baseline.
    lh = 12 * 1.2 * PT
    base = baseline(-0.6, lh, "SS3-Semibold", 12)
    reading_w = pdfmetrics.stringWidth(info.reading, "SS3-Semibold", 12) / mm
    parts = [k for k, label in enumerate(g.components) if label and any(m == k for m in g.memberships)]
    count = f"{n} strokes"
    dot = " · "
    meta_w = pdfmetrics.stringWidth(dot + count, "SS3", 8.5) / mm
    em = 8.5 * PT
    if len(parts) > 1:
        meta_w += pdfmetrics.stringWidth(dot, "SS3", 8.5) / mm
        for j, k in enumerate(parts):
            idx = [i for i, m in enumerate(g.memberships) if m == k]
            pts = [pt for i in idx for pt in g.medians[i]]
            if pts:
                pw = max(pt[0] for pt in pts) - min(pt[0] for pt in pts) + 92
                ph = max(pt[1] for pt in pts) - min(pt[1] for pt in pts) + 92
                meta_w += 1.22 * em * pw / max(pw, ph)
            if j:
                meta_w += 0.72 * em + pdfmetrics.stringWidth("+", "SS3", 8.5) / mm
    cx = tx + p.text(tx, base, info.reading, "SS3-Semibold", 12, s.tones.get(info.tone, FAINT)) + 2.0
    gloss_w = avail - reading_w - 2.0 - meta_w - 0.5
    if info.gloss and gloss_w > 4:
        cx += p.text(cx, base, p.fit(info.gloss, "SS3", 8.5, gloss_w), "SS3", 8.5, MUTED)
    cx += p.text(cx, base, dot + count, "SS3", 8.5, FAINT)
    if len(parts) > 1:
        cx += p.text(cx, base, dot, "SS3", 8.5, FAINT)
        for j, k in enumerate(parts):
            if j:
                cx += 0.42 * em
                cx += p.text(cx, base, "+", "SS3", 8.5, FAINT)
                cx += 0.3 * em
            cx += p.part(g, k, cx, base, 8.5)
    # The strip: each step shows the strokes so far, the new one in ink with its start and direction.
    step, per_line, lines = strip_geometry(n, avail)
    sy = 7.6
    for k in range(n):
        line, col = divmod(k, per_line)
        bx, by = tx + col * (step + 1.0), sy + line * (step + 3.4)
        p.box(bx, by, step, mi=False)
        p.glyph(g, bx, by, step, upto=k)
        p.text(bx + 0.6, by + step + 2.5, str(k + 1), "SS3", 2.3 / PT, FAINT)
    y = max(model, sy + lines * (step + 3.4) - 1.0) + 4.0
    fades = [1, 1, 1, .7, .45, .22, 0, 0, 0, 0]
    for row in [[1] * COLS, fades, [1] + [0] * (COLS - 1)] + [[0] * COLS] * extra:
        for col, op in enumerate(row):
            p.box(x + col * CELL, y, CELL)
            if op:
                p.glyph(g, x + col * CELL, y, CELL, fill=TRACE, opacity=op)
        y += CELL
    return y


def draw_word(p: Painter, s: Sheet, x, rows) -> float:
    """The whole word in groups: traced, then one model per row, then from memory."""
    n = len(s.word)
    groups, c = [], 0
    while c + n <= COLS:
        groups.append(c)
        c += n + 1
    full, first, blank = [True] * len(groups), [True] + [False] * (len(groups) - 1), [False] * len(groups)
    pattern = [first] if rows == 1 else [full, first] + [blank] * (rows - 2)
    p.text(x, baseline(0, 8.5 * 1.2 * PT, "SS3-Semibold", 8.5), "The whole word", "SS3-Semibold", 8.5, MUTED)
    glyphs = [p.strokes.get(ch) for ch in s.word]
    y = 5.0
    for row in pattern:
        for gi, start in enumerate(groups):
            for i, g in enumerate(glyphs):
                cx = x + (start + i) * CELL
                p.box(cx, y, CELL)
                if row[gi] and g is not None:
                    p.glyph(g, cx, y, CELL, fill=TRACE)
        y += CELL + 2.0
    return y - 2.0


def draw_footer(p: Painter, s: Sheet, x, w, page: int, pages: int) -> None:
    c = p.c
    fy = p.H - BOTTOM - QR
    c.setStrokeColor(_hex(INK))
    c.setLineWidth(0.3 * mm)
    c.line(p.X(x), p.Y(fy - 3.4), p.X(x + w), p.Y(fy - 3.4))
    draw_qr(p, s.url, x + w - QR, fy, QR)
    draw_logo(p, x, fy + (QR - 9) / 2, 9)
    name_h = 10 * 1.15 * PT + 0.4 + 7 * 1.15 * PT
    top = fy + (QR - name_h) / 2
    p.text(x + 11.4, baseline(top, 10 * 1.15 * PT, "SS3-Bold", 10), "Shenzhen Dictionary", "SS3-Bold", 10, INK)
    where = f"{s.word} {s.reading}" + (f" · page {page} of {pages}" if pages > 1 else "")
    p.text(x + 11.4, baseline(top + 10 * 1.15 * PT + 0.4, 7 * 1.15 * PT, "SS3", 7), f"Stroke order practice · {where}", "SS3", 7, MUTED)
    right = x + w - QR - 2.5
    cap_h = 7.5 * 1.25 * PT + 6.5 * 1.25 * PT
    top = fy + (QR - cap_h) / 2
    line1, line2 = "Watch it written", f"Scan to open {s.word} in Shenzhen Dictionary"
    p.text(right - p.runs_width(line1, "SS3-Semibold", 7.5), baseline(top, 7.5 * 1.25 * PT, "SS3-Semibold", 7.5), line1, "SS3-Semibold", 7.5, INK)
    p.text(right - p.runs_width(line2, "SS3", 6.5), baseline(top + 7.5 * 1.25 * PT, 6.5 * 1.25 * PT, "SS3", 6.5), line2, "SS3", 6.5, FAINT)


# ---------------------------------------------------------------- the PDF


def render(s: Sheet, strokes: StrokeArchive, paper: str = "a4") -> bytes:
    W, H = PAPERS[paper]
    out = io.BytesIO()
    c = pdfcanvas.Canvas(out, pagesize=(W * mm, H * mm), pageCompression=1, invariant=1)
    c.setTitle(f"{s.word} · stroke order practice · Shenzhen Dictionary")
    c.setAuthor("Shenzhen Dictionary")
    c.setSubject(f"Stroke order practice sheet for {s.word} ({s.reading})")
    c.setCreator("szdict.com")
    p = Painter(c, H, strokes)
    grid_w = COLS * CELL
    x = (W - grid_w) / 2
    bottom = H - TOP - BOTTOM - QR - 7.0              # content height above the footer
    heights = [char_height(len(ch.glyph.outlines), x + grid_w - (x + 29.0)) for ch in s.chars]
    head_h = 26.0
    layout = plan(heights, len(s.word), bottom - head_h, bottom)
    for n, (page, extra, rows) in enumerate(layout):
        c.setFillColor(_hex("#FFFFFF"))       # an explicit page, for viewers that show transparency
        c.rect(0, 0, W * mm, H * mm, stroke=0, fill=1)
        p.dy = TOP
        y = 0.0
        if n == 0:
            y = draw_header(p, s, x, grid_w)
        for j, i in enumerate(page):
            p.dy = TOP + y
            y += draw_char(p, s, s.chars[i], x, grid_w, extra[j]) + GAP
        if rows:
            p.dy = TOP + y
            draw_word(p, s, x, rows)
        p.dy = 0.0
        draw_footer(p, s, x, grid_w, n + 1, len(layout))
        c.showPage()
    c.save()
    return out.getvalue()


# ---------------------------------------------------------------- the service's side


def sheets_folder() -> Path:
    """Where the sheets are kept: the unit's CacheDirectory, else a temporary folder on disk. On the host
    /tmp is held in memory and counts towards the service's MemoryMax, so there it is /var/tmp."""
    base = os.environ.get("CACHE_DIRECTORY")
    if base:
        return Path(base.split(":")[0]) / "practice"
    temp = "/var/tmp" if sys.platform == "linux" else tempfile.gettempdir()
    return Path(temp) / "szdict-pages" / "practice"


class PracticeSheets:
    """Sheets for one release, kept on disk by word, script, paper, dataset version and [VERSION]."""

    MAX_FILES = 20_000

    def __init__(self, release: Path, generate, datasets: dict):
        self.release, self.generate, self.datasets = release, generate, datasets
        self.strokes = StrokeArchive(release / "strokes")
        self.cache = sheets_folder()
        self.cache.mkdir(parents=True, exist_ok=True)
        self._writes = 0
        self._lock = threading.Lock()

    def pdf(self, mode: str, script: str, head: str, slug: str, paper: str) -> bytes | None:
        import hashlib
        ds = self.datasets[mode]
        key = "\n".join([VERSION, ds.version, mode, script, head, slug, paper])
        file = self.cache / (hashlib.sha256(key.encode("utf-8")).hexdigest()[:32] + ".pdf")
        try:
            return file.read_bytes()
        except FileNotFoundError:
            pass
        ensure_fonts(self.release, self.cache)
        sheet = build_sheet(ds, self.generate, self.strokes, script, head, slug)
        if sheet is None:
            return None
        data = render(sheet, self.strokes, paper)
        tmp = file.with_suffix(f".{threading.get_ident()}.tmp")
        tmp.write_bytes(data)
        os.replace(tmp, file)
        self._prune()
        return data

    def _prune(self) -> None:
        with self._lock:
            self._writes += 1
            if self._writes % 500:
                return
        files = sorted(self.cache.glob("*.pdf"), key=lambda f: f.stat().st_mtime)
        for f in files[:max(len(files) - self.MAX_FILES, 0)]:
            f.unlink(missing_ok=True)
