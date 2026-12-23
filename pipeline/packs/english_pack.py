"""Reading packs/english.db (contract/SCHEMA.md "packs/english.db"), and the rules its writer
(english.py) and its readers share. The site copies this file beside its renderer, so it uses the
standard library only. The app has the same rules in EnglishForms.kt and DictionaryStore.kt.
"""
from __future__ import annotations

import re
import sqlite3
import unicodedata
import zlib
from dataclasses import dataclass

BODY_BLOCK = 64              # rows per `body` block: block = en.id // 64
# Exchange codes of an inflected form, in the order they are written: past tense, past participle,
# present participle, third person singular, comparative, superlative, plural.
FORM_CODES = "pdi3rts"
BAND_STEPS = ((1, 0, 16), (2, 16, 48), (3, 48, 96), (0, 96, 256))    # band → its range of `use`

_APOSTROPHES = str.maketrans({"\u2019": "'", "`": "'"})
_LETTER_HYPHENS = re.compile(r"(?<=[^\W\d_])-+(?=[^\W\d_])")
_SPACES = re.compile(r"\s+")


def norm_key(word: str) -> str:
    """en.key: NFKC, lower case, ’ and ` folded to ', hyphens between letters and runs of white
    space folded to one space, trimmed; accents kept ("Seat-Belt" → "seat belt")."""
    s = unicodedata.normalize("NFKC", word).lower().translate(_APOSTROPHES)
    s = _LETTER_HYPHENS.sub(" ", s)
    return _SPACES.sub(" ", s).strip()


def order_codes(codes) -> str:
    codes = set(codes)
    return "".join(c for c in FORM_CODES if c in codes)


def inflate(blob: bytes, zdict: bytes) -> str:
    do = zlib.decompressobj(-15, zdict)
    return (do.decompress(blob) + do.flush()).decode()


_ENDING = {"p": "ed", "d": "ed", "i": "ing", "3": "s", "s": "s", "r": "er", "t": "est"}


def regular_forms(word: str, code: str) -> list[str]:
    """The regular spellings of an inflection, by rule number: 0 plain (banked, banks), 1 after a
    silent e (liked, liking) or -es, 2 y → i (tried, tries), 3 doubled consonant (stopped)."""
    end = _ENDING[code]
    y = word[:-1] + "i" if word.endswith("y") else word
    if code in "3s":
        return [word + "s", word + "es", y + "es"]
    silent = word[:-1] + "ing" if code == "i" and word.endswith("e") else word + end[1:]
    return [word + end, silent, y + end, word + word[-1:] + end]


def stems(key: str) -> list[str]:
    """Every key a regular form spelled `key` can belong to."""
    out = []

    def add(stem: str) -> None:
        if len(stem) > 1 and stem != key and stem not in out:
            out.append(stem)
    for end in ("ed", "ing", "er", "est", "es", "s"):
        if not key.endswith(end):
            continue
        base = key[:-len(end)]
        add(base)
        if end != "s":
            if end not in ("es",):
                add(base + "e")
                if len(base) > 2 and base[-1] == base[-2]:
                    add(base[:-1])
            if base.endswith("i"):
                add(base[:-1] + "y")
    return out


def decode_forms(word: str, forms: str | None) -> list[tuple[str, str]]:
    """(code, form) in the order of FORM_CODES."""
    rules, *spelled = (forms or "").split("/")
    out = [(rules[i], regular_forms(word, rules[i])[int(rules[i + 1])]) for i in range(0, len(rules), 2)]
    out += [(x[0], x[2:]) for x in spelled]
    return sorted(out, key=lambda x: FORM_CODES.index(x[0]))


def band_of_use(use: int) -> int:
    return next(b for b, lo, hi in BAND_STEPS if lo <= use < hi)


@dataclass(frozen=True)
class EnglishEntry:
    id: int
    key: str
    word: str
    use: int
    phon: str | None
    forms: tuple[tuple[str, str], ...]
    lines: tuple[str, ...]

    @property
    def band(self) -> int:
        return band_of_use(self.use)


class EnglishReader:
    """Reads packs/english.db (also used by the site)."""

    def __init__(self, db: sqlite3.Connection):
        self.db = db
        self.zdict = db.execute("SELECT dict FROM body_dict WHERE id = 1").fetchone()[0]

    def headwords(self, key: str) -> list[EnglishEntry]:
        """The entries with exactly this key, the most useful first."""
        rows = self.db.execute("SELECT id, key, word, use, phon, forms FROM en WHERE key = ? ORDER BY id", (key,)).fetchall()
        return [EnglishEntry(i, k, w or k, use, phon, tuple(decode_forms(w or k, forms)), self.lines(i))
                for i, k, w, use, phon, forms in rows]

    def lines(self, entry_id: int) -> tuple[str, ...]:
        blob = self.db.execute("SELECT data FROM body WHERE block = ?", (entry_id // BODY_BLOCK,)).fetchone()[0]
        text = inflate(blob, self.zdict).split("\0")[entry_id % BODY_BLOCK]
        return tuple(line for line in text.split("\n") if line.strip())

    def lemmas(self, key: str) -> list[tuple[EnglishEntry, str]]:
        """(entry, codes) of the headwords `key` is an inflected form of, the most useful first."""
        given = dict(self.db.execute("SELECT head, form FROM en_form WHERE key = ?", (key,)).fetchall())
        out = []
        for head in {*stems(key), *given}:
            for n, e in enumerate(self.headwords(head)):
                codes = order_codes(c for c, form in e.forms if norm_key(form) == key)
                if n == 0 and given.get(head):
                    codes = given[head]
                if codes:
                    out.append((e, codes))
        return sorted(out, key=lambda x: (x[0].use, x[0].id))

    def most_useful(self, limit: int) -> list[str]:
        return [w for (w,) in self.db.execute("SELECT ifnull(word, key) FROM en ORDER BY use, id LIMIT ?", (limit,))]
