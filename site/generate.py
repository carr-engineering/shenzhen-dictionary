"""szdict.com's indexable HTML pages (GLB-113, ARCH-146), made from the release datasets.

The pages are what a visitor, or a search engine, sees before the Compose app has loaded. They are
plain HTML and CSS with one script (assets/site.js), sharing colours with the app but no code, on
purpose. The script stores the dataset with the app's own store worker and hands over to the app
when the visitor asks for something only the app does.

Two kinds of page, from the same templates:
  - a handful of fixed pages (home pages, HSK lists, Reading, OCR, credits), written by CI into the
    release's `pages/` folder along with the sitemaps:
        python3 site/generate.py --data <dist>/data --out <dist>/pages
  - one page per word and script (about 580,000), never written to disk: site/server.py renders
    them on request from the release's datasets, with this module (app/README.md, "Static pages").
"""
from __future__ import annotations

import argparse
import bisect
from dataclasses import dataclass
from datetime import date, timedelta
import gzip
import hashlib
import heapq
from html import escape
import json
import os
from pathlib import Path
import re
import shutil
import sqlite3
import threading
import sys
import time

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
# In a checkout the helpers are in pipeline/; in a release's pages/_renderer/ they sit beside this file.
sys.path.insert(0, str(HERE if (HERE / "szdict").is_dir() else ROOT / "pipeline"))
from szdict.enc import body_dict, unzjson  # noqa: E402
from szdict.roman import parse_pinyin  # noqa: E402

SITE = "https://szdict.com"
PLAY_URL = "https://play.google.com/store/apps/details?id=engineering.carr.szdict"
# The App Store id of com.szdict.app (the number in apps.apple.com/app/id…). While it is empty,
# iOS visitors get no store banner and the App Store button is left out.
APP_STORE_ID = "6843625638"
APP_STORE_URL = f"https://apps.apple.com/app/id{APP_STORE_ID}" if APP_STORE_ID else ""
EXAMPLES_PHONE, EXAMPLES_WIDE = 5, 6
COPYRIGHT_YEAR = 2026
WOTD_DAYS = 40          # Word of the Day picks embedded in a home page, from the day before the build
SITEMAP_LIMIT = 50_000
ATTRIBUTION = ROOT / "app/composeApp/src/commonMain/kotlin/com/szdict/app/feature/settings/AttributionCatalog.kt"
# Served by the release itself (the app's distribution), shared with the app's cache.
APP_ICON = "/icons/icon-192.png"
FONT_DIR = "/composeResources/com.szdict.app.resources/font"
AUDIO_ROOT = "/data/packs/audio"

READING_SAMPLE = "我每天晚上用电脑学习中文，因为我想去中国工作。"
OCR_SAMPLE = [("出口", "Exit sign"), ("禁止吸烟", "No smoking"), ("小心地滑", "Wet floor")]

STRUCTURE = {
    "⿰": "left to right", "⿱": "top to bottom", "⿲": "left, middle, right", "⿳": "top, middle, bottom",
    "⿴": "surrounding", "⿵": "surrounding from above", "⿶": "surrounding from below",
    "⿷": "surrounding from the left", "⿸": "surrounding from the upper left",
    "⿹": "surrounding from the upper right", "⿺": "surrounding from the lower left", "⿻": "overlaid",
}
POSITIONS = {
    "⿰": ["left", "right"], "⿱": ["top", "bottom"], "⿲": ["left", "middle", "right"],
    "⿳": ["top", "middle", "bottom"], "⿴": ["outer", "inner"], "⿵": ["outer", "inner"],
    "⿶": ["outer", "inner"], "⿷": ["outer", "inner"], "⿸": ["outer", "inner"],
    "⿹": ["outer", "inner"], "⿺": ["outer", "inner"],
}
IDS_ARITY = {op: (3 if op in "⿲⿳" else 2) for op in "⿰⿱⿲⿳⿴⿵⿶⿷⿸⿹⿺⿻"}
# HSK part-of-speech filters on the level pages: the dataset's tokens (hsk_pos_label) grouped.
POS_FILTERS = [("n", "Noun", {"名"}), ("v", "Verb", {"动"}), ("a", "Adjective", {"形"}),
               ("d", "Adverb", {"副"}), ("m", "Measure word", {"量", "数量"})]
HSK_LEVELS = [1, 2, 3, 4, 5, 6, 7]


def h(text) -> str:
    return escape(str(text), quote=True)


def is_han(ch: str) -> bool:
    cp = ord(ch)
    return 0x3400 <= cp <= 0x9FFF or 0x20000 <= cp <= 0x3134F or 0xF900 <= cp <= 0xFAFF


def hsk_level_label(level: int) -> str:
    return "HSK 7–9" if level == 7 else f"HSK {level}"


def hsk_short(level: int) -> str:
    return "7–9" if level == 7 else str(level)


def first_sense(gloss: str) -> str:
    """The first sense of a gloss ("to help; to assist" → "to help"), whole, never cut mid-word."""
    return gloss.split(";")[0].strip()


def short(text: str, limit: int) -> str:
    if len(text) <= limit:
        return text
    cut = text[:limit - 1]
    space = cut.rfind(" ")
    return (cut[:space] if space > limit // 2 else cut).rstrip(" ,;") + "…"


def reading_slug(canonical: str) -> str:
    """The reading as a URL segment, exactly as Routes.readingSlug (GLB-110): dian4-nao3, nv3-ren2, Wang2, _."""
    syllables = []
    for token in canonical.split():
        plain = token.replace("u:", "v").replace("U:", "V").replace("ü", "v").replace("Ü", "V")
        plain = "".join(c for c in plain if c.isascii() and c.isalnum())
        if plain:
            syllables.append(plain)
    return "-".join(syllables) or "_"


def href_segment(text: str) -> str:
    """A path segment for href attributes: Hanzi stay readable, URL-unsafe ASCII is escaped."""
    from urllib.parse import quote
    return "".join(c if ord(c) > 127 or c.isalnum() or c in "-._~" else quote(c, safe="") for c in text)


def word_url(mode: str, script: str, head: str, slug: str) -> str:
    """/{mode}-{script}/word/{headword}/{reading}: a word is its headword in one script plus its reading."""
    return f"/{mode}-{script}/word/{href_segment(head)}/{href_segment(slug)}"


def absolute(url: str) -> str:
    """The URL fully percent-encoded, for canonical links, Open Graph and sitemaps."""
    from urllib.parse import quote
    return SITE + quote(url, safe="/-._~")


def toneless(text: str) -> str:
    """Pinyin without tone marks or spaces, for the HSK filters: nǐ hǎo → nihao."""
    import unicodedata
    plain = unicodedata.normalize("NFD", text)
    return "".join(c for c in plain if c.isascii() and c.isalnum()).lower().replace("u:", "v")


# ---------------------------------------------------------------------------------------------
# Word of the Day: the app's pick (DailyPick.kt, SET-063), so the page and the app agree each day.

MASK64 = (1 << 64) - 1
GOLDEN = 0x9E3779B97F4A7C15
ALL_LEVELS = 0x7F


def splitmix64(x: int) -> int:
    z = (x + GOLDEN) & MASK64
    z = ((z ^ (z >> 30)) * 0xBF58476D1CE4E5B9) & MASK64
    z = ((z ^ (z >> 27)) * 0x94D049BB133111EB) & MASK64
    return z ^ (z >> 31)


def _deck(cycle: int, level_mask: int, n: int, interval: int = 24) -> list[int]:
    order = list(range(n))
    seed = (cycle & MASK64) ^ ((level_mask & 0x7F) << 32) ^ ((interval & 0xFF) << 40)
    k = 0
    for i in range(n - 1, 0, -1):
        j = splitmix64((seed + k * GOLDEN) & MASK64) % (i + 1)
        k += 1
        order[i], order[j] = order[j], order[i]
    return order


def daily_index(slot: int, level_mask: int, n: int) -> int:
    if n <= 0:
        return -1
    if n == 1:
        return 0
    if n == 2:
        return slot % 2
    cycle, position = slot // n, slot % n
    deck = _deck(cycle, level_mask, n)
    if position <= 1 and deck[0] == _deck(cycle - 1, level_mask, n)[n - 1]:
        return deck[1 - position]
    return deck[position]


# ---------------------------------------------------------------------------------------------
# Data: each dataset is read into memory once, with the indexes the pages need.


@dataclass(frozen=True)
class Mode:
    code: str            # route segment
    name: str            # "Mandarin"
    dataset: str         # database file stem
    sentences: str       # sentence pack
    primary: str         # "simp" or "trad"
    lang: str            # BCP 47 tag of the headwords
    reading_name: str    # "Pinyin"


MODES = {
    "zh": Mode("zh", "Mandarin", "mandarin", "sentences.db", "simp", "zh-Hans", "Pinyin"),
    "yue": Mode("yue", "Cantonese", "cantonese", "sentences-yue.db", "trad", "zh-Hant-HK", "Jyutping"),
}


SCRIPTS = ("hans", "hant")
SCRIPT_LANG = {"hans": "zh-Hans", "hant": "zh-Hant"}
SCRIPT_NAME = {"hans": "Simplified", "hant": "Traditional"}


def other_script(script: str) -> str:
    return "hant" if script == "hans" else "hans"


class Entry:
    __slots__ = ("mode", "id", "trad", "simp", "display", "canonical", "key", "hsk", "freq", "audio",
                 "gloss", "raw", "slug")

    def __init__(self, mode, id_, trad, simp, display, canonical, key, hsk, freq, audio, gloss, raw):
        self.mode, self.id, self.trad, self.simp = mode, id_, trad, simp
        self.display, self.canonical, self.key, self.hsk = display, canonical, key, hsk
        self.freq, self.audio, self.gloss, self.raw = freq, audio, gloss, raw
        self.slug = reading_slug(canonical)

    @property
    def script(self) -> str:
        """The mode's own script: Simplified for Mandarin, Traditional for Cantonese (PROD-044)."""
        return "hans" if self.mode.primary == "simp" else "hant"

    def form(self, script: str) -> str:
        return self.simp if script == "hans" else self.trad

    @property
    def head(self) -> str:
        return self.form(self.script)

    @property
    def other(self) -> str:
        return self.form(other_script(self.script))

    def url_in(self, script: str) -> str:
        return word_url(self.mode.code, script, self.form(script), self.slug)

    @property
    def url(self) -> str:
        return self.url_in(self.script)

    @property
    def tones(self) -> list[str]:
        """One CSS class per syllable of the canonical reading."""
        out = []
        for token in self.canonical.split():
            tone = token[-1] if token[-1:].isdigit() else ""
            if self.mode.code == "zh":
                out.append("tn" if tone in ("5", "") else f"t{tone}")
            else:
                out.append(f"t{tone}" if tone else "tn")
        return out


def _senses(body: dict) -> list[dict]:
    return [s for s in body.get("senses", []) if s.get("t", "").strip()]


def _gloss(body: dict) -> str:
    senses = _senses(body)
    if senses:
        return senses[0]["t"]
    redirect = body.get("redirect")
    return redirect["text"] if redirect else ""


def varints(blob: bytes) -> list[int]:
    out, n, shift = [], 0, 0
    for b in blob:
        n |= (b & 0x7F) << shift
        shift += 7
        if not b & 0x80:
            out.append(n)
            n, shift = 0, 0
    return out


def _connect(path: Path) -> sqlite3.Connection:
    # A release's files never change once uploaded: no locks, no journal files next to them.
    return sqlite3.connect(path.resolve().as_uri() + "?mode=ro&immutable=1", uri=True, check_same_thread=False)


class AudioCatalog:
    """The recorded clips of a word, chosen as the app's AudioPlanner does (MED-003…MED-007)."""

    def __init__(self, path: Path, mode: Mode):
        section = {}
        if path.is_file():
            section = json.loads(path.read_text(encoding="utf-8")).get(mode.dataset, {})
        self.ext = section.get("ext", "ogg")
        self.syl_dir, self.word_dir = section.get("syllables"), section.get("words")
        self.syllables = frozenset(section.get("syllable_keys", ()))
        self.words = frozenset(section.get("word_keys", ()))

    def clips(self, e: "Entry") -> list[str]:
        """The URLs to play one after another; empty when the word has no recording."""
        if not self.syl_dir:
            return []
        keys = []
        for syl in e.canonical.split():
            k = syl.lower().replace("u:", "v").replace("ü", "v")
            keys.append(k if re.fullmatch(r"[a-z]+[1-6]", k) else "")
        if not keys:
            return []
        syl, gaps = [], False
        for k in keys:
            if k in self.syllables:
                syl.append(k)
            elif k.endswith("5") and k[:-1] + "1" in self.syllables:   # MED-007 neutral-tone fallback
                syl.append(k[:-1] + "1")
            else:
                gaps = True
        word_key = e.audio or ("_".join(keys) if all(keys) else None)
        word = [f"{AUDIO_ROOT}/{self.word_dir}/{word_key}.{self.ext}"] if self.word_dir and word_key in self.words else None
        syl_urls = [f"{AUDIO_ROOT}/{self.syl_dir}/{k}.{self.ext}" for k in syl]
        if len(e.simp) > 1:
            return word or ([] if gaps else syl_urls)
        return syl_urls if not gaps and syl_urls else (word or [])


class Dataset:
    def __init__(self, data: Path, mode: Mode):
        self.mode = mode
        db = _connect(data / f"{mode.dataset}.db")
        self.audio = AudioCatalog(data / "packs" / "audio" / "catalog.json", mode)
        self.zdict = body_dict(db)
        self.meta = dict(db.execute("SELECT key, value FROM meta"))
        self.pos_labels = dict(db.execute("SELECT token, en FROM hsk_pos_label"))
        self.entries: dict[int, Entry] = {}
        rows = db.execute("SELECT id, trad, simp, reading_display, reading_canonical, hex(natural_key), hsk, "
                          "freq_rank, audio_key, body FROM entry")
        for id_, trad, simp, display, canonical, key, hsk, freq, audio, raw in rows:
            if display is None:
                display = parse_pinyin(canonical)[0] if mode.code == "zh" else canonical
            e = Entry(mode, id_, trad, simp, " ".join(display.split()), canonical, key.lower(),
                      json.loads(hsk) if hsk and hsk != "[]" else (), freq, audio, _gloss(unzjson(raw, self.zdict)), None)
            self.entries[id_] = e
        # Per script: the entries of each headword, and for "Starting with" and "Containing" the most
        # frequent glossed entry of each headword, its sorted headwords and per-character postings.
        self.by_form: dict[str, dict[str, list[Entry]]] = {}
        self.best: dict[str, dict[str, Entry]] = {}
        self.heads: dict[str, list[str]] = {}
        self.postings: dict[str, dict[str, list[str]]] = {}
        for script in SCRIPTS:
            by_form: dict[str, list[Entry]] = {}
            for e in self.entries.values():
                by_form.setdefault(e.form(script), []).append(e)
            # A headword's entries: HSK entries first, lowercase readings (not surnames) next, then frequency.
            for items in by_form.values():
                items.sort(key=lambda e: (not e.hsk, e.canonical != e.canonical.lower(), e.freq, e.id))
            best = {}
            for form, items in by_form.items():
                glossed = [e for e in items if e.gloss]
                if glossed:
                    best[form] = min(glossed, key=lambda e: (e.freq, e.id))
            postings: dict[str, list[str]] = {}
            for form in best:
                for ch in set(form):
                    postings.setdefault(ch, []).append(form)
            for items in postings.values():
                items.sort(key=lambda form: (best[form].freq, form))
            self.by_form[script], self.best[script] = by_form, best
            self.heads[script], self.postings[script] = sorted(best), postings

        self.hsk_words: dict[int, list[tuple[str, list[str], int]]] = {level: [] for level in HSK_LEVELS}
        for level, simp, pos, entry_id in db.execute("SELECT level, simp, pos, entry_id FROM hsk_row ORDER BY level, ord"):
            self.hsk_words[level].append((simp, json.loads(pos or "[]"), entry_id))
        extra = db.execute("SELECT json_extract(j.value, '$.l'), r.simp, json_extract(j.value, '$.pos'), r.entry_id "
                           "FROM hsk_row r, json_each(r.extra_levels) j ORDER BY r.ord")
        for level, simp, pos, entry_id in extra:
            self.hsk_words[level].append((simp, json.loads(pos or "[]"), entry_id))
        self.hsk_chars: dict[int, list[tuple[str, int]]] = {level: [] for level in HSK_LEVELS}
        for level, ch, entry_id in db.execute("SELECT level, ch, entry_id FROM hsk_char ORDER BY level, ord"):
            self.hsk_chars[level].append((ch, entry_id))
        self.daily = [i for (i,) in db.execute("SELECT DISTINCT entry_id FROM hsk_row ORDER BY entry_id")]
        self.popular_ids = [i for (i,) in db.execute("SELECT entry_id FROM popular ORDER BY rank LIMIT 12")]
        # Entry bodies stay in the file and are read when a page needs them (a few per page): holding
        # them would double the memory of a server that renders pages on request.
        self._db, self._db_lock = db, threading.Lock()

        sentences = _connect(data / "packs" / mode.sentences)
        # The Mandarin pack stores Simplified first; the Cantonese pack, Traditional.
        self.sentences = {i: (zh, alt or zh, en) for i, zh, alt, en in sentences.execute("SELECT id, zh, zh_alt, en FROM sentence")}
        self.word_sentences = dict(sentences.execute("SELECT word, ids FROM word_sentences"))
        sentences.close()
        decomp = _connect(data / "packs" / "decomposition.db")
        self.decomp = {row[0]: row[1:] for row in decomp.execute("SELECT ch, ids, parts, radical, strokes, name FROM decomp")}
        self.part_of = dict(decomp.execute("SELECT part, chars FROM part_of"))
        self.radical_forms = set(decomp.execute("SELECT form, radical FROM radical_form"))
        decomp.close()
        self._chars: dict[tuple[str, str], Entry | None] = {}

    @property
    def version(self) -> str:
        return self.meta.get("dataset_version", "")

    def by_key(self, key: str) -> Entry | None:
        """The entry of a natural key (16 hex digits), for links of the earlier /{mode}/word/{key} form."""
        with self._db_lock:
            row = self._db.execute("SELECT id FROM entry WHERE natural_key = ?", (bytes.fromhex(key),)).fetchone()
        return self.entries.get(row[0]) if row else None

    def body(self, e: Entry) -> dict:
        with self._db_lock:
            (raw,) = self._db.execute("SELECT body FROM entry WHERE id = ?", (e.id,)).fetchone()
        return unzjson(raw, self.zdict)

    def by_id(self, id_: int) -> Entry | None:
        return self.entries.get(id_)

    def find(self, head: str, reading: str | None = None, script: str | None = None) -> Entry | None:
        items = self.by_form[script or self.default_script].get(head)
        if not items:
            return None
        if reading:
            # Case-insensitive, preferring the exact case: 保安 bao3 an1 (security guard), not Bao3 an1 (Bonan).
            matching = [e for e in items if e.canonical.lower() == reading.lower()]
            matching.sort(key=lambda e: (e.canonical != reading, not e.hsk, e.freq))
            return matching[0] if matching else None
        return items[0]

    @property
    def default_script(self) -> str:
        return "hans" if self.mode.primary == "simp" else "hant"

    def all_for(self, head: str, script: str | None = None) -> list[Entry]:
        return self.by_form[script or self.default_script].get(head, [])

    def char(self, ch: str, script: str | None = None) -> Entry | None:
        key = (ch, script or self.default_script)
        if key not in self._chars:
            self._chars[key] = self.find(ch, script=key[1])
        return self._chars[key]

    def groups(self, script: str) -> dict[tuple[str, str], list[Entry]]:
        """The words of a script: (headword, reading segment) → its entries, in headword order."""
        out: dict[tuple[str, str], list[Entry]] = {}
        for form, items in self.by_form[script].items():
            for e in items:
                out.setdefault((form, e.slug), []).append(e)
        return out

    def starting(self, head: str, limit: int, script: str) -> list[Entry]:
        """Glossed headwords that begin with `head`, most frequent first."""
        heads, best = self.heads[script], self.best[script]
        i = bisect.bisect_left(heads, head)
        found = []
        while i < len(heads) and heads[i].startswith(head):
            if heads[i] != head:
                found.append(best[heads[i]])
            i += 1
        return heapq.nsmallest(limit, found, key=lambda e: (e.freq, e.id))

    def containing(self, head: str, limit: int, script: str) -> list[Entry]:
        """Glossed headwords that contain `head` after their first character, most frequent first."""
        postings, best = self.postings[script], self.best[script]
        lists = [postings.get(ch, []) for ch in set(head)]
        out = []
        for other in min(lists, key=len) if lists else []:
            if other != head and head in other and not other.startswith(head):
                out.append(best[other])
                if len(out) == limit:
                    break
        return out

    def popular(self, limit: int) -> list[Entry]:
        return [e for i in self.popular_ids if (e := self.by_id(i))][:limit]

    def examples(self, e: Entry, script: str) -> list[tuple[str, str]]:
        """Sentences with the word, written in `script` (the pack keeps the mode's own script and the other)."""
        ids = self.word_sentences.get(e.head)
        if not ids:
            return []
        own = script == self.default_script
        return [(s[0] if own else s[1], s[2]) for i in varints(ids) if (s := self.sentences.get(i))]

    def decomposition(self, ch: str):
        return self.decomp.get(ch)

    def appears_in(self, ch: str, script: str) -> list[Entry]:
        chars = self.part_of.get(ch)
        if not chars:
            return []
        return sorted((e for c in chars if (e := self.char(c, script)) and e.gloss), key=lambda e: (e.freq, e.id))

    def hsk_counts(self) -> dict[int, int]:
        return {level: len(rows) for level, rows in self.hsk_words.items() if rows}

    def hsk_char_counts(self) -> dict[int, int]:
        return {level: len(rows) for level, rows in self.hsk_chars.items() if rows}

    def hsk_words_through(self, level: int) -> int:
        """Distinct words of levels 1 to [level]: a word listed at two levels counts once (HSK-041)."""
        return len({entry_id for l in HSK_LEVELS if l <= level for _s, _p, entry_id in self.hsk_words[l]})

    def hsk_chars_through(self, level: int) -> int:
        return len({ch for l in HSK_LEVELS if l <= level for ch, _id in self.hsk_chars[l]})

    def word_of_the_day(self, epoch_day: int) -> Entry | None:
        index = daily_index(epoch_day, ALL_LEVELS, len(self.daily))
        return self.by_id(self.daily[index]) if index >= 0 else None

    def segment(self, text: str) -> list[tuple[str, Entry | None]]:
        """Greedy longest match against headwords: enough for a static illustration of Reading."""
        out, i = [], 0
        while i < len(text):
            for n in range(min(6, len(text) - i), 0, -1):
                piece = text[i:i + n]
                if not is_han(piece[0]):
                    out.append((text[i], None))
                    i += 1
                    break
                e = self.find(piece)
                if e or n == 1:
                    out.append((piece, e))
                    i += n
                    break
        return out


# ---------------------------------------------------------------------------------------------
# Small HTML pieces


def script_json(value) -> str:
    """JSON for a <script> element: `</` written so the element cannot be closed early."""
    return json.dumps(value, ensure_ascii=False).replace("</", "<\\/")


def toned(text: str, tones: list[str], lang: str, cls: str = "") -> str:
    """Headword with each character in its syllable's tone colour, when they pair up one to one."""
    chars = list(text)
    han = [c for c in chars if is_han(c)]
    attr = f' class="{cls}"' if cls else ""
    if len(han) != len(tones):
        return f'<span lang="{lang}"{attr}>{h(text)}</span>'
    it = iter(tones)
    inner = "".join(f'<span class="{next(it)}">{h(c)}</span>' if is_han(c) else h(c) for c in chars)
    return f'<span lang="{lang}"{attr}>{inner}</span>'


def toned_reading(display: str, tones: list[str]) -> str:
    syllables = display.split()
    if len(syllables) != len(tones):
        return h(display)
    return " ".join(f'<span class="{t}">{h(s)}</span>' for s, t in zip(syllables, tones))


def word_card(e: Entry, cls: str = "card word-card", script: str | None = None, dual: bool = False) -> str:
    script = script or e.script
    lang = e.mode.lang if script == e.script else SCRIPT_LANG[script]
    head = dual_form(e, lang) if dual else toned(e.form(script), e.tones, lang)
    return (f'<a class="{cls}" href="{e.url_in(script)}">'
            f'<span class="wc-head">{head}</span>'
            f'<span class="wc-reading">{toned_reading(e.display, e.tones)}</span>'
            f'<span class="wc-gloss">{h(short(e.gloss, 90))}</span></a>')


# Material Symbols (outlined, 24 px; Apache License 2.0, google/material-design-icons), only those the pages use.
ICONS = {
    "search": "M200-200h57l391-391-57-57-391 391v57Zm-80 80v-170l528-527q12-11 26.5-17t30.5-6q16 0 31 6t26 18l55 56q12 11 17.5 26t5.5 30q0 16-5.5 30.5T817-647L290-120H120Zm640-584-56-56 56 56Zm-141 85-28-29 57 57-29-28Z",  # edit
    "find": "M784-120 532-372q-30 24-69 38t-83 14q-109 0-184.5-75.5T120-580q0-109 75.5-184.5T380-840q109 0 184.5 75.5T640-580q0 44-14 83t-38 69l252 252-56 56ZM380-400q75 0 127.5-52.5T560-580q0-75-52.5-127.5T380-760q-75 0-127.5 52.5T200-580q0 75 52.5 127.5T380-400Z",  # search
    "ocr": "M480-260q75 0 127.5-52.5T660-440q0-75-52.5-127.5T480-620q-75 0-127.5 52.5T300-440q0 75 52.5 127.5T480-260Zm0-80q-42 0-71-29t-29-71q0-42 29-71t71-29q42 0 71 29t29 71q0 42-29 71t-71 29ZM160-120q-33 0-56.5-23.5T80-200v-480q0-33 23.5-56.5T160-760h126l74-80h240l74 80h126q33 0 56.5 23.5T880-680v480q0 33-23.5 56.5T800-120H160Zm0-80h640v-480H638l-73-80H395l-73 80H160v480Zm320-240Z",  # photo_camera
    "reading": "M560-564v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-600q-38 0-73 9.5T560-564Zm0 220v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-380q-38 0-73 9t-67 27Zm0-110v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-490q-38 0-73 9.5T560-454ZM260-320q47 0 91.5 10.5T440-278v-394q-41-24-87-36t-93-12q-36 0-71.5 7T120-692v396q35-12 69.5-18t70.5-6Zm260 42q44-21 88.5-31.5T700-320q36 0 70.5 6t69.5 18v-396q-33-14-68.5-21t-71.5-7q-47 0-93 12t-87 36v394Zm-40 118q-48-38-104-59t-116-21q-42 0-82.5 11T100-198q-21 11-40.5-1T40-234v-482q0-11 5.5-21T62-752q46-24 96-36t102-12q58 0 113.5 15T480-740q51-30 106.5-45T700-800q52 0 102 12t96 36q11 5 16.5 15t5.5 21v482q0 23-19.5 35t-40.5 1q-37-20-77.5-31T700-240q-60 0-116 21t-104 59ZM280-494Z",  # menu_book
    "hsk": "M480-120 200-272v-240L40-600l440-240 440 240v320h-80v-276l-80 44v240L480-120Zm0-332 274-148-274-148-274 148 274 148Zm0 241 200-108v-151L480-360 280-470v151l200 108Zm0-241Zm0 90Zm0 0Z",  # school
    "hand": "M160-120v-170l527-526q12-12 27-18t30-6q16 0 30.5 6t25.5 18l56 56q12 11 18 25.5t6 30.5q0 15-6 30t-18 27L330-120H160Zm80-80h56l393-392-28-29-29-28-392 393v56Zm560-503-57-57 57 57Zm-139 82-29-28 57 57-28-29ZM560-120q74 0 137-37t63-103q0-36-19-62t-51-45l-59 59q23 10 36 22t13 26q0 23-36.5 41.5T560-200q-17 0-28.5 11.5T520-160q0 17 11.5 28.5T560-120ZM183-426l60-60q-20-8-31.5-16.5T200-520q0-12 18-24t76-37q88-38 117-69t29-70q0-55-44-87.5T280-840q-45 0-80.5 16T145-785q-11 13-9 29t15 26q13 11 29 9t27-13q14-14 31-20t42-6q41 0 60.5 12t19.5 28q0 14-17.5 25.5T262-654q-80 35-111 63.5T120-520q0 32 17 54.5t46 39.5Z",  # draw
    "audio": "M560-131v-82q90-26 145-100t55-168q0-94-55-168T560-749v-82q124 28 202 125.5T840-481q0 127-78 224.5T560-131ZM120-360v-240h160l200-200v640L280-360H120Zm440 40v-322q47 22 73.5 66t26.5 96q0 51-26.5 94.5T560-320ZM400-606l-86 86H200v80h114l86 86v-252ZM300-480Z",  # volume_up
    "download": "M480-320 280-520l56-58 104 104v-326h80v326l104-104 56 58-200 200ZM240-160q-33 0-56.5-23.5T160-240v-120h80v120h480v-120h80v120q0 33-23.5 56.5T720-160H240Z",  # download
    "close": "m256-200-56-56 224-224-224-224 56-56 224 224 224-224 56 56-224 224 224 224-56 56-224-224-224 224Z",  # close
    "play": "M320-200v-560l440 280-440 280Zm80-280Zm0 134 210-134-210-134v268Z",  # play_arrow
    "print": "M640-640v-120H320v120h-80v-200h480v200h-80Zm-480 80h640-640Zm560 100q17 0 28.5-11.5T760-500q0-17-11.5-28.5T720-540q-17 0-28.5 11.5T680-500q0 17 11.5 28.5T720-460Zm-80 260v-160H320v160h320Zm80 80H240v-160H80v-240q0-51 35-85.5t85-34.5h560q51 0 85.5 34.5T880-520v240H720v160Zm80-240v-160q0-17-11.5-28.5T760-560H200q-17 0-28.5 11.5T160-520v160h80v-80h480v80h80Z",  # print
    "signal": "M200-160v-240h120v240H200Zm240 0v-440h120v440H440Zm240 0v-640h120v640H680Z",  # signal_cellular_alt
    "arrow": "M647-440H160v-80h487L423-744l57-56 320 320-320 320-57-56 224-224Z",  # arrow_forward
    "web": "M480-80q-82 0-155-31.5t-127.5-86Q143-252 111.5-325T80-480q0-83 31.5-155.5t86-127Q252-817 325-848.5T480-880q83 0 155.5 31.5t127 86q54.5 54.5 86 127T880-480q0 82-31.5 155t-86 127.5q-54.5 54.5-127 86T480-80Zm0-82q26-36 45-75t31-83H404q12 44 31 83t45 75Zm-104-16q-18-33-31.5-68.5T322-320H204q29 50 72.5 87t99.5 55Zm208 0q56-18 99.5-55t72.5-87H638q-9 38-22.5 73.5T584-178ZM170-400h136q-3-20-4.5-39.5T300-480q0-21 1.5-40.5T306-560H170q-5 20-7.5 39.5T160-480q0 21 2.5 40.5T170-400Zm216 0h188q3-20 4.5-39.5T580-480q0-21-1.5-40.5T574-560H386q-3 20-4.5 39.5T380-480q0 21 1.5 40.5T386-400Zm268 0h136q5-20 7.5-39.5T800-480q0-21-2.5-40.5T790-560H654q3 20 4.5 39.5T660-480q0 21-1.5 40.5T654-400Zm-16-240h118q-29-50-72.5-87T584-782q18 33 31.5 68.5T638-640Zm-234 0h152q-12-44-31-83t-45-75q-26 36-45 75t-31 83Zm-200 0h118q9-38 22.5-73.5T376-782q-56 18-99.5 55T204-640Z",  # language
}


def icon(name: str, size: int = 22) -> str:
    return (f'<svg class="icon" width="{size}" height="{size}" viewBox="0 -960 960 960" fill="currentColor" '
            f'aria-hidden="true"><path d="{ICONS[name]}"/></svg>')


# ---------------------------------------------------------------------------------------------
# Page frame

FEATURES = [
    ("reading", "/reading", "Reading",
     "Paste a news article, a message or a page of a textbook. Every word gets its pinyin above it, "
     "and one tap shows what it means — no copying words into a search box one by one.",
     "Try Reading"),
    ("ocr", "/ocr", "OCR — look up text in photos",
     "Point the camera at a menu, a sign or a page, or pick a screenshot. The Chinese text is read on "
     "your device and every word becomes tappable, with its reading and meaning.",
     "Try OCR"),
    ("hsk", "/zh/hsk", "HSK 3.0 (2026) word lists",
     "All 11,000 words and 3,000 characters of the HSK 3.0 syllabus (2026 update), level by level from 1 "
     "to 7–9, each with its part of speech, meanings and example sentences. Add the home-screen widget to "
     "learn one a day.",
     "Browse HSK lists"),
    ("hand", "/", "Handwriting and voice",
     "Can’t type a character? Draw it with your finger, or say the word out loud — the app recognises "
     "both offline and finds the entry.",
     "Search the dictionary"),
]


def features_block(current: str | None, heading: str = "More than a dictionary") -> str:
    cards = []
    for key, href, title, text, cta in FEATURES:
        if key == current:
            continue
        cards.append(
            f'<a class="feature" href="{href}"><span class="feature-icon">{icon(key, 26)}</span>'
            f'<span class="feature-body"><span class="feature-title">{h(title)}</span>'
            f'<span class="feature-text">{h(text)}</span>'
            f'<span class="feature-cta">{h(cta)} {icon("arrow", 16)}</span></span></a>')
    return (f'<section class="features" aria-labelledby="features-h"><h2 id="features-h">{h(heading)}</h2>'
            f'<div class="feature-grid">{"".join(cards)}</div></section>')


def banners() -> str:
    def one(cls: str, store: str, url: str, cta: str) -> str:
        return (f'<div class="banner {cls}" role="region" aria-label="Get the app">'
                f'<button class="banner-close" type="button" aria-label="Close" data-banner-close>{icon("close", 18)}</button>'
                f'<img src="{APP_ICON}" alt="" width="44" height="44">'
                f'<span class="banner-text"><b>Shenzhen Dictionary</b><span>Free on {store} · works offline</span></span>'
                f'<a class="banner-cta" href="{url}">{cta}</a></div>')
    ios = one("banner-ios", "the App Store", APP_STORE_URL, "Get") if APP_STORE_URL else ""
    return ios + one("banner-android", "Google Play", PLAY_URL, "Install")


def app_card() -> str:
    store = f'<a class="btn" href="{APP_STORE_URL}">App Store</a>' if APP_STORE_URL else ""
    return (f'<section class="card app-card" id="get-app" aria-labelledby="app-h">'
            f'<img src="{APP_ICON}" alt="" width="64" height="64">'
            f'<div><h2 id="app-h">Get the full dictionary</h2>'
            f'<p>The app works offline, adds voice input, stroke practice and an HSK home-screen widget, '
            f'and opens these pages straight in the app.</p>'
            f'<div class="store-links">{store}<a class="btn" href="{PLAY_URL}">Google Play</a>'
            f'<a class="btn" href="/?app=1" data-open-app>{icon("web", 18)} Web app</a></div></div></section>')


def footer(current: str | None) -> str:
    return (f'{features_block(current)}'
            f'<footer class="site-footer"><p>Shenzhen Dictionary {COPYRIGHT_YEAR} · '
            f'Entries from <a href="https://www.mdbg.net/chinese/dictionary?page=cc-cedict">CC-CEDICT</a> and '
            f'<a href="https://cantonese.org">CC-Canto</a>, example sentences from '
            f'<a href="https://tatoeba.org">Tatoeba</a>, character parts and strokes from '
            f'<a href="https://github.com/skishore/makemeahanzi">Make Me a Hanzi</a>. '
            f'See the full list of <a href="/credits">data sources and libraries</a>.</p></footer>')


# Before the first paint: the banner for this device (or none once dismissed, or in the installed app).
HEAD_SCRIPT = r"""(function(){var d=document.documentElement,q=location.search,u=navigator.userAgent;
try{if(localStorage.getItem('szdict.banner')==='closed')d.classList.add('no-banner')}catch(e){}
var dev=(q.match(/[?&]device=(ios|android)/)||[])[1];
if(dev==='android'||(!dev&&/Android/.test(u)))d.classList.add('android');
else if(dev==='ios'||(!dev&&(/iPhone|iPad|iPod/.test(u)||(navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1))))d.classList.add('ios');
var sa=matchMedia('(display-mode: standalone)').matches;if(sa)d.classList.add('no-banner');
try{var nav=(performance.getEntriesByType('navigation')[0]||{}).type,inApp=sessionStorage.getItem('szdict.inApp');
if(/^\/(|zh|yue|(zh|yue)\/search|zh\/hsk(\/[1-7])?|reading|ocr|privacy|(zh|yue)-(hans|hant)\/word\/[^/]+(\/[^/]+)?)\/?$/.test(location.pathname)&&(sa||(inApp&&nav==='reload'))){
var a=new URLSearchParams(q);a.set('app','1');location.replace(location.pathname+'?'+a+location.hash);return}
if(nav!=='back_forward')sessionStorage.removeItem('szdict.inApp')}catch(e){}
var alt=d.getAttribute('data-alt'),s=d.getAttribute('data-script');
if(s){try{var w=localStorage.getItem('szdict.setting.script.'+(d.getAttribute('data-mode')==='yue'?'cantonese':'mandarin'))||'';
w=/^trad/i.test(w)?'hant':/^simp/i.test(w)?'hans':'';if(alt&&w&&w!==s)location.replace(alt+location.search+location.hash);
else if(w)d.setAttribute('data-view',w)}catch(e){}}})();"""


class Assets:
    """Paths of the page assets, with a content version so they can be cached for long."""
    version = ""

    names = ("site.css", "site.js", "logo.svg")

    @classmethod
    def compute(cls, folder: Path) -> None:
        digest = hashlib.sha256()
        for name in cls.names:
            digest.update((folder / name).read_bytes())
        cls.version = digest.hexdigest()[:10]

    @classmethod
    def url(cls, name: str) -> str:
        return f"/assets/{name}?v={cls.version}"


def page(path: str, title: str, description: str, body: str, *, current: str | None = None,
         extra_head: str = "", index: bool = True, mode: str = "zh", canonical: str | None = None,
         script: str | None = None, alt: str | None = None,
         switch: dict[str, str | None] | None = None) -> str:
    """`switch`: the Simplified/Traditional switch, each script's URL (None: switch the page in place)."""
    canonical = absolute(canonical or path)
    attrs = f' data-script="{script}" data-view="{script}"' if script else ""
    if alt:
        attrs += f' data-alt="{h(alt)}"'
    return f"""<!doctype html>
<html lang="en" data-mode="{mode}"{attrs}>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>{h(title)}</title>
<meta name="description" content="{h(description)}">
{f'<link rel="canonical" href="{h(canonical)}">' if index else '<meta name="robots" content="noindex">'}
<meta name="theme-color" content="#FAF7F1" media="(prefers-color-scheme: light)">
<meta name="theme-color" content="#17140F" media="(prefers-color-scheme: dark)">
<meta property="og:site_name" content="Shenzhen Dictionary">
<meta property="og:title" content="{h(title)}">
<meta property="og:description" content="{h(description)}">
<meta property="og:url" content="{h(canonical)}">
<link rel="icon" href="/icons/favicon.svg" type="image/svg+xml">
<link rel="apple-touch-icon" href="/icons/apple-touch-icon.png">
<link rel="manifest" href="/manifest.webmanifest">
<link rel="preload" href="{FONT_DIR}/source_sans_3_regular.otf" as="font" type="font/otf" crossorigin>
<link rel="stylesheet" href="{Assets.url("site.css")}">
<script>{HEAD_SCRIPT}</script>
{extra_head}
</head>
<body>
{banners()}
<div class="page">
<header class="brand-line"><a href="/" class="brand"><img src="{Assets.url("logo.svg")}" alt="" width="32" height="32">Shenzhen Dictionary</a>{script_switch(script, switch)}</header>
<main>
{body}
</main>
{footer(current)}
</div>
<script src="{Assets.url("site.js")}" defer></script>
</body>
</html>
"""


def script_switch(current: str | None, urls: dict[str, str | None] | None) -> str:
    """简 Simplified | 繁 Traditional: says which script the page is in and switches it. The choice is
    the visitor's script setting, shared with the app (site.js)."""
    if not current or urls is None:
        return ""
    items = []
    for code, mark in (("hans", "简"), ("hant", "繁")):
        on = code == current
        label = f'<b lang="{SCRIPT_LANG[code]}">{mark}</b><span>{SCRIPT_NAME[code]}</span>'
        url = urls.get(code)
        if url:
            items.append(f'<a href="{url}" data-script-pick="{code}"{" aria-current=true" if on else ""}>{label}</a>')
        else:
            items.append(f'<button type="button" data-script-pick="{code}" aria-pressed="{"true" if on else "false"}">{label}</button>')
    return f'<nav class="script-switch" aria-label="Characters">{"".join(items)}</nav>'


def dual_form(e: Entry, lang: str, cls: str = "") -> str:
    """The headword in both scripts where they differ; the page shows the one in view (data-view)."""
    if e.simp == e.trad:
        return toned(e.head, e.tones, lang)
    return (f'<span class="s-hans" lang="zh-Hans">{toned(e.simp, e.tones, "zh-Hans")}</span>'
            f'<span class="s-hant" lang="zh-Hant">{toned(e.trad, e.tones, "zh-Hant")}</span>')


def search_box(mode: Mode, value: str = "") -> str:
    # Without the script the form opens the app's search route, like any link into the app.
    return f"""<form class="search" action="/{mode.code}/search" method="get" role="search" data-needs="search">
<label class="search-field">{icon("search")}
<input type="search" name="q" value="{h(value)}" placeholder="English · {mode.reading_name} · 汉字" aria-label="Search the {mode.name} dictionary" autocomplete="off" enterkeyhint="search">
</label>
<div class="search-panel" data-search-panel hidden></div>
</form>"""


# ---------------------------------------------------------------------------------------------
# Word page


def parts_block(ds: Dataset, ch: str, script: str) -> str:
    entry = ds.char(ch, script)
    decomp = ds.decomposition(ch)
    ids, parts_json, radical, stroke_count, name = decomp if decomp else ("", "[]", None, None, None)
    parts = json.loads(parts_json or "[]")
    op = ids[:1] if ids and ids[0] in STRUCTURE else ""
    facts = [x for x in (STRUCTURE.get(op), f"radical {radical}" if radical else None,
                         f"{stroke_count} strokes" if stroke_count else None) if x]
    lang = SCRIPT_LANG[script] if script != ds.default_script else ds.mode.lang
    tag = "a" if entry else "div"
    href = f' href="{entry.url_in(script)}"' if entry else ""
    head = (f'<{tag} class="part-char"{href}>'
            f'<span class="big" lang="{lang}">{toned(ch, entry.tones if entry else [], lang)}</span>'
            f'<span><span class="pc-reading">{toned_reading(entry.display, entry.tones) if entry else ""}</span>'
            f'<span class="pc-gloss">{h(short(entry.gloss, 60)) if entry else h(name or "")}</span>'
            f'<span class="pc-facts">{h(" · ".join(facts))}</span></span></{tag}>')

    # Made of
    positions = POSITIONS.get(op, [])
    if len(parts) != IDS_ARITY.get(op, -1):
        positions = []
    cards = []
    for i, part in enumerate(parts):
        pe = ds.char(part, script)
        pd = ds.decomposition(part)
        is_radical = radical and (part == radical or (part, radical) in ds.radical_forms)
        radical_name = (ds.decomposition(radical) or (None,) * 5)[4] if is_radical else None
        badge = (f'<span class="badge">radical{" " + h(radical_name) if radical_name else ""}</span>'
                 if is_radical else "")
        meaning = short(pe.gloss, 50) if pe else (pd[4] if pd and pd[4] else "Component without a character of its own")
        pos = f'<span class="pos">{positions[i]}</span>' if positions else ""
        tag = "a" if pe else "div"
        href = f' href="{pe.url_in(script)}"' if pe else ""
        cards.append(
            f'<{tag} class="part-card"{href}><span class="pg" lang="{lang}">'
            f'{toned(part, pe.tones if pe else [], lang)}</span>'
            f'<span class="pinfo"><span class="pr">{toned_reading(pe.display, pe.tones) if pe else ""}{pos}</span>'
            f'<span class="pm">{h(meaning)}</span>{badge}</span></{tag}>')
    if cards:
        made_of = "".join(cards)
    else:
        made_of = f'<p class="note">No smaller parts: <span lang="{lang}">{h(ch)}</span> is indivisible.</p>'
        if radical and radical != ch:
            re_ = ds.char(radical, script)
            made_of += (f'<div class="part-card quiet"><span class="pg" lang="{lang}">{h(radical)}</span>'
                        f'<span class="pinfo"><span class="pr">{toned_reading(re_.display, re_.tones) if re_ else ""}</span>'
                        f'<span class="pm">Radical of <span lang="{lang}">{h(ch)}</span>, not one of the parts listed</span></span></div>')

    # Appears in
    found = ds.appears_in(ch, script)
    if found:
        tiles = "".join(
            f'<a class="tile" href="{e.url_in(script)}"><span lang="{lang}">{toned(e.head, e.tones, lang)}</span>'
            f'<span class="tr">{toned_reading(e.display, e.tones)}</span><span class="tg">{h(short(e.gloss, 28))}</span></a>'
            for e in found[:8])
        appears = f'<h4>Appears in <span class="count">{len(found)}</span></h4><div class="tiles">{tiles}</div>'
    else:
        appears = '<h4>Appears in</h4><p class="note">Not a part of any other character</p>'
    return f'<div class="part-block">{head}<h4>Made of</h4><div class="part-cards">{made_of}</div>{appears}</div>'


def notes_html(e: Entry, body: dict, script: str) -> str:
    out = []
    for note in body.get("notes", []):
        refs = note.get("refs") or []
        if note.get("kind") == "classifier" and refs:
            items = ", ".join(
                f'<span lang="{e.mode.lang}">{h(r["si"] if script == "hans" else r["tr"])}</span> ({h(r.get("d") or r.get("c", ""))})'
                for r in refs)
            out.append(f'<p class="note-line"><span class="label">Measure word</span> {items}</p>')
    redirect = body.get("redirect")
    if redirect:
        out.append(f'<p class="note-line">{h(redirect["text"])}</p>')
    return "".join(out)


def senses_html(body: dict) -> str:
    senses = _senses(body)
    blocks = body.get("blocks") or []
    if len(blocks) < 2:
        return "<ol class=\"senses\">" + "".join(f"<li>{h(s['t'])}</li>" for s in senses) + "</ol>" if senses else ""
    out = []
    for b in blocks:
        group = senses[b["first"]:b["first"] + b["count"]]
        title = {"cantonese": "Cantonese", "mandarin": "Also in Mandarin"}.get(b["kind"], b["kind"].title())
        reading = " · " + ", ".join(r["d"] for r in b["readings"]) if b.get("readings") else ""
        out.append(f'<h3 class="sense-group">{h(title)}{h(reading)}</h3><ol class="senses">'
                   + "".join(f"<li>{h(s['t'])}</li>" for s in group) + "</ol>")
    return "".join(out)


def highlight(sentence: str, word: str) -> str:
    return h(sentence).replace(h(word), f'<b class="hl">{h(word)}</b>') if word else h(sentence)


def examples_html(ds: Dataset, e: Entry, script: str, lang: str) -> str:
    examples = ds.examples(e, script)
    if not examples:
        return ""
    items = "".join(
        f'<li class="example"><p class="ex-zh" lang="{lang}">{highlight(zh, e.form(script))}</p>'
        f'<p class="ex-en">{h(en)}</p></li>' for zh, en in examples)
    n = len(examples)
    more = ""
    if n > EXAMPLES_PHONE:
        more_phone, more_wide = n - EXAMPLES_PHONE, max(0, n - EXAMPLES_WIDE)
        plural = lambda k: "example" if k == 1 else "examples"  # noqa: E731
        wide_label = f'<span class="only-wide">+ {more_wide} more {plural(more_wide)}</span>' if more_wide else ""
        more = (f'<button class="pill-btn{" phone-only" if not more_wide else ""}" type="button" data-more>'
                f'<span class="only-phone">+ {more_phone} more {plural(more_phone)}</span>{wide_label}'
                f'<span class="only-open">− Fewer examples</span></button>')
    return (f'<section class="section" aria-labelledby="ex-h"><h2 id="ex-h">Examples <span class="count">{n}</span></h2>'
            f'<ol class="examples collapsed">{items}</ol>{more}</section>')


def stroke_card(ds: Dataset, ch: str, lang: str) -> str:
    """A placeholder the script fills from the app's stroke archives (strokes/*.hzb); the glyph without it."""
    decomp = ds.decomposition(ch)
    count = decomp[3] if decomp else None
    return (f'<figure class="card stroke-card" data-strokes="{h(ch)}">'
            f'<div class="stroke-stage"><span class="stroke-glyph" lang="{lang}" aria-hidden="true">{h(ch)}</span>'
            f'<button class="play" type="button" aria-label="Play the stroke order of {h(ch)}" data-play hidden>{icon("play", 20)}</button></div>'
            f'<figcaption><span lang="{lang}">{h(ch)}</span>{f" · {count} strokes" if count else ""}</figcaption></figure>')


def entry_header(ds: Dataset, e: Entry, script: str, lang: str, level: int) -> str:
    """Headword, other script, reading with audio and HSK pills: the page's h1, or an h2 per entry of a shared word."""
    head, other_form = e.form(script), e.form(other_script(script))
    other = f'<span class="other" lang="{SCRIPT_LANG[other_script(script)]}">{h(other_form)}</span>' if other_form != head else ""
    clips = ds.audio.clips(e)
    audio = (f'<button class="audio" type="button" aria-label="Play the pronunciation" '
             f'data-audio="{h(" ".join(clips))}">{icon("audio", 24)}</button>') if clips else ""
    pills = []
    for item in sorted(e.hsk, key=lambda x: (x.get("x", 0), x["l"])):
        pos = ", ".join(ds.pos_labels.get(p, p) for p in item.get("pos", []))
        href = f' href="/zh/hsk/{item["l"]}"' if ds.mode.code == "zh" else ""
        tag = "a" if href else "span"
        pills.append(f'<{tag} class="hsk-pill hsk{item["l"]}"{href}>'
                     f'{h(hsk_level_label(item["l"]))}{" • " + h(pos) if pos else ""}</{tag}>')
    tag = f"h{level}"
    return (f'<header class="word-head{" sub" if level > 1 else ""}"><{tag}>{toned(head, e.tones, lang, "hw")}{other}</{tag}>'
            f'<div class="reading-row">{audio}<span class="reading">{toned_reading(e.display, e.tones)}</span></div>'
            f'{"<div class=pills>" + "".join(pills) + "</div>" if pills else ""}</header>')


def canonical_word(ds: Dataset, script: str, head: str, slug: str, entries: list[Entry]) -> str:
    """The URL a word page names as canonical. A page in the mode's other script whose headword is
    written the same in both scripts (你好) duplicates the mode-script page, so it names that one;
    sitemaps list canonical URLs only."""
    own = ds.default_script
    if script != own and all(e.form(own) == head for e in entries):
        twin = [x.id for x in ds.all_for(head, own) if x.slug == slug]
        if twin == [e.id for e in entries]:
            return word_url(ds.mode.code, own, head, slug)
    return word_url(ds.mode.code, script, head, slug)


def word_entries(ds: Dataset, script: str, head: str, slug: str) -> list[Entry]:
    """The entries a word URL names: headword `head` in `script`, reading segment `slug`."""
    return [e for e in ds.all_for(head, script) if e.slug == slug]


def render_word(ds: Dataset, script: str, head: str, slug: str) -> str | None:
    """The page of a word URL, or None when no entry has that headword and reading."""
    entries = word_entries(ds, script, head, slug)
    return word_page(ds, script, head, slug, entries) if entries else None


def headword_url(mode: str, script: str, head: str) -> str:
    """/{mode}-{script}/word/{headword}: the headword without a reading, typed or shortened by hand."""
    return f"/{mode}-{script}/word/{href_segment(head)}"


def render_headword(ds: Dataset, script: str, head: str) -> tuple[str, str] | None:
    """A headword URL without a reading: ("redirect", word URL) when it is one word, ("page", html)
    listing its words when several readings share it (行: xíng, háng…), None when no entry has it."""
    groups: dict[str, list[Entry]] = {}
    for e in ds.all_for(head, script):
        groups.setdefault(e.slug, []).append(e)
    if not groups:
        return None
    if len(groups) == 1:
        return "redirect", word_url(ds.mode.code, script, head, next(iter(groups)))
    return "page", headword_page(ds, script, head, groups)


def headword_page(ds: Dataset, script: str, head: str, groups: dict[str, list[Entry]]) -> str:
    mode = ds.mode
    lang = mode.lang if script == ds.default_script else SCRIPT_LANG[script]
    other = other_script(script)
    ordered = list(groups.items())  # the dataset's order of a headword's entries: HSK first, then the common readings
    cards = []
    for slug, entries in ordered:
        first = entries[0]
        forms = list(dict.fromkeys(e.form(other) for e in entries if e.form(other) != head))
        forms_html = (f'<span class="wc-forms" lang="{SCRIPT_LANG[other]}">{h("、".join(forms))}</span>' if forms else "")
        glosses = "; ".join(dict.fromkeys(first_sense(e.gloss) for e in entries if e.gloss))
        cards.append(
            f'<a class="card word-card pick-card" href="{word_url(mode.code, script, head, slug)}">'
            f'<span class="wc-head">{toned(head, first.tones, lang)}</span>'
            f'<span class="wc-reading">{toned_reading(first.display, first.tones)}</span>{forms_html}'
            f'<span class="wc-gloss">{h(short(glosses, 140))}</span></a>')
    path = headword_url(mode.code, script, head)
    body = (f'<section class="hero pick"><h1 lang="{lang}">{h(head)}</h1>'
            f'<p class="lede">{len(groups)} words are written <span lang="{lang}">{h(head)}</span> in '
            f'{SCRIPT_NAME[script]} {mode.name}. Choose one:</p></section>'
            f'<section class="section"><div class="word-list pick-list">{"".join(cards)}</div></section>')
    readings = ", ".join(entries[0].display for _slug, entries in ordered[:4])
    return page(path, f"{head} – {readings} | Shenzhen Dictionary",
                f"{head}: {len(groups)} {mode.name} words ({readings}), with meanings, examples and stroke order.",
                body, mode=mode.code, script=script, index=False,
                switch={script: path, other: headword_url(mode.code, other, ordered[0][1][0].form(other))})


def word_page(ds: Dataset, script: str, head: str, slug: str, entries: list[Entry]) -> str:
    """The page of a word: `head` in `script` read `slug`. Usually one entry; when several share the
    headword and reading (乾 and 干 are both 干 gān in Simplified), each gets its own block."""
    mode = ds.mode
    lang = mode.lang if script == ds.default_script else SCRIPT_LANG[script]
    url = word_url(mode.code, script, head, slug)
    first = entries[0]
    bodies = [ds.body(e) for e in entries]

    homographs = []
    seen_slugs = {slug}
    for x in ds.all_for(head, script):
        if x.slug not in seen_slugs and x.gloss:
            seen_slugs.add(x.slug)
            homographs.append(x)
    homograph_html = ""
    if homographs:
        homograph_html = ('<p class="also">Also read: ' + ", ".join(
            f'<a href="{x.url_in(script)}">{toned_reading(x.display, x.tones)}</a> <span class="muted">({h(short(x.gloss, 40))})</span>'
            for x in homographs[:4]) + "</p>")

    if len(entries) == 1:
        top = entry_header(ds, first, script, lang, 1)
        meanings = (f'<section class="section meanings">{senses_html(bodies[0])}{notes_html(first, bodies[0], script)}'
                    f'{homograph_html}</section>')
    else:
        others = "、".join(dict.fromkeys(e.form(other_script(script)) for e in entries))
        top = (f'<header class="word-head"><h1>{toned(head, first.tones, lang, "hw")}</h1>'
               f'<div class="reading-row"><span class="reading">{toned_reading(first.display, first.tones)}</span></div>'
               f'<p class="shared-note">{len(entries)} entries are written <span lang="{lang}">{h(head)}</span> in '
               f'{SCRIPT_NAME[script]} and read {h(first.display)}: <span lang="{SCRIPT_LANG[other_script(script)]}">{h(others)}</span> '
               f'in {SCRIPT_NAME[other_script(script)]}.</p></header>')
        meanings = "".join(
            f'<section class="section meanings shared">{entry_header(ds, e, script, lang, 2)}{senses_html(b)}{notes_html(e, b, script)}</section>'
            for e, b in zip(entries, bodies)) + (f'<section class="section">{homograph_html}</section>' if homograph_html else "")

    chars = list(dict.fromkeys(c for c in head if is_han(c)))
    parts = "".join(parts_block(ds, c, script) for c in chars)
    parts_section = (f'<section class="section" aria-labelledby="parts-h"><h2 id="parts-h">Parts</h2>'
                     f'<div class="parts-grid{" two" if len(chars) == 2 else ""}">{parts}</div></section>') if chars else ""
    cards = [stroke_card(ds, c, lang) for c in chars if (ds.decomposition(c) or (None,) * 4)[3]]
    # MED-090: the practice sheet, a PDF the page service draws (practice_sheet.py), in a new tab.
    sheet = (f'<a class="btn btn-outline practice-sheet" href="{word_url(ds.mode.code, script, head, slug)}/practice.pdf" '
             f'target="_blank" rel="noopener" type="application/pdf">{icon("print", 20)}Print a practice sheet</a>')
    strokes_section = (f'<section class="section" aria-labelledby="st-h"><h2 id="st-h">Stroke order</h2>'
                       f'<div class="stroke-grid">{"".join(cards)}</div>{sheet}</section>') if cards else ""

    related = []
    if len(head) >= 3:
        within, seen = [], set()
        for n in range(len(head) - 1, 1, -1):
            for i in range(len(head) - n + 1):
                sub = ds.find(head[i:i + n], script=script)
                if sub and sub.gloss and sub.form(script) not in seen:
                    seen.add(sub.form(script))
                    within.append(sub)
        if within:
            related.append(("Within", within[:6]))
    starting = ds.starting(head, 6, script)
    containing = ds.containing(head, 6, script)
    if starting:
        related.append(("Starting with", starting))
    if containing:
        related.append(("Containing", containing))
    related_html = "".join(
        f'<section class="section related"><h2>{h(label)} 「<span lang="{lang}">{h(head)}</span>」</h2>'
        f'<div class="word-list">{"".join(word_card(x, script=script) for x in items)}</div></section>'
        for label, items in related)

    examples = examples_html(ds, first, script, lang)
    body = (f'<article class="word">{top}{meanings}{examples}'
            f'{parts_section}{strokes_section}<div class="related-grid">{related_html}</div></article>{app_card()}')
    all_senses = "; ".join(s["t"] for b in bodies for s in _senses(b)) or first.gloss
    description = f"{head} ({first.display}): {short(all_senses, 140)}"
    title = f"{head} {first.display} — {short(first.gloss, 50)} | {mode.name} dictionary"
    alternates = {first.form(other_script(script))} | {first.display}
    ld = {"@context": "https://schema.org", "@type": "DefinedTerm", "name": head,
          "alternateName": sorted(x for x in alternates if x != head),
          "description": all_senses[:300], "inLanguage": lang, "url": absolute(url),
          "inDefinedTermSet": {"@type": "DefinedTermSet", "name": f"Shenzhen Dictionary · {mode.name}",
                               "url": f"{SITE}/{mode.code}"}}
    extra = [f'<meta property="og:image" content="{SITE}/share/word/{mode.code}/{first.key}.png">',
             f'<script type="application/ld+json">{script_json(ld)}</script>']
    # The same word in the other script, when it is one entry both ways: alternates for search engines,
    # and where the visitor's script setting says so the page opens in that script (HEAD_SCRIPT).
    alt_url = None
    if len(entries) == 1:
        other = other_script(script)
        twin = ds.all_for(first.form(other), other)
        if first.form(other) != head and [x.id for x in twin if x.slug == slug] == [first.id]:
            alt_url = first.url_in(other)
            extra.append(f'<link rel="alternate" hreflang="{SCRIPT_LANG[script]}" href="{absolute(url)}">'
                         f'<link rel="alternate" hreflang="{SCRIPT_LANG[other]}" href="{absolute(alt_url)}">')
    switch = {script: url, other_script(script): first.url_in(other_script(script))}
    return page(url, title, description, body, extra_head="".join(extra), mode=mode.code, script=script, alt=alt_url,
                canonical=canonical_word(ds, script, head, slug, entries), switch=switch)


# ---------------------------------------------------------------------------------------------
# Home, feature and list pages


def epoch_day(day: date) -> int:
    return (day - date(1970, 1, 1)).days


def wotd_card(ds: Dataset, e: Entry) -> str:
    senses = "".join(f"<li>{h(s['t'])}</li>" for s in _senses(ds.body(e))[:3])
    return (f'<a class="card wotd" href="{e.url}"><span class="wotd-head">{dual_form(e, ds.mode.lang)}</span>'
            f'<span class="wotd-reading">{toned_reading(e.display, e.tones)}</span>'
            f'<ol class="senses">{senses}</ol></a>')


def home_page(ds: Dataset, today: date, hsk_counts: dict[int, int]) -> str:
    mode = ds.mode
    switch = (f'<nav class="mode-switch" aria-label="Dictionary">'
              f'<a href="/" {"aria-current=page" if mode.code == "zh" else ""}>Mandarin</a>'
              f'<a href="/yue" {"aria-current=page" if mode.code == "yue" else ""}>Cantonese</a></nav>')
    # Today's word in the HTML; the script shows the visitor's own day from the picks beside it.
    picks = {}
    for offset in range(-1, WOTD_DAYS - 1):
        day = epoch_day(today) + offset
        if (e := ds.word_of_the_day(day)):
            picks[str(day)] = wotd_card(ds, e)
    today_card = picks.get(str(epoch_day(today)), "")
    wotd_html = (f'<section class="section"><h2>Word of the Day</h2><div data-wotd>{today_card}</div>'
                 f'<script type="application/json" data-wotd-picks>{script_json(picks)}</script>'
                 f'</section>') if today_card else ""
    popular_html = (f'<section class="section"><h2>Popular words</h2>'
                    f'<div class="word-list">{"".join(word_card(e, dual=True) for e in ds.popular(6))}</div></section>')
    hsk_html = ""
    if hsk_counts:
        levels = "".join(
            f'<a class="hsk-level hsk{lvl}" href="/zh/hsk/{lvl}"><b>{h(hsk_level_label(lvl))}</b>'
            f'<span>{n:,} words</span></a>' for lvl, n in sorted(hsk_counts.items()))
        hsk_html = (f'<section class="section"><h2>HSK 3.0 (2026) word lists</h2><div class="hsk-levels">{levels}</div>'
                    f'<a class="more-link" href="/zh/hsk">Words and characters of every level {icon("arrow", 16)}</a></section>')
    hint = ("Type English, Pinyin (nihao, nh, ni3hao3 or nǐ hǎo), Hanzi, or paste a sentence."
            if mode.code == "zh" else "Type English, Jyutping (nei5 hou2 or neihou), Hanzi, or paste a sentence.")
    body = (f'<section class="hero"><h1>Chinese–English dictionary for Mandarin and Cantonese</h1>'
            f'<p class="lede">Over 290,000 entries with tone-coloured readings, example sentences, character parts and '
            f'stroke order. Free, and it works offline.</p>{switch}{search_box(mode)}'
            f'<p class="hint">{h(hint)}</p></section>'
            f'{wotd_html}{popular_html}{hsk_html}{app_card()}')
    path = "/" if mode.code == "zh" else "/yue"
    title = ("Shenzhen Dictionary — Mandarin Chinese–English dictionary" if mode.code == "zh"
             else "Shenzhen Dictionary — Cantonese–English dictionary")
    return page(path, title, "Free Chinese–English dictionary for Mandarin and Cantonese: pinyin and jyutping, "
                "example sentences, stroke order, HSK 3.0 lists, OCR and a reading tool. Works offline.", body,
                mode=mode.code, script=ds.default_script, switch={"hans": None, "hant": None})


def reading_page(ds: Dataset) -> str:
    seg = ds.segment(READING_SAMPLE)
    ruby, words = [], []
    for piece, e in seg:
        if e is None:
            ruby.append(f'<span class="punct">{h(piece)}</span>')
            continue
        ruby.append(f'<a class="rw" href="{e.url}"><ruby>{toned(e.head, e.tones, "zh-Hans")}'
                    f'<rt>{toned_reading(e.display, e.tones)}</rt></ruby></a>')
        if e.head not in {w.head for w in words}:
            words.append(e)
    demo_words = "".join(word_card(e, "word-row") for e in words[:6])
    body = f"""<section class="hero feature-hero"><span class="feature-icon big">{icon("reading", 32)}</span>
<h1>Read Chinese text, word by word</h1>
<p class="lede">Paste any Chinese text — a news article, a WeChat message, a page of your textbook. Reading splits it into
words, writes the pinyin above each one, and shows the meaning of any word you tap.</p></section>
<section class="card tool" aria-labelledby="tool-h"><h2 id="tool-h" class="sr-only">Read a text</h2>
<textarea rows="5" placeholder="Paste or type Chinese text here" aria-label="Chinese text to read" data-needs-input="reading"></textarea>
<div class="tool-actions"><button class="btn btn-primary" type="button" data-needs="reading">{icon("reading", 18)} Read</button>
<span class="fine">Works offline once the dictionary is downloaded.</span></div></section>
<section class="section"><h2>What it looks like</h2>
<div class="card reading-demo" lang="zh-Hans">{"".join(ruby)}</div>
<div class="word-rows">{demo_words}</div></section>
<section class="section how"><h2>What Reading does</h2><ul class="checks">
<li><b>Splits text into words</b>, using word frequencies, so 电脑 is one word and not 电 + 脑.</li>
<li><b>Pinyin above every word</b>, coloured by tone, or hidden when you want to test yourself.</li>
<li><b>Tap any word</b> for its meanings, examples and HSK level, without leaving the text.</li>
<li><b>Simplified or Traditional</b>, Mandarin or Cantonese (jyutping).</li>
<li><b>Private</b>: the text never leaves your device.</li></ul></section>"""
    return page("/reading", "Reading — read Chinese text with pinyin and instant meanings | Shenzhen Dictionary",
                "Paste Chinese text and read it word by word: pinyin above every word, tone colours, "
                "and the meaning of any word with one tap. Free and offline.", body, current="reading", mode="")


def ocr_page(ds: Dataset) -> str:
    found = []
    for text, _ in OCR_SAMPLE:
        for _piece, e in ds.segment(text):
            if e and e.head not in {f.head for f in found}:
                found.append(e)
    rows = "".join(word_card(e, "word-row") for e in found)
    body = f"""<section class="hero feature-hero"><span class="feature-icon big">{icon("ocr", 32)}</span>
<h1>Look up Chinese text in photos</h1>
<p class="lede">Point your camera at a menu, a street sign or a page, or pick a screenshot. OCR finds the Chinese text,
and every word in it becomes tappable, with its reading and meaning.</p>
<div class="tool-actions"><button class="btn btn-primary" type="button" data-needs="ocr">{icon("ocr", 18)} Use camera</button>
<button class="btn btn-outline" type="button" data-needs="ocr">Choose a photo</button></div></section>
<section class="section"><h2>What it looks like</h2>
<div class="ocr-demo">
<div class="photo" aria-hidden="true">
<div class="sign sign-exit"><span lang="zh-Hans" class="box">出口</span><span class="sign-en">EXIT</span></div>
<div class="sign sign-ban"><span lang="zh-Hans" class="box">禁止吸烟</span></div>
<div class="sign sign-warn"><span lang="zh-Hans" class="box">小心地滑</span></div>
</div>
<div class="word-rows">{rows}</div>
</div></section>
<section class="section how"><h2>What OCR does</h2><ul class="checks">
<li><b>Camera or photo</b>: live camera, a photo from your gallery, or a screenshot.</li>
<li><b>Printed and screen text</b>, horizontal and vertical, Simplified and Traditional.</li>
<li><b>Every word tappable</b>, with pinyin or jyutping, meanings and examples.</li>
<li><b>Runs on your device</b>: images are never uploaded.</li></ul></section>"""
    return page("/ocr", "OCR — look up Chinese text in photos and screenshots | Shenzhen Dictionary",
                "Translate Chinese text in photos, menus, signs and screenshots: point your camera and tap any word "
                "for its pinyin and meaning. Runs on your device.", body, current="ocr", mode="")


# ---- HSK (the approved design "C": a card per level with its character wall, then level pages)

def hsk_search_box(placeholder: str, scope: str) -> str:
    return (f'<label class="search-field hsk-search">{icon("find")}'
            f'<input type="search" placeholder="{h(placeholder)}" aria-label="{h(placeholder)}" autocomplete="off" '
            f'enterkeyhint="search" data-hsk-search="{scope}"></label>')


def hsk_index(ds: Dataset) -> str:
    counts, chars = ds.hsk_counts(), ds.hsk_char_counts()
    cards = []
    for lvl in HSK_LEVELS:
        n = counts.get(lvl, 0)
        total = ds.hsk_words_through(lvl)
        wall = "".join(f'<span>{h(c)}</span>' for c, _ in ds.hsk_chars[lvl][:160])
        sample = "、".join(simp for simp, _, _ in ds.hsk_words[lvl][:5])
        # The whole card is the link to the level.
        cards.append(
            f'<a class="card level-card hsk{lvl}" href="/zh/hsk/{lvl}"><span class="wall" lang="zh-Hans" aria-hidden="true">{wall}</span>'
            f'<span class="lc-head"><h2>{h(hsk_level_label(lvl))}</h2>'
            f'<span class="note">{total:,} words up to {h(hsk_level_label(lvl))}</span></span>'
            f'<span class="lc-counts"><span><b>{n:,}</b> words</span><span><b>{chars.get(lvl, 0):,}</b> characters</span></span>'
            f'<span class="lc-sample" lang="zh-Hans">{h(sample)} …</span></a>')
    word_total, char_total = ds.hsk_words_through(max(HSK_LEVELS)), ds.hsk_chars_through(max(HSK_LEVELS))
    catalogue = hsk_catalogue(ds)
    rows = "".join(catalogue_row(item) for item in catalogue[:CATALOGUE_STEP])
    chips = "".join(f'<button type="button" class="chip" data-pos-filter="{key}">{h(label)}</button>'
                    for key, label, _ in POS_FILTERS)
    body = f"""<section class="hero"><h1>HSK 3.0 (2026)</h1>
<p class="lede">All {word_total:,} words and {char_total:,} characters of the HSK 3.0 syllabus (2026 update), from level 1
to the advanced band 7–9. Pick a level to see its words and characters, or search them all below.</p></section>
<div class="level-cards">{"".join(cards)}</div>
<section class="section hsk-catalogue" id="all-words" data-catalogue data-step="{CATALOGUE_STEP}">
<h2>All HSK words <span class="count">{word_total:,}</span></h2>
<div class="filter-row">{hsk_search_box("Search: 汉字, pinyin or English", "all")}
<div class="chips" role="group" aria-label="Part of speech"><button type="button" class="chip" data-pos-filter="" aria-pressed="true">All</button>{chips}<button type="button" class="chip" data-pos-filter="o">Other</button></div>
<label class="sort">Sort <select data-catalogue-sort aria-label="Sort the words">
<option value="level">HSK level, 1 → 9</option><option value="level-desc">HSK level, 9 → 1</option>
<option value="pinyin">Pinyin, A → Z</option><option value="pinyin-desc">Pinyin, Z → A</option></select></label></div>
<p class="note" data-catalogue-count>{min(CATALOGUE_STEP, len(catalogue)):,} of {len(catalogue):,} words, from HSK 1 up</p>
<ol class="hsk-list catalogue-list">{rows}</ol>
<button type="button" class="btn btn-outline catalogue-more" data-catalogue-more>Show {CATALOGUE_STEP} more</button>
</section>"""
    return page("/zh/hsk", "HSK 3.0 vocabulary and character lists, levels 1 to 9 | Shenzhen Dictionary",
                f"All {word_total:,} HSK 3.0 words and {char_total:,} characters by level, with pinyin, part of speech, "
                "meanings, example sentences and stroke order.", body, current="hsk")


def hsk_level_page(ds: Dataset, level: int) -> str:
    counts, char_counts = ds.hsk_counts(), ds.hsk_char_counts()
    rows = []
    for simp, pos_tokens, entry_id in ds.hsk_words[level]:
        e = ds.by_id(entry_id)
        if not e:
            continue
        pos = ", ".join(ds.pos_labels.get(p, p) for p in pos_tokens)
        groups = {key for key, _, tokens in POS_FILTERS if tokens & set(pos_tokens)} or {"o"}
        query = " ".join({simp, e.trad, e.display.lower(), toneless(e.display), e.gloss.lower()})
        clips = ds.audio.clips(e)
        audio = (f'<button class="row-audio" type="button" aria-label="Play {h(simp)}" data-audio="{h(" ".join(clips))}">'
                 f'{icon("audio", 18)}</button>') if clips else "<span></span>"
        rows.append(f'<li data-pos="{" ".join(sorted(groups))}" data-q="{h(query)}"><a href="{e.url}">'
                    f'<span class="hl-head">{toned(simp, e.tones, "zh-Hans")}</span>'
                    f'<span class="hl-reading">{toned_reading(e.display, e.tones)}</span>'
                    f'<span class="hl-pos">{h(pos)}</span><span class="hl-gloss">{h(e.gloss)}</span></a>{audio}</li>')
    tiles = []
    for ch, entry_id in ds.hsk_chars[level]:
        e = ds.by_id(entry_id) or ds.char(ch)
        if e:
            q = " ".join([ch, e.display.lower(), toneless(e.display), e.gloss.lower()])
            clips = ds.audio.clips(e)
            audio = (f'<button class="row-audio cc-audio" type="button" aria-label="Play {h(ch)}" '
                     f'data-audio="{h(" ".join(clips))}">{icon("audio", 18)}</button>') if clips else ""
            tiles.append(f'<div class="char-card" data-q="{h(q)}"><a class="cc-main" href="{e.url}">'
                         f'<span class="cc-char" lang="zh-Hans">{toned(ch, e.tones, "zh-Hans")}</span>'
                         f'<span class="cc-body"><span class="cc-reading">{toned_reading(e.display, e.tones)}</span>'
                         f'<span class="cc-gloss">{h(first_sense(e.gloss))}</span></span></a>{audio}</div>')
        else:
            tiles.append(f'<span class="char-card" data-q="{h(ch)}"><span class="cc-char" lang="zh-Hans">{h(ch)}</span></span>')
    nav = "".join(f'<a href="/zh/hsk/{l}" class="hsk{l}" {"aria-current=page" if l == level else ""}>{h(hsk_short(l))}</a>'
                  for l in HSK_LEVELS if counts.get(l))
    chips = "".join(f'<button type="button" class="chip" data-pos-filter="{key}">{h(label)}</button>'
                    for key, label, _ in POS_FILTERS)
    n_words, n_chars = len(rows), char_counts.get(level, 0)
    through = ds.hsk_words_through(level)
    label = hsk_level_label(level)
    band = "Elementary" if level <= 3 else "Intermediate" if level <= 6 else "Advanced"
    wall = "".join(f'<span>{h(c)}</span>' for c, _ in ds.hsk_chars[level][:60])
    body = f"""<section class="hero level-hero hsk{level}">
<div class="lh-wall" aria-hidden="true" lang="zh-Hans">{wall}</div>
<p class="lh-band">{band} · HSK 3.0 (2026)</p>
<h1>{h(label)}</h1>
<div class="lh-stats"><a href="#words"><b>{n_words:,}</b><span>words</span></a><a href="#characters"><b>{n_chars:,}</b><span>characters</span></a>
<span><b>{through:,}</b><span>words up to {h(label)}</span></span></div>
<nav class="level-nav" aria-label="HSK levels">{nav}</nav></section>
<section class="section hsk-words" id="words" aria-labelledby="words-h"><h2 id="words-h">{h(label)} words <span class="count">{n_words:,}</span></h2>
<div class="filter-row">{hsk_search_box(f"Filter {label}", "level")}
<div class="chips" role="group" aria-label="Part of speech"><button type="button" class="chip" data-pos-filter="" aria-pressed="true">All</button>{chips}<button type="button" class="chip" data-pos-filter="o">Other</button></div></div>
<p class="note" data-filter-count hidden></p>
<ol class="hsk-list">{"".join(rows)}</ol></section>
<section class="section hsk-chars" id="characters" aria-labelledby="chars-h" style="--lc: var(--h{level})"><h2 id="chars-h">{h(label)} characters <span class="count">{n_chars:,}</span></h2>
<div class="char-tiles">{"".join(tiles)}</div></section>"""
    return page(f"/zh/hsk/{level}", f"{label} vocabulary list: {n_words:,} words and {n_chars:,} characters | Shenzhen Dictionary",
                f"All {n_words:,} words and {n_chars:,} characters of {label} (HSK 3.0, 2026 update) with pinyin, "
                "part of speech, meanings and audio.", body, current="hsk")


CATALOGUE_STEP = 50


def hsk_catalogue(ds: Dataset) -> list[list]:
    """Every HSK word once, in syllabus order from HSK 1 (a word listed at several levels is shown at the
    first, with each level's pill): [word, pinyin, toneless, gloss, levels, url, traditional, POS groups,
    POS label, tones ("43" for t4 t3)]. The overview's list renders it (catalogue_row here, the same
    markup in site.js)."""
    out, seen = [], {}
    for level in HSK_LEVELS:
        for simp, pos_tokens, entry_id in ds.hsk_words[level]:
            e = ds.by_id(entry_id)
            if not e:
                continue
            if entry_id in seen:
                seen[entry_id][4].append(level)
                continue
            groups = sorted({key for key, _, tokens in POS_FILTERS if tokens & set(pos_tokens)} or {"o"})
            pos = ", ".join(ds.pos_labels.get(p, p) for p in pos_tokens)
            tones = "".join(t[1:] for t in e.tones)
            item = [simp, e.display, toneless(e.display), short(e.gloss, 120), [level], e.url, e.trad, " ".join(groups), pos, tones]
            seen[entry_id] = item
            out.append(item)
    return out


def catalogue_row(item: list) -> str:
    simp, display, _toneless, gloss, levels, url, _trad, groups, pos, tones = item
    tone_classes = [f"t{t}" for t in tones]
    # The part of speech sits in the first level's badge, as on the word page ("HSK 1 · Verb").
    pills = "".join(f'<span class="hsk-pill hsk{l}">{h(hsk_level_label(l))}{" · " + h(pos) if i == 0 and pos else ""}</span>'
                    for i, l in enumerate(levels))
    return (f'<li data-pos="{h(groups)}"><a href="{url}"><span class="hl-head">{toned(simp, tone_classes, "zh-Hans")}</span>'
            f'<span class="hl-reading">{toned_reading(display, tone_classes)}</span><span class="hl-pos">{pills}</span>'
            f'<span class="hl-gloss">{h(gloss)}</span></a></li>')


def hsk_search_data(ds: Dataset) -> str:
    """The overview's catalogue (hsk_catalogue) for its search, filters and "Show more"."""
    return json.dumps(hsk_catalogue(ds), ensure_ascii=False, separators=(",", ":"))


def not_found_page() -> str:
    body = f"""<section class="hero"><h1>No page at this address</h1>
<p class="lede">The word may be written differently, or have changed in a newer edition of the dictionary.
Search for it instead.</p>{search_box(MODES["zh"])}</section>"""
    return page("/404", "Not found | Shenzhen Dictionary", "Page not found.", body, index=False)


# ---------------------------------------------------------------------------------------------
# Credits: read from the app's attribution catalogue (SET-040: one machine-readable source).


def _calls(text: str, name: str) -> list[str]:
    """Bodies of every `name(...)` call in Kotlin source, with nested parentheses balanced."""
    out, i = [], 0
    pattern = re.compile(r"\b" + name + r"\(")
    while (m := pattern.search(text, i)):
        depth, j, in_str = 1, m.end(), False
        while depth:
            c = text[j]
            if in_str:
                if c == "\\":
                    j += 1
                elif c == '"':
                    in_str = False
            elif c == '"':
                in_str = True
            elif c == "(":
                depth += 1
            elif c == ")":
                depth -= 1
            j += 1
        out.append(text[m.end():j - 1])
        i = j
    return out


def _strings(body: str, constants: dict[str, str]) -> list[str]:
    """Top-level string arguments (and named constants) in order, ignoring nested calls."""
    out, depth, i = [], 0, 0
    while i < len(body):
        c = body[i]
        if c == '"':
            j = i + 1
            while body[j] != '"':
                j += 2 if body[j] == "\\" else 1
            if depth == 0:
                out.append(body[i + 1:j].replace('\\"', '"'))
            i = j + 1
            continue
        if c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
        elif depth == 0 and body[i].isupper():
            word = re.match(r"[A-Z_]+\b", body[i:])
            if word and word.group(0) in constants:
                out.append(constants[word.group(0)])
                i += len(word.group(0))
                continue
        i += 1
    return out


def load_credits(catalogue: Path) -> dict[str, list[dict]]:
    text = catalogue.read_text(encoding="utf-8")
    constants = dict(re.findall(r'const val ([A-Z_]+) = "([^"]*)"', text))
    intro = re.search(r'AttributionIntro =\s*"([^"]*)"', text)

    def on_web(body: str) -> bool:
        m = re.search(r"setOf\(([^)]*AppPlatform[^)]*)\)", body)
        return not m or "WEB" in m.group(1)

    def section(start: str, end: str | None) -> str:
        a = text.index(start)
        return text[a:text.index(end, a)] if end else text[a:]

    groups = {}
    for title, start, end in (("Data sources", "DataSourceCredits", "ModelCredits"),
                              ("Recognition models and engines", "ModelCredits", "LibraryCredits")):
        items = []
        for body in _calls(section(start, end), "Credit"):
            if not on_web(body):
                continue
            name, role, licence = (_strings(body, constants) + ["", "", ""])[:3]
            links = [tuple(_strings(link, constants)[:2]) for link in _calls(body, "CreditLink")]
            match = re.search(r"match = listOf\(([^)]*)\)", body)
            exclude = re.search(r"exclude = listOf\(([^)]*)\)", body)
            items.append({"name": name, "role": role, "licence": licence, "links": links,
                          "match": re.findall(r'"([^"]*)"', match.group(1)) if match else [],
                          "exclude": re.findall(r'"([^"]*)"', exclude.group(1)) if exclude else []})
        groups[title] = items
    libraries = []
    for body in _calls(section("LibraryCredits", "internal fun resolveCredits"), "LibraryCredit"):
        if not on_web(body) or body.startswith('val '):
            continue
        name, version, role, licence, url = (_strings(body, constants) + [""] * 5)[:5]
        libraries.append({"name": name, "version": version, "role": role, "licence": licence, "url": url})
    groups["Libraries"] = libraries
    groups["_intro"] = intro.group(1) if intro else ""
    return groups


# What only these pages use, beside the app's own list (AttributionCatalog.kt).
WEB_LIBRARIES = [{"name": "Material Symbols", "version": "", "role": "Icons of these pages (outlined SVG paths)",
                  "licence": "Apache-2.0", "url": "https://github.com/google/material-design-icons"}]


def credits_page(credits: dict, sources: list[dict]) -> str:
    def version_of(item: dict) -> str:
        for src in sources:
            name = src.get("name", "").lower()
            if any(m in name for m in item.get("match", [])) and not any(x in name for x in item.get("exclude", [])):
                return " · ".join(x for x in (src.get("version"), (src.get("date") or "")[:10]) if x)
        return ""

    sections = []
    for title in ("Data sources", "Recognition models and engines"):
        cards = []
        for item in credits[title]:
            version = version_of(item)
            links = " · ".join(f'<a href="{h(url)}">{h(label)}</a>' for label, url in item["links"])
            cards.append(f'<li class="credit"><h3>{h(item["name"])}</h3><p>{h(item["role"])}</p>'
                         f'<p class="credit-meta"><span class="licence">{h(item["licence"])}</span>'
                         f'{"<span>" + h(version) + "</span>" if version else ""}</p>'
                         f'{"<p class=credit-links>" + links + "</p>" if links else ""}</li>')
        sections.append(f'<section class="section"><h2>{h(title)}</h2><ul class="credits">{"".join(cards)}</ul></section>')
    rows = "".join(
        f'<tr><td><a href="{h(lib["url"])}">{h(lib["name"])}</a></td><td>{h(lib["version"])}</td>'
        f'<td>{h(lib["role"])}</td><td>{h(lib["licence"])}</td></tr>' for lib in credits["Libraries"] + WEB_LIBRARIES)
    sections.append(f'<section class="section"><h2>Libraries</h2><div class="table-wrap"><table class="libs">'
                    f'<thead><tr><th>Library</th><th>Version</th><th>Role</th><th>Licence</th></tr></thead>'
                    f'<tbody>{rows}</tbody></table></div></section>')
    body = (f'<section class="hero"><h1>Data sources and libraries</h1>'
            f'<p class="lede">{h(credits["_intro"])}</p></section>{"".join(sections)}')
    return page("/credits", "Data sources and libraries | Shenzhen Dictionary",
                "The dictionaries, word lists, example sentences, stroke data, recognition models and libraries "
                "behind Shenzhen Dictionary, with their licences.", body, mode="")


# ---------------------------------------------------------------------------------------------
# Output


def page_file(root: Path, url: str) -> Path:
    return root / ("index.html" if url == "/" else url.strip("/") + ".html")


def write(root: Path, url: str, html: str) -> None:
    path = page_file(root, url)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(html, encoding="utf-8")


def word_urls(ds: Dataset) -> dict[str, list[str]]:
    """Every canonical word URL of a mode, by script: what the sitemaps list."""
    out: dict[str, list[str]] = {}
    for script in SCRIPTS:
        urls = out.setdefault(script, [])
        for (head, slug), entries in sorted(ds.groups(script).items()):
            url = word_url(ds.mode.code, script, head, slug)
            if canonical_word(ds, script, head, slug, entries) == url:
                urls.append(url)
    return out


def sitemaps(root: Path, lists: list[tuple[str, list[str], str]]) -> int:
    """One gzipped urlset per list of at most SITEMAP_LIMIT URLs, and the index; returns the URL count."""
    from urllib.parse import quote
    names, count = [], 0
    for name, urls, lastmod in lists:
        for part in range(0, max(1, len(urls)), SITEMAP_LIMIT):
            chunk = urls[part:part + SITEMAP_LIMIT]
            file = f"sitemap-{name}-{part // SITEMAP_LIMIT + 1}.xml.gz"
            body = ('<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
                    + "".join(f"<url><loc>{h(absolute(u))}</loc><lastmod>{lastmod}</lastmod></url>\n" for u in chunk)
                    + "</urlset>\n")
            # mtime=0: the same URLs give the same bytes, so an unchanged sitemap is hard-linked on deploy.
            (root / file).write_bytes(gzip.compress(body.encode("utf-8"), mtime=0))
            names.append(file)
            count += len(chunk)
    (root / "sitemap.xml").write_text(
        '<?xml version="1.0" encoding="UTF-8"?>\n<sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
        + "".join(f"<sitemap><loc>{SITE}/{n}</loc></sitemap>\n" for n in names) + "</sitemapindex>\n", encoding="utf-8")
    return count


def dataset_date(version: str, fallback: date) -> str:
    m = re.match(r"(\d{4})\.(\d{2})\.(\d{2})", version)
    return f"{m.group(1)}-{m.group(2)}-{m.group(3)}" if m else fallback.isoformat()


def copy_renderer(out: Path) -> None:
    """The renderer site/server.py runs from the live release (pages/_renderer/): this module, the
    server and the two pipeline helpers it imports, so each release renders word pages with its own
    templates and datasets."""
    dest = out / "_renderer"
    (dest / "szdict").mkdir(parents=True)
    (dest / "data").mkdir()
    for name in ("generate.py", "server.py", "practice_sheet.py", "sheet-logo.svg"):
        shutil.copy2(HERE / name, dest / name)
    for name in ("__init__.py", "enc.py", "roman.py"):
        shutil.copy2(ROOT / "pipeline" / "szdict" / name, dest / "szdict" / name)
    shutil.copy2(ROOT / "pipeline" / "data" / "pinyin_syllables.txt", dest / "data" / "pinyin_syllables.txt")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--data", type=Path, required=True, help="the release's data/ folder (datasets and packs)")
    parser.add_argument("--out", type=Path, required=True, help="the release's pages/ folder (replaced)")
    parser.add_argument("--today", type=date.fromisoformat, default=date.today(), help="the build date (Word of the Day)")
    args = parser.parse_args()

    started = time.monotonic()
    out = args.out
    if out.exists():
        shutil.rmtree(out)
    (out / "assets").mkdir(parents=True)
    for name in Assets.names:
        shutil.copy2(HERE / "assets" / name, out / "assets" / name)
    Assets.compute(out / "assets")
    copy_renderer(out)

    zh, yue = Dataset(args.data, MODES["zh"]), Dataset(args.data, MODES["yue"])
    today = args.today
    main_urls = []

    def put(url: str, html: str) -> None:
        write(out, url, html)
        main_urls.append(url)

    put("/", home_page(zh, today, zh.hsk_counts()))
    put("/yue", home_page(yue, today, {}))
    # /zh is the same page as / (the app writes /zh once Search is shown); it names / as canonical.
    shutil.copy2(page_file(out, "/"), page_file(out, "/zh"))
    put("/reading", reading_page(zh))
    put("/ocr", ocr_page(zh))
    put("/zh/hsk", hsk_index(zh))
    for level in HSK_LEVELS:
        put(f"/zh/hsk/{level}", hsk_level_page(zh, level))
    (out / "zh" / "hsk" / "words.json").write_text(hsk_search_data(zh), encoding="utf-8")
    sources = []
    for ds in (zh, yue):
        for src in json.loads(ds.meta.get("sources", "[]")):
            if src not in sources:
                sources.append(src)
    put("/credits", credits_page(load_credits(ATTRIBUTION), sources))
    write(out, "/404", not_found_page())

    lists = [("main", main_urls, today.isoformat())]
    for ds in (zh, yue):
        for script, urls in word_urls(ds).items():
            lists.append((f"{ds.mode.code}-{script}", urls, dataset_date(ds.version, today)))
    count = sitemaps(out, lists)
    (out / "robots.txt").write_text(
        "User-agent: *\nDisallow: /zh/search\nDisallow: /yue/search\nAllow: /\n\n"
        f"Sitemap: {SITE}/sitemap.xml\n", encoding="utf-8")
    (out / "pages.json").write_text(json.dumps({
        "built": today.isoformat(), "datasets": {"zh": zh.version, "yue": yue.version},
        "sitemap_urls": count, "assets": Assets.version}, indent=1) + "\n", encoding="utf-8")
    print(f"{len(main_urls)} pages and sitemaps of {count:,} URLs in {out} in {time.monotonic() - started:.0f} s")


if __name__ == "__main__":
    main()
