"""The grammar pack (contract/SCHEMA.md "packs/grammar.db", docs/07-data.md DATA-217…DATA-219, PIPE-083).

HSK grammar points and the lessons that teach them, from pipeline/sources-pinned/grammar/ (copied by
pin_grammar.py). The Markdown of a lesson becomes a list of ready-made blocks here, so that neither
the app nor the site parses Markdown. Used by build_packs.py (`--only grammar`).
"""
from __future__ import annotations

import hashlib
import json
import re
import sqlite3
import unicodedata
import zlib
from collections import Counter, defaultdict
from pathlib import Path

from grammar_words import Sentences

PACK_VERSION = 1
DICT_SIZE = 32768
BOLD, ITALIC = 1, 2

# Inline words of the lessons that are not dictionary headwords: shown as plain text. Any other
# unresolved word stops the build.
PLAIN_WORDS = {"凭着", "一定要", "向东"}

# The syllabus names its categories in Chinese; the parser's English is not consistent between levels.
CATEGORIES = {
    "语素": "Morphemes", "词类": "Word classes", "短语": "Phrases", "固定格式": "Fixed patterns",
    "句子成分": "Parts of a sentence", "句子的类型": "Sentence types", "动作的态": "Aspect",
    "特殊表达法": "Special expressions", "语段（句群）": "Connected text",
}

LICENCES = {
    "CC-BY-NC-SA-3.0": ("CC BY-NC-SA 3.0", "https://creativecommons.org/licenses/by-nc-sa/3.0/"),
    "CC-BY-NC-SA-4.0": ("CC BY-NC-SA 4.0", "https://creativecommons.org/licenses/by-nc-sa/4.0/"),
    "CC-BY-SA-4.0": ("CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/"),
    "CC-BY-4.0": ("CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/"),
    "CC0-1.0": ("CC0 1.0", "https://creativecommons.org/publicdomain/zero/1.0/"),
}

SOURCE_NOTE_EDITS = [
    (r"\s+([.,;])", r"\1"),
    (r",? ?(?:licensed )?(?:under )?CC[- ]BY[-A-Z ]*4\.0(?: ?[:(]| ?;? see)? ?https?://[^\s)]+\)?", ""),
    (r"\s*(?:Dictionary (?:identities|keys)|CC-CEDICT keys)[^.]*4\.0[^.]*?(?:https?://\S+?)?\.(?=\s|$)", ""),
    (r"; (?:focused (?:corrections|changes)|translations/derivations)[^.;]*(?:processing evidence|recorded)[^.;]*", ""),
    (r"Changes are documented in source comparison; cited", "Cited"),
    (r"; generated closing practice documented separately", "; practice sentences added"),
    (r"\s*https?://creativecommons\.org\S+", ""),
    (r"(practice) and (?:CC-CEDICT identities \([^)]*\)\.|(?=The ))", r"\1. "),
    (r"(?:converted to|Markdown formatting and) (?:Markdown|exact dictionary identities added)", "reformatted, dictionary links added"),
    (r"(?:scripts and )?exact CC-CEDICT identities(?: and Traditional Chinese)? added", "both scripts and dictionary links added"),
    (r"the named author’s CC BY 4\.0 scholarly article", "the author’s article"),
    (r"\s+([.,;])", r"\1"), (r";\.", "."), (r"([^.;:\s])\s+(?=(?:Changes|Cited)\b)", r"\1. "), (r"\.{2,}", "."),
    (r"\s{2,}", " "), (r"(?<=[^.])$", "."),
]

SCHEMA = """
CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL);
CREATE TABLE category(id INTEGER PRIMARY KEY, en TEXT NOT NULL, hans TEXT NOT NULL, hant TEXT NOT NULL);
CREATE TABLE point(id INTEGER PRIMARY KEY, level INTEGER NOT NULL, ord INTEGER NOT NULL,
  category INTEGER NOT NULL, hans TEXT NOT NULL, hant TEXT NOT NULL,
  gloss_en TEXT NOT NULL, gloss_hans TEXT NOT NULL, gloss_hant TEXT NOT NULL);
CREATE TABLE lesson(id TEXT PRIMARY KEY, slug TEXT NOT NULL, title TEXT NOT NULL, levels TEXT NOT NULL,
  body BLOB NOT NULL);
CREATE TABLE point_lesson(point INTEGER NOT NULL, ord INTEGER NOT NULL, lesson TEXT NOT NULL,
  PRIMARY KEY(point, ord)) WITHOUT ROWID;
CREATE INDEX point_lesson_lesson ON point_lesson(lesson);
CREATE TABLE word(key BLOB PRIMARY KEY, hans TEXT NOT NULL, hant TEXT NOT NULL) WITHOUT ROWID;
CREATE INDEX word_hans ON word(hans);
CREATE TABLE word_lesson(key BLOB NOT NULL, ord INTEGER NOT NULL, lesson TEXT NOT NULL,
  PRIMARY KEY(key, ord)) WITHOUT ROWID;
CREATE TABLE sentence_word(id INTEGER PRIMARY KEY, key BLOB NOT NULL);
"""


class GrammarError(ValueError):
    """An input the build must not ship: a broken link, an unknown category, stray markup."""


# ------------------------------------------------------------------------------------------------
# inline text: runs
# ------------------------------------------------------------------------------------------------

_WORD = re.compile(r"\{\{word\|([^|{}]*)\|([^|{}]*)\|([^|{}]*)\}\}")
_TOKEN = re.compile(r"\{\{word\|[^{}]*\}\}|\*{1,3}|https?://[^\s<>()\"“”，。]+[^\s<>()\"“”，。.,;:]")


def fold_reading(reading: str) -> str:
    """A numbered reading for comparison: lower case, every spelling of ü as v (`lu:3`, `lü3` → `lv3`)."""
    return " ".join(unicodedata.normalize("NFC", reading).lower().replace("u:", "v").replace("ü", "v").split())


class Words:
    """Resolves (simplified, traditional, reading) to the natural key of the dictionary entry."""

    def __init__(self, entries):
        """`entries`: (traditional, simplified, cased reading, natural key hex) of every dictionary entry."""
        self.exact: dict[tuple[str, str, str], list[tuple[str, str]]] = defaultdict(list)
        self.trad_of: dict[str, str] = {}
        for trad, simp, cased, key in entries:
            self.exact[(simp, trad, fold_reading(cased))].append((cased, key))
            self.trad_of[key] = trad
        self.used: Counter[str] = Counter()

    def key(self, simp: str, trad: str, reading: str) -> str | None:
        found = self.exact.get((simp, trad, fold_reading(reading)))
        if not found:
            return None
        # 王 Wang2 (surname) and wang2: the spelling of the lesson decides, else the common word.
        same = [k for cased, k in found if cased.replace("ü", "u:") == reading.replace("ü", "u:")]
        lower = [k for cased, k in found if cased == cased.lower()]
        return (same or lower or [found[0][1]])[0]


def runs(text: str, words: Words, where: str) -> list[dict]:
    """Inline Markdown → runs: {"t": text, "s": style bits}, {"w": simplified, "h": traditional,
    "k": natural key, "s": …} for a dictionary word, {"t": label, "u": url} for a link."""
    out: list[dict] = []
    style = 0

    def add(run: dict) -> None:
        if style:
            run["s"] = style
        if out and "w" not in run and "u" not in run and "w" not in out[-1] and "u" not in out[-1] \
                and out[-1].get("s", 0) == style:
            out[-1]["t"] += run["t"]
        else:
            out.append(run)

    def plain(s: str) -> None:
        if s:
            add({"t": re.sub(r"\s+", " ", s.replace("\\|", "|"))})

    text = re.sub(r"\s*＋\s*", " + ", text.replace("\\|", "|"))
    pos = 0
    for m in _TOKEN.finditer(text):
        tok = m.group(0)
        if tok.startswith("*"):
            # `***a** b*` opens both and closes them one by one; an asterisk that opens nothing stays text.
            bits = {1: ITALIC, 2: BOLD, 3: BOLD | ITALIC}[len(tok)]
            if style & bits == 0 and "*" not in text[m.end():]:
                continue
            plain(text[pos:m.start()])
            style ^= bits
        elif tok.startswith("http"):
            plain(text[pos:m.start()])
            add({"t": re.sub(r"^https?://(www\.)?", "", tok).split("/")[0], "u": tok})
        else:
            plain(text[pos:m.start()])
            w = _WORD.fullmatch(tok)
            if not w:
                raise GrammarError(f"{where}: malformed word reference {tok}")
            simp, trad, reading = w.groups()
            key = words.key(simp, trad, reading)
            if key is None:
                if simp not in PLAIN_WORDS:
                    raise GrammarError(f"{where}: {simp} {trad} [{reading}] is not a dictionary entry")
                add({"w": simp, "h": trad})
            else:
                words.used[key] += 1
                add({"w": simp, "h": trad, "k": key})
        pos = m.end()
    plain(text[pos:])
    if style:
        raise GrammarError(f"{where}: unclosed emphasis in {text[:80]!r}")
    if out and "t" in out[0] and "u" not in out[0]:
        out[0]["t"] = out[0]["t"].lstrip()
    if out and "t" in out[-1] and "u" not in out[-1]:
        out[-1]["t"] = out[-1]["t"].rstrip()
    return [r for r in out if r.get("t") != "" or "w" in r]


def flat(rs: list[dict], field: str = "w") -> str:
    """The text of runs, words in simplified (`w`) or traditional (`h`)."""
    return "".join(r[field] if "w" in r else r["t"] for r in rs)


# ------------------------------------------------------------------------------------------------
# blocks
# ------------------------------------------------------------------------------------------------

REDUNDANT_HEADINGS = {"structure": "pat", "structures": "pat", "example": "ex", "examples": "ex"}
EXAMPLE_HEAD = ["Simplified", "Traditional", "Pinyin", "English"]
_PROSE = re.compile(r"\b(is|are|was|be|can|could|you|your|we|the|this|that|these|means?|says?|when|it|it's|its|if|"
                    r"use|used|using|becomes|meaning|there|usually|often|but|for example)\b", re.I)


def is_pattern(text: str) -> bool:
    """Whether a paragraph is a structure line ("Subj. + 把 + Obj.", "不是……，而是……") rather than prose."""
    bare = re.sub(r"\[[^\]]*\]|\([^)]*\)", "", text)
    if "+" in text:
        # "The Opposite of the Situation" names a slot; a sentence about a pattern has a verb.
        bare = re.sub(r"\b[Tt]he\b", "", bare)
        return not (_PROSE.search(bare) or len(text) > 160 or text.endswith(":") or "=" in text)
    if len(text) > 60 or _PROSE.search(bare) or text.endswith(":") or not re.search(r"[\u4e00-\u9fff]", text):
        return False
    words = len(re.findall(r"[A-Za-z]{3,}", bare))
    gap = re.search(r"…|⋯|\.\.\.", text)
    slot = re.search(r"(?<![A-Za-z])[ABXYxyz](?![A-Za-z])", text)
    return bool(gap and words <= 6 or slot and words == 0)


def split_row(line: str) -> list[str]:
    cells = re.split(r"(?<!\\)\|", line.strip())
    return [c.strip() for c in cells[1:-1]]


def example(cells: list[str], where: str) -> list[str]:
    if len(cells) != 4 or not cells[0] or not cells[1]:
        raise GrammarError(f"{where}: an example needs its Chinese in both scripts: {cells}")
    return [re.sub(r"\*+", "", _WORD.sub(lambda m: m.group(1), c.replace("\\|", "|"))) for c in cells]


def blocks(markdown: str, words: Words, where: str) -> list[dict]:
    """Lesson Markdown → blocks: h (heading, `l` 1–3), p, pat (structure line), ex (example sentences,
    `bad` for incorrect ones), tab (other tables), ul / ol."""
    out: list[dict] = []
    lines = markdown.split("\n")
    i = 0
    bad = None      # set by "Incorrect example:" / "Correct example:" for the table that follows
    while i < len(lines):
        line = lines[i].rstrip()
        if not line.strip():
            i += 1
            continue
        if line.startswith("#"):
            level = len(line) - len(line.lstrip("#"))
            out.append({"b": "h", "l": max(1, min(3, level - 2)), "r": runs(line.lstrip("#").strip(), words, where)})
            i += 1
        elif line.startswith("|"):
            rows = []
            while i < len(lines) and lines[i].startswith("|"):
                rows.append(split_row(lines[i]))
                i += 1
            head, rows = rows[0], rows[2:]
            if head == EXAMPLE_HEAD:
                block = {"b": "ex", "x": [example(r, where) for r in rows]}
                if bad:
                    block["bad"] = 1
                out.append(block)
            else:
                if any(len(r) != len(head) for r in rows):
                    raise GrammarError(f"{where}: uneven table {head}")
                # Columns the source left empty in every row, heading included, carry nothing.
                keep = [c for c in range(len(head)) if head[c] or any(r[c] for r in rows)]
                out.append({"b": "tab", "h": [runs(head[c], words, where) for c in keep],
                            "c": [[runs(r[c], words, where) for c in keep] for r in rows]})
            bad = None
        elif re.match(r"\s*([-*]|\d+\.) ", line):
            ordered = not re.match(r"\s*[-*] ", line)
            items = []
            while i < len(lines) and (m := re.match(r"\s*([-*]|\d+\.) (.*)", lines[i])):
                items.append(runs(m.group(2), words, where))
                i += 1
            out.append({"b": "ol" if ordered else "ul", "i": items})
        else:
            i += 1
            label = line.strip().lower()
            if label in ("incorrect example:", "correct example:"):
                bad = label.startswith("incorrect")
                continue
            rs = runs(line, words, where)
            out.append({"b": "pat" if is_pattern(flat(rs)) else "p", "r": rs})
    # "Structure" over a structure line and "Examples" over example sentences repeat what the block shows.
    return [b for n, b in enumerate(out)
            if not (b["b"] == "h" and n + 1 < len(out)
                    and out[n + 1]["b"] == REDUNDANT_HEADINGS.get(flat(b["r"]).lower()))]


# ------------------------------------------------------------------------------------------------
# lessons and points
# ------------------------------------------------------------------------------------------------

def level_number(level: str) -> int:
    return 7 if level == "7-9" else int(level)


def source_runs(lesson: dict, words: Words) -> list[dict]:
    """The attribution under a lesson, in one consistent wording: title, author, licence, changes."""
    src, note = lesson["source"], lesson["source"]["licence_note"]
    name, url = LICENCES[src["licence"]]
    if lesson["author"].startswith("Original editorial draft"):
        raise GrammarError(f"{lesson['lesson_id']}: written by AI, not for the app (pin_grammar.py leaves these out)")
    if "AllSet" in lesson["author"]:
        title = re.search(r"Grammar Wiki, “(.+?)”,? (?:licensed|under|CC)|Grammar Wiki, (.+?)\.? https?:", note)
        out = [{"t": "Adapted from "}]
        if title:
            out += [{"t": f"“{(title.group(1) or title.group(2)).strip()}”", "u": src["url"]}, {"t": f", {lesson['author']}"}]
        else:
            out += [{"t": lesson["author"], "u": src["url"]}]
        out += [{"t": ", licensed "}, {"t": name, "u": url}]
        changes = ["Traditional characters and dictionary links added"]
        if "corrections" in note or "source fixes" in note:
            changes.append("text corrected")
        if "AI assistance" in note:
            changes.append("a short section written with AI assistance")
        return out + [{"t": f". Changes: {', '.join(changes)}."}]
    # Scholarly sources differ in what was taken and changed: their own note, after a link to the work,
    # without its references to the parser's records and to CC-CEDICT (credited in the app's own list).
    for pattern, new in SOURCE_NOTE_EDITS:
        note = re.sub(pattern, new, note)
    return [{"t": lesson["author"].replace(" • ", ", "), "u": src["url"]}, {"t": ", licensed "}, {"t": name, "u": url},
            {"t": ". "}] + runs(note, words, lesson["lesson_id"])


def slug_of(title: list[dict], reading_of) -> str:
    """`Using 把 sentences` → `using-ba-sentences`: words as toneless pinyin, ASCII, at most 60 characters."""
    text = "".join(f" {reading_of(r['w'], r['h'])} " if "w" in r else r["t"] for r in title)
    text = unicodedata.normalize("NFKD", text.replace("'", "").replace("’", "")).encode("ascii", "ignore").decode().lower()
    out = ""
    for part in re.findall(r"[a-z0-9]+", text):
        if len(out) + len(part) + 1 > 60:
            break
        out += ("-" if out else "") + part
    return out or "lesson"


SUPERSCRIPT = str.maketrans("0123456789", "⁰¹²³⁴⁵⁶⁷⁸⁹")


# Forms the syllabus's Traditional text uses where the dictionary's headwords have the other one.
TRADITIONAL_VARIANTS = str.maketrans("裏爲", "裡為")


def point_title(text: str) -> str:
    """The syllabus's wording without its sub-item number, sense numbers raised: `（2）向1` → `向¹`."""
    text = re.sub(r"(^|(?<=：))（\d+）", "", text.strip().replace("\n", " "))
    text = re.sub(r"(?<=[\u4e00-\u9fff）])\d(?!\d)", lambda m: m.group(0).translate(SUPERSCRIPT), text)
    return text.replace(",", "，").translate(TRADITIONAL_VARIANTS)


def load(folder: Path) -> tuple[list[dict], list[dict], dict[str, str]]:
    def rows(name):
        # The half-width arrow and the zero-width space of a few sources are in none of the app's fonts.
        text = (folder / name).read_text("utf-8").replace("\uffeb", "\u2192").replace("\u200b", "")
        return [json.loads(line) for line in text.splitlines()]
    glosses = dict(line.split("\t") for line in (folder / "point_glosses.tsv").read_text("utf-8").splitlines()
                   if line and not line.startswith("#"))
    return rows("lessons.jsonl"), rows("points.jsonl"), glosses


def deflate(data: bytes, zdict: bytes) -> bytes:
    c = zlib.compressobj(9, zlib.DEFLATED, -15, 9, zdict=zdict) if zdict else zlib.compressobj(9, zlib.DEFLATED, -15, 9)
    return c.compress(data) + c.flush()


def inflate(blob: bytes, zdict: bytes) -> bytes:
    d = zlib.decompressobj(-15, zdict=zdict)
    return d.decompress(blob) + d.flush()


def train_dictionary(bodies: list[bytes]) -> bytes:
    """Preset DEFLATE dictionary: the pieces shared by the most lessons, most valuable last (nearest)."""
    seen: Counter[bytes] = Counter()
    for b in bodies:
        seen.update(set(re.findall(rb'\{[^{}]{6,160}\}|"[^"]{8,80}"', b)))
    pieces = sorted((n * len(p), p) for p, n in seen.items() if n > 2)
    out, size = [], 0
    for _, p in reversed(pieces):
        if size + len(p) > DICT_SIZE:
            break
        out.append(p)
        size += len(p)
    return b"".join(reversed(out))


def compact(obj) -> str:
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"))


def mark_words(bodies: dict[str, dict], sentences: Sentences) -> list[str]:
    """Adds its words to every example sentence but the incorrect ones, as a fifth element: characters
    since the word before, length and number for each word, the number 0 for one without a dictionary entry. Returns the keys of the numbers from 1, the
    most frequent first."""
    found = []
    for i, body in bodies.items():
        for x in body["ex"] + [x for b in body["x"] if b["b"] == "ex" and not b.get("bad") for x in b["x"]]:
            words = sentences.words(*x[:3])
            if words is None:
                raise GrammarError(f"{i}: the Pinyin does not fit the sentence: {x[:3]}")
            found.append((x, words))
    counts = Counter(key for _, words in found for _, _, key in words if key)
    keys = sorted(counts, key=lambda k: (-counts[k], k))
    number = {key: n for n, key in enumerate(keys, 1)}
    for x, words in found:
        ends = [0] + [at + n for at, n, _ in words]
        x.append([v for end, (at, n, key) in zip(ends, words) for v in (at - end, n, number.get(key, 0))])
    return keys


def build(db: sqlite3.Connection, folder: Path, words: Words, sentences: Sentences) -> dict:
    """Writes the pack's tables into `db` and returns counts. Raises GrammarError on any broken input."""
    lessons, points, glosses = load(folder)
    by_id = {s["lesson_id"]: s for s in lessons}
    if len(by_id) != len(lessons):
        raise GrammarError("duplicate lesson ids")

    def words_of(lesson):
        for w in lesson["show_for_word_ids"]:
            key = words.key(w["simplified"], w["traditional"], w["pinyin"])
            if key is None:
                raise GrammarError(f"{lesson['lesson_id']}: word page {w} is not a dictionary entry")
            yield w["simplified"], key

    readings = {}
    for s in lessons:
        for simp, trad, reading in _WORD.findall(s["title"]):
            readings[(simp, trad)] = re.sub(r"\d", "", fold_reading(reading)).replace(" ", "")

    titles = {i: runs(s["title"], words, i) for i, s in by_id.items()}
    levels = {i: sorted({level_number(x) for x in s["hsk_levels"]}) for i, s in by_id.items()}
    bodies = {}
    for i, s in by_id.items():
        body = {
            "pat": [runs(p, words, i) for p in s["patterns"]],
            "x": blocks(s["explanation"], words, i),
            "ex": [example([e["zh-Hans"], e["zh-Hant"], e["pinyin"], e["translation"]], i) for e in s["examples"]],
            "see": [x for x in s["see_also"] if x in by_id and x != i],
            "src": source_runs(s, words),
        }
        if "{{" in compact(body):
            raise GrammarError(f"{i}: markup left in the text")
        bodies[i] = body
    sentence_keys = mark_words(bodies, sentences)
    bodies = {i: compact(body).encode() for i, body in bodies.items()}

    for statement in SCHEMA.split(";\n"):
        if statement.strip():
            db.execute(statement)
    zdict = train_dictionary([bodies[i] for i in sorted(bodies)])
    db.execute("INSERT INTO body_dict VALUES(1, ?)", (zdict,))
    db.executemany("INSERT INTO sentence_word VALUES(?,?)", [(n, bytes.fromhex(k)) for n, k in enumerate(sentence_keys, 1)])

    cats = {}
    for p in points:
        c = p["category"]
        if c["zh-Hans"] not in CATEGORIES:
            raise GrammarError(f"unknown category {c}")
        cats.setdefault(c["zh-Hans"], (len(cats) + 1, CATEGORIES[c["zh-Hans"]], c["zh-Hans"], c["zh-Hant"]))
    db.executemany("INSERT INTO category VALUES(?,?,?,?)", cats.values())

    taught = defaultdict(list)
    ids = {p["grammar_id"] for p in points}
    for i, s in by_id.items():
        for g in s["hsk_grammar_point_ids"]:
            if g not in ids:
                raise GrammarError(f"{i}: unknown grammar point {g}")
            taught[g].append(i)
    ords: Counter[int] = Counter()
    links = 0
    for p in points:
        g = p["grammar_id"]
        num, level = int(g.split("-")[1]), level_number(p["hsk_levels"][0])
        if g not in glosses:
            raise GrammarError(f"{g}: needs a description")
        # The lesson made for this level and this point first, wide overviews last.
        order = sorted(set(taught[g]), key=lambda i: (level not in levels[i], len(by_id[i]["hsk_grammar_point_ids"]), flat(titles[i])))
        sub = p["subcategory"] if p["subcategory"]["zh-Hans"] else p["category"]
        db.execute("INSERT INTO point VALUES(?,?,?,?,?,?,?,?,?)",
                   (num, level, ords[level], cats[p["category"]["zh-Hans"]][0], point_title(p["content"]["zh-Hans"]),
                    point_title(p["content"]["zh-Hant"]), glosses[g], sub["zh-Hans"], sub["zh-Hant"]))
        ords[level] += 1
        db.executemany("INSERT INTO point_lesson VALUES(?,?,?)", [(num, n, i) for n, i in enumerate(order)])
        links += len(order)

    slugs = {i: slug_of(titles[i], lambda w, h: readings[(w, h)]) for i in by_id}
    db.executemany("INSERT INTO lesson VALUES(?,?,?,?,?)",
                   [(i, slugs[i], compact(titles[i]), compact(levels[i]), deflate(bodies[i], zdict)) for i in sorted(by_id)])

    per_word, forms = defaultdict(dict), {}
    for i, s in by_id.items():
        for simp, key in words_of(s):
            in_title = any(r.get("w") == simp for r in titles[i])
            forms[key] = (simp, words.trad_of[key])
            per_word[key][i] = (not in_title, levels[i][0] if levels[i] else 99, flat(titles[i]))
    for key in sorted(per_word):
        db.execute("INSERT INTO word VALUES(?,?,?)", (bytes.fromhex(key), *forms[key]))
        order = sorted(per_word[key], key=per_word[key].get)
        db.executemany("INSERT INTO word_lesson VALUES(?,?,?)", [(bytes.fromhex(key), n, i) for n, i in enumerate(order)])
    return {"points": len(points), "points_by_level": {str(k): v for k, v in sorted(ords.items())},
            "points_without_lesson": sum(not taught[p["grammar_id"]] for p in points),
            "lessons": len(lessons), "point_lessons": links, "words": len(per_word),
            "word_lessons": sum(map(len, per_word.values())), "inline_words": len(words.used), "sentence_words": len(sentence_keys),
            "licences": dict(sorted(Counter(s["source"]["licence"] for s in lessons).items()))}


def input_sha256(folder: Path) -> str:
    h = hashlib.sha256()
    for name in ("lessons.jsonl", "points.jsonl", "point_glosses.tsv"):
        h.update((folder / name).read_bytes())
    return h.hexdigest()
