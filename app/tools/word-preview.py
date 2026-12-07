"""Serve word link metadata and images using the active web release's SQLite files."""
from __future__ import annotations

import argparse
from contextlib import closing
from dataclasses import dataclass
from functools import lru_cache
from html import escape
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from io import BytesIO
import json
from pathlib import Path
import re
import sqlite3
import sys
import unicodedata
from urllib.parse import urlsplit

from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "pipeline"))
from szdict.enc import body_dict, unzjson
from szdict.roman import parse_pinyin

SITE = "https://szdict.com"
CARD_SIZE = (1200, 630)
MODES = {"zh": "mandarin", "yue": "cantonese"}
WORD_PATH = re.compile(r"/(zh|yue)/word/([0-9a-f]{16})/?")
IMAGE_PATH = re.compile(r"/share/word/(zh|yue)/([0-9a-f]{16})\.png")
OG_TAG = re.compile(r'(?m)^[ \t]*<meta property="og:[^\n]*>\n')


@dataclass(frozen=True)
class Word:
    headword: str
    reading: str
    tones: tuple[int | None, ...]  # one per syllable of the canonical reading; None for an untoned token
    definition: str
    more: int  # senses after the first, shown as a +N badge like the app's cards (SRCH-094)
    levels: tuple[int, ...]

    @property
    def hsk(self) -> str:
        return "HSK " + ", ".join(level_label(level) for level in self.levels) if self.levels else ""


def level_label(level: int) -> str:
    return "7–9" if level == 7 else str(level)


def shorten(text: str, limit: int) -> str:
    if len(text) <= limit:
        return text
    prefix = text[: limit - 1]
    boundary = prefix.rfind(" ")
    return (prefix[:boundary] if boundary > limit // 2 else prefix).rstrip() + "…"


def lookup(release: Path, mode: str, key: str) -> Word | None:
    database = release / "data" / f"{MODES[mode]}.db"
    with closing(sqlite3.connect(database.as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        row = db.execute(
            "SELECT simp, trad, reading_display, reading_canonical, hsk, hsk_via, body "
            "FROM entry WHERE natural_key = ?", (bytes.fromhex(key),)
        ).fetchone()
        if row is None:
            return None
        simplified, traditional, display, canonical, direct, inherited, payload = row
        dictionary = body_dict(db)
        body = unzjson(payload, dictionary)
        redirect = body.get("redirect")
        senses = body["senses"]
        if not senses and redirect and redirect["resolved"]:
            target = db.execute("SELECT body FROM entry WHERE id = ?", (redirect["target"],)).fetchone()
            if target is not None:
                senses = unzjson(target[0], dictionary)["senses"]

    glosses = [sense["t"] for sense in senses if sense["t"].strip()]
    gloss = glosses[0] if glosses else ""
    if not gloss and redirect:
        gloss = redirect["text"]
    if display is None:
        display = parse_pinyin(canonical)[0] if mode == "zh" else canonical
    levels = sorted({item["l"] for source in (direct, inherited) for item in json.loads(source or "[]")})
    tones = tuple(int(token[-1]) if token[-1:].isdigit() else None for token in (canonical or "").split())
    return Word(
        simplified if mode == "zh" else traditional,
        " ".join(display.split()),
        tones,
        shorten(" ".join(gloss.split()), 150),
        max(0, len(glosses) - 1),
        tuple(levels),
    )


def word_page(shell: str, mode: str, key: str, word: Word | None) -> bytes:
    # Replace the generic card in the served HTML. The browser still loads the same app at this URL.
    shell = OG_TAG.sub("", shell)
    if word is None:
        return shell.encode()
    canonical = f"{SITE}/{mode}/word/{key}"
    title = " · ".join(filter(None, (word.headword, word.reading)))
    description = " · ".join(filter(None, (word.hsk, word.definition))) or f"{MODES[mode].title()} dictionary entry"
    tags = {
        "type": "website",
        "title": shorten(title, 96),
        "description": shorten(description, 82),
        "url": canonical,
        "image": f"{SITE}/share/word/{mode}/{key}.png",
        "image:type": "image/png",
        "image:width": str(CARD_SIZE[0]),
        "image:height": str(CARD_SIZE[1]),
        "image:alt": " · ".join(filter(None, (title, word.definition, word.hsk))),
    }
    metadata = "".join(f'    <meta property="og:{key}" content="{escape(value)}">\n' for key, value in tags.items())
    metadata += f'    <link rel="canonical" href="{escape(canonical)}">\n'
    return shell.replace("</head>", metadata + "</head>", 1).encode()


# The app's light palette (DictionaryPalette.kt): paper, ink, one seal-red accent, tone and HSK colours.
PAPER, INK, MUTED, BORDER, ACCENT = "#FAF7F1", "#221F1A", "#6F695E", "#DDD6C8", "#A53A2B"
WATERMARK = "#F3EAE4"
TONES = {
    "zh": ["#B3382C", "#B07514", "#33803F", "#2B5F9E", "#8A857C"],
    "yue": ["#B3382C", "#B07514", "#33803F", "#2B5F9E", "#7A5A24", "#5A6478"],
}
HSK_COLORS = ["#33803F", "#1F7F74", "#2B5F9E", "#5D4D9C", "#9C3F74", "#B3382C", "#7A5A24"]
LEFT, RIGHT = 88, 1112
WIDTH = RIGHT - LEFT


@dataclass(frozen=True)
class Fonts:
    cjk: str
    cjk_index: int
    cjk_bold: str
    cjk_bold_index: int
    regular: str
    medium: str
    bold: str

    def cjk_face(self, size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
        if bold:
            return ImageFont.truetype(self.cjk_bold, size, index=self.cjk_bold_index)
        return ImageFont.truetype(self.cjk, size, index=self.cjk_index)


def wide(char: str) -> bool:
    return unicodedata.east_asian_width(char) in "WF"


def runs(text: str):
    """Split text into runs of Latin and CJK script, which are set in different faces."""
    run, run_wide = "", False
    for char in text:
        if run and wide(char) != run_wide:
            yield run, run_wide
            run = ""
        run, run_wide = run + char, wide(char)
    if run:
        yield run, run_wide


def mixed_length(text: str, latin: ImageFont.FreeTypeFont, cjk: ImageFont.FreeTypeFont) -> float:
    return sum((cjk if is_wide else latin).getlength(run) for run, is_wide in runs(text))


def draw_mixed(draw: ImageDraw.ImageDraw, x: float, baseline: float, text: str,
               latin: ImageFont.FreeTypeFont, cjk: ImageFont.FreeTypeFont, fill: str) -> None:
    for run, is_wide in runs(text):
        face = cjk if is_wide else latin
        draw.text((x, baseline), run, font=face, anchor="ls", fill=fill)
        x += face.getlength(run)


def wrap(text: str, latin: ImageFont.FreeTypeFont, cjk: ImageFont.FreeTypeFont, width: float, max_lines: int) -> list[str]:
    """Break at spaces (or between CJK characters), ending the last line with an ellipsis when cut."""
    tokens = re.findall(r"\S+\s*|\s+", text)
    tokens = [piece for token in tokens for piece in (list(token) if any(map(wide, token)) else [token])]
    lines, line = [], ""
    for i, token in enumerate(tokens):
        if line and mixed_length(line + token.rstrip(), latin, cjk) > width:
            lines.append(line.rstrip())
            line = ""
            if len(lines) == max_lines:
                last = lines[-1]
                while last and mixed_length(last + "…", latin, cjk) > width:
                    last = last[:-1]
                lines[-1] = last.rstrip(" ,;") + "…"
                return lines
        line += token
    if line.strip():
        lines.append(line.rstrip())
    return lines


def tone_colours(word: Word, mode: str, count: int) -> list[str]:
    """One colour per character or syllable, when they pair up one to one with the reading's tones."""
    palette = TONES[mode]
    if len(word.tones) != count:
        return [INK] * count
    return [palette[min(tone, len(palette)) - 1] if tone else INK for tone in word.tones]


@lru_cache(maxsize=256)
def card(word: Word, mode: str, fonts: Fonts) -> bytes:
    # Drawn at twice the size and scaled down, for smooth outlines in every face.
    k = 2
    image = Image.new("RGB", (CARD_SIZE[0] * k, CARD_SIZE[1] * k), PAPER)
    draw = ImageDraw.Draw(image)

    def face(path: str, size: float) -> ImageFont.FreeTypeFont:
        return ImageFont.truetype(path, round(size * k))

    # The headword's first character, very large and faint, bleeding off the right edge (as on the home card).
    first = next((char for char in word.headword if wide(char)), None)
    if first:
        mark = fonts.cjk_face(round(700 * k), bold=True)
        draw.text((1236 * k, 315 * k), first, font=mark, anchor="rm", fill=WATERMARK)

    # The app's name, with the dictionary the word comes from.
    x = LEFT
    name = face(fonts.bold, 30)
    draw.text((x * k, 94 * k), "Shenzhen Dictionary", font=name, anchor="ls", fill=INK)
    x += name.getlength("Shenzhen Dictionary") / k + 8
    draw.text((x * k, 94 * k), "· " + MODES[mode].title(), font=face(fonts.medium, 30), anchor="ls", fill=MUTED)

    # The headword, each character in its syllable's tone colour, as big as the line allows.
    characters = list(word.headword)
    size = 176
    head = fonts.cjk_face(size * k, bold=True)
    if head.getlength(word.headword) > WIDTH * k:
        size = max(72, int(size * WIDTH * k / head.getlength(word.headword)))
        head = fonts.cjk_face(size * k, bold=True)
    latin = face(fonts.regular, 36), fonts.cjk_face(round(34 * k))
    lines = wrap(word.definition, *latin, WIDTH * k, 2 if size > 120 else 3)
    more = f"+{word.more}" if word.more else ""
    badge = face(fonts.bold, 30)
    if more and lines:
        # The badge follows the last line, which gives up words (and gains an ellipsis) to make room for it.
        room = WIDTH * k - badge.getlength(more) - 12 * k
        last = lines[-1]
        if mixed_length(last, *latin) > room:
            while last and mixed_length(last + "…", *latin) > room:
                last = last[:-1]
            last = last.rstrip(" ,;") + "…"
        lines[-1] = last
    # Centre the word between the name and the footer.
    block = size * .86 + 76 + 58 + 50 * (len(lines) - 1) + 12
    baseline = 130 + max(0, (380 - block) / 2) + size * .86
    x = LEFT * k
    letters = face(fonts.bold, size * .72)
    for char, colour in zip(characters, tone_colours(word, mode, len(characters))):
        glyph = head if wide(char) else letters
        if x + glyph.getlength(char) > RIGHT * k:
            break
        draw.text((x, baseline * k), char, font=glyph, anchor="ls", fill=colour)
        x += glyph.getlength(char)

    # The reading, each syllable in its tone colour.
    baseline += 76
    reading = face(fonts.medium, 50)
    syllables = word.reading.split()
    x = LEFT * k
    for syllable, colour in zip(syllables, tone_colours(word, mode, len(syllables))):
        draw.text((x, baseline * k), syllable, font=reading, anchor="ls", fill=colour)
        x += reading.getlength(syllable + " ")

    # The first sense, up to two lines (three under a long headword).
    baseline += 8
    for line in lines:
        baseline += 50
        draw_mixed(draw, LEFT * k, baseline * k, line, *latin, INK)
    if more and lines:
        x = LEFT * k + mixed_length(lines[-1], *latin) + 12 * k
        draw.text((x, baseline * k), more, font=badge, anchor="ls", fill=ACCENT)

    # Footer: the HSK pills, outlined in their level colours like the app's badges, and the site.
    footer = 556
    pill = face(fonts.bold, 26)
    x = LEFT
    for level in word.levels:
        label = "HSK " + level_label(level)
        colour = HSK_COLORS[min(level, len(HSK_COLORS)) - 1]
        width = pill.getlength(label) / k + 40
        draw.rounded_rectangle((x * k, (footer - 24) * k, (x + width) * k, (footer + 24) * k),
                               radius=24 * k, outline=colour, width=3 * k)
        draw.text(((x + width / 2) * k, footer * k), label, font=pill, anchor="mm", fill=colour)
        x += width + 12
    draw.text((RIGHT * k, footer * k), "szdict.com", font=face(fonts.bold, 30), anchor="rm", fill=ACCENT)

    output = BytesIO()
    image.resize(CARD_SIZE, Image.LANCZOS).save(output, "PNG", optimize=True)
    return output.getvalue()


def handler_for(root: Path, fonts: dict[str, Fonts]):
    class PreviewHandler(BaseHTTPRequestHandler):
        def do_GET(self):
            self.serve()

        def do_HEAD(self):
            self.serve()

        def serve(self):
            path = urlsplit(self.path).path
            page, image = WORD_PATH.fullmatch(path), IMAGE_PATH.fullmatch(path)
            route = page or image
            if route is None:
                self.respond(404, "text/plain", b"Not found\n")
                return
            mode, key = route.groups()
            try:
                release = root.resolve(strict=True)
                word = lookup(release, mode, key)
                if page:
                    shell = (release / "index.html").read_text(encoding="utf-8")
                    response = (200 if word else 404, "text/html; charset=utf-8", word_page(shell, mode, key, word))
                elif word:
                    response = (200, "image/png", card(word, mode, fonts[mode]), "public, max-age=3600")
                else:
                    response = (404, "text/plain", b"Not found\n")
            except (OSError, sqlite3.Error, ValueError) as error:
                print(f"Word preview failed: {error}", file=sys.stderr)
                response = (503, "text/plain", b"Word preview temporarily unavailable\n")
            self.respond(*response)

        def respond(self, status: int, content_type: str, data: bytes, cache: str = "no-cache"):
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", cache)
            if content_type.startswith("text/html"):
                self.send_header("X-Robots-Tag", "noindex")
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(data)

        def log_message(self, *_args):
            pass

    return PreviewHandler


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path, help="Web distribution directory or live release symlink")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--cjk-font", default="/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc")
    parser.add_argument("--cjk-bold-font", default="/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc")
    parser.add_argument("--zh-font-index", type=int, default=2, help="Simplified Chinese face in the font collections")
    parser.add_argument("--yue-font-index", type=int, default=4, help="Hong Kong Chinese face in the font collections")
    parser.add_argument("--bold-font-index", type=int, default=None,
                        help="Face in the bold collection, when it is not the same as the regular one's")
    args = parser.parse_args()
    latin = Path(__file__).resolve().parents[1] / "composeApp/src/commonMain/composeResources/font"

    def fonts(index: int) -> Fonts:
        return Fonts(
            args.cjk_font, index, args.cjk_bold_font, index if args.bold_font_index is None else args.bold_font_index,
            str(latin / "source_sans_3_regular.otf"), str(latin / "source_sans_3_medium.otf"),
            str(latin / "source_sans_3_bold.otf"),
        )

    faces = {"zh": fonts(args.zh_font_index), "yue": fonts(args.yue_font_index)}
    for face in faces.values():
        face.cjk_face(27), face.cjk_face(27, bold=True)
        for path in (face.regular, face.medium, face.bold):
            ImageFont.truetype(path, 27)
    with ThreadingHTTPServer(("127.0.0.1", args.port), handler_for(args.root, faces)) as server:
        server.serve_forever()


if __name__ == "__main__":
    main()
