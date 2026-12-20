"""The English → Chinese pack (contract/SCHEMA.md "packs/english.db", docs/07-data.md DATA-174…DATA-179).

Pure logic, used by build_packs.py (`--only english`): reading ECDICT, the usefulness order, the
key and phonetic normalisation, the bodies and the preset dictionary, and writing one SQLite file
with the first N rows. wordfreq is imported only by `zipf_scores`, so the tests can import the
normalisation helpers without it.
"""
from __future__ import annotations

import csv
import re
import sqlite3
import unicodedata
import zlib
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

WORDFREQ_VERSION = "3.1.1"   # keep equal to the pin in build_packs.py's PEP 723 header
BUDGET_BYTES = 20_000_000    # gzip -9 of the finished file (DATA-178)
DICT_SIZE = 32768            # preset DEFLATE dictionary (the window size)
DICT_TRAIN_ROWS = 300_000    # bodies of the first rows the dictionary is trained on (independent of N)

# Exchange codes of an inflected form, in the order they are written: past tense, past participle,
# present participle, third person singular, comparative, superlative, plural.
FORM_CODES = "pdi3rts"
UNRANKED = 10 ** 7

csv.field_size_limit(1 << 30)


# ------------------------------------------------------------------------------------------------
# normalisation (the app does the same to a query)
# ------------------------------------------------------------------------------------------------

_APOSTROPHES = str.maketrans({"\u2019": "'", "`": "'"})
_LETTER_HYPHENS = re.compile(r"(?<=[^\W\d_])-+(?=[^\W\d_])")
_SPACES = re.compile(r"\s+")


def norm_key(word: str) -> str:
    """en_key.key: NFKC, lower case, ’ and ` folded to ', hyphens between letters and runs of white
    space folded to one space, trimmed; accents kept ("Seat-Belt" → "seat belt")."""
    s = unicodedata.normalize("NFKC", word).lower().translate(_APOSTROPHES)
    s = _LETTER_HYPHENS.sub(" ", s)
    return _SPACES.sub(" ", s).strip()


_PHON = str.maketrans({"ә": "ə", "'": "ˈ", ",": "ˌ", ":": "ː", "/": None})


def norm_phon(phonetic: str) -> str | None:
    """IPA as the app shows it: ECDICT's ASCII stress marks and length colon replaced, no slashes."""
    s = phonetic.translate(_PHON).strip()
    return s or None


def translation_lines(translation: str) -> list[str]:
    """ECDICT writes line breaks as the two characters backslash-n: split, trim, drop empty lines."""
    t = translation.replace("\\r", "")
    return [line.strip() for line in t.split("\\n") if line.strip()]


def parse_exchange(exchange: str) -> dict[str, str]:
    out: dict[str, str] = {}
    for part in exchange.split("/"):
        code, sep, value = part.partition(":")
        if sep and value.strip():
            out.setdefault(code.strip(), value.strip())
    return out


def order_codes(codes) -> str:
    return "".join(c for c in FORM_CODES if c in set(codes))


def intval(s: str) -> int:
    try:
        return int(s)
    except ValueError:
        return 0


def band(rank: int | None) -> int:
    if not rank:
        return 0
    return 1 if rank <= 1000 else 2 if rank <= 5000 else 3 if rank <= 20000 else 0


# ------------------------------------------------------------------------------------------------
# source rows
# ------------------------------------------------------------------------------------------------

@dataclass
class Row:
    word: str
    key: str
    rank: int | None          # frq, else bnc; None when unranked
    listed: bool              # ranked, Collins/Oxford or exam tag (category 0)
    phon: str | None
    pos: str | None
    exchange: dict[str, str]
    lines: list[str]
    score: float = 0.0        # wordfreq Zipf with the phrase penalties
    raw_zipf: float = 0.0


def read_rows(ecdict_csv: Path, stardict_csv: Path) -> tuple[list[Row], dict]:
    """Every ecdict.csv row with a translation; part of speech from stardict.csv, and its exchange
    where ecdict.csv has none."""
    base = []
    with open(ecdict_csv, encoding="utf-8", newline="") as fh:
        for r in csv.DictReader(fh):
            base.append(r)
    words = {r["word"] for r in base}
    extra: dict[str, tuple[str, str]] = {}
    with open(stardict_csv, encoding="utf-8", newline="") as fh:
        reader = csv.reader(fh)
        head = next(reader)
        iw, ip, ix = head.index("word"), head.index("pos"), head.index("exchange")
        for rec in reader:
            if len(rec) > ix and rec[iw] in words:
                extra.setdefault(rec[iw], (rec[ip], rec[ix]))
    rows, dropped, ex_filled = [], 0, 0
    for r in base:
        lines = translation_lines(r["translation"])
        if not lines:
            dropped += 1
            continue
        pos, ex_full = extra.get(r["word"], ("", ""))
        ex = r["exchange"].strip()
        if not ex and ex_full.strip():
            ex = ex_full.strip()
            ex_filled += 1
        rank = intval(r["frq"]) or intval(r["bnc"]) or None
        rows.append(Row(
            word=r["word"], key=norm_key(r["word"]), rank=rank,
            listed=bool(rank or r["collins"].strip() or r["oxford"].strip() or r["tag"].strip()),
            phon=norm_phon(r["phonetic"]), pos=(pos.strip() or r["pos"].strip() or None),
            exchange=parse_exchange(ex), lines=lines))
    stats = {"source_rows": len(base), "dropped_empty_translation": dropped,
             "stardict_matched": sum(1 for r in base if r["word"] in extra),
             "exchange_filled_from_stardict": ex_filled}
    return rows, stats


# ------------------------------------------------------------------------------------------------
# usefulness order (DATA-177)
# ------------------------------------------------------------------------------------------------

FUNCTION_WORDS = frozenset(
    "a an the to of and or in on at for with by from as is be are was were it that this these those i "
    "you he she we they not no so do does did have has had will would can could may might must shall "
    "should there here what who how when where why which out up off over into about than then".split())
_TOKENS = re.compile(r"[\s\-]+")
_FIELD = re.compile(r"^\[[^\]]+\]")
_PLAIN_WORD = re.compile(r"[a-z]+(-[a-z]+)*")
KIND_ORDER = {"word": 0, "phrase": 1, "form": 2, "name": 3, "other": 4, "technical": 5}


def phrase_score(text: str, raw: float) -> float:
    """A multiword entry counts 1.2 + 0.4·(n−2) Zipf lower, an all-function-word phrase 2 lower and
    one with "..." 3 lower; a phrase wordfreq has seen keeps at least 0.3."""
    toks = [t for t in _TOKENS.split(text) if t]
    if len(toks) < 2:
        return raw
    z = raw - (1.2 + 0.4 * (len(toks) - 2))
    if all(t.strip("'.") in FUNCTION_WORDS for t in toks):
        z -= 2.0
    if "..." in text:
        z -= 3.0
    return max(z, 0.3) if raw > 0 else 0.0


def zipf_scores(rows: list[Row]) -> str:
    """Fill Row.raw_zipf / Row.score from wordfreq; returns 'wordfreq <version>'."""
    import importlib.metadata

    from wordfreq import zipf_frequency

    version = importlib.metadata.version("wordfreq")
    if version != WORDFREQ_VERSION:
        raise SystemExit(f"wordfreq {version} is installed, the pack is ranked with {WORDFREQ_VERSION}")
    for r in rows:
        text = r.word.lower()
        try:
            raw = zipf_frequency(text, "en")
        except Exception:  # noqa: BLE001 - wordfreq rejects some strings; they count as never seen
            raw = 0.0
        r.raw_zipf = raw
        r.score = phrase_score(text, raw)
    return f"wordfreq {version}"


def kind(r: Row) -> str:
    """Tie order of the rows wordfreq never saw: words, phrases, inflected forms, names, the rest,
    and last the rows whose every line is a field-labelled (technical) translation."""
    if all(_FIELD.match(line) and not line.startswith("[网络]") for line in r.lines):
        return "technical"
    if "0" in r.exchange and "1" in r.exchange:
        return "form"
    if r.word[:1].isupper():
        return "name"
    if " " in r.word:
        return "phrase"
    if _PLAIN_WORD.fullmatch(r.word):
        return "word"
    return "other"


def usefulness_key(r: Row):
    if r.listed:
        return (0, r.rank or UNRANKED, -r.score, 0, len(r.word), r.word)
    return (1, 0, -r.score, KIND_ORDER[kind(r)] if r.score == 0 else 0, len(r.word), r.word)


# ------------------------------------------------------------------------------------------------
# bodies and keys
# ------------------------------------------------------------------------------------------------

_TERM_SPLIT = re.compile(r"[,，;；]\s*")


def train_dictionary(texts: list[str], size: int = DICT_SIZE) -> bytes:
    """A preset dictionary of the most frequent lines and terms (count × length), least useful
    first, so the best material sits nearest the data (the cheapest distances)."""
    counts: Counter[str] = Counter()
    for t in texts:
        for line in t.split("\n"):
            counts[line] += 1
            for term in _TERM_SPLIT.split(line):
                if term and term != line:
                    counts[term] += 1
    scored = sorted(((c - 1) * len(s.encode()), s) for s, c in counts.items() if c > 1)
    picked, total = [], 0
    for gain, s in reversed(scored):
        b = len(s.encode()) + 1
        if total + b > size:
            continue
        picked.append(s)
        total += b
        if total >= size - 2:
            break
    return "\n".join(reversed(picked)).encode()[-size:]


def deflate(text: str, zdict: bytes) -> bytes:
    co = zlib.compressobj(9, zlib.DEFLATED, -15, 9, zlib.Z_DEFAULT_STRATEGY, zdict)
    return co.compress(text.encode()) + co.flush()


def inflate(blob: bytes, zdict: bytes) -> str:
    do = zlib.decompressobj(-15, zdict)
    return (do.decompress(blob) + do.flush()).decode()


def forms_of(r: Row) -> list[tuple[str, str]]:
    """(code, form) of this headword's own inflections, the headword itself left out."""
    return [(c, r.exchange[c]) for c in FORM_CODES
            if c in r.exchange and norm_key(r.exchange[c]) != r.key]


def lemma_of(r: Row) -> tuple[str | None, str | None]:
    lemma = r.exchange.get("0")
    if not lemma or norm_key(lemma) == r.key:
        return None, None
    return lemma, order_codes(r.exchange.get("1", "")) or None


def form_keys(rows: list[Row]) -> dict[tuple[str, int], str]:
    """kind-1 keys over every row (id = position + 1): (form key, id of its headword) → merged codes.
    From the headword's own exchange, and from every inflected-form row naming it as its lemma."""
    first_by_key: dict[str, int] = {}
    by_word: dict[str, int] = {}
    for i, r in enumerate(rows, 1):
        first_by_key.setdefault(r.key, i)
        by_word.setdefault(r.word, i)
    out: dict[tuple[str, int], set[str]] = {}
    for i, r in enumerate(rows, 1):
        for code, form in forms_of(r):
            out.setdefault((norm_key(form), i), set()).add(code)
    for r in rows:
        lemma, codes = lemma_of(r)
        if not lemma or not codes:
            continue
        target = by_word.get(lemma) or first_by_key.get(norm_key(lemma))
        if target and rows[target - 1].key != r.key:
            out.setdefault((r.key, target), set()).update(codes)
    return {k: order_codes(v) for k, v in out.items() if order_codes(v)}


# ------------------------------------------------------------------------------------------------
# the file
# ------------------------------------------------------------------------------------------------

SCHEMA = """
CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL);
CREATE TABLE en(id INTEGER PRIMARY KEY, word TEXT NOT NULL, rank INTEGER, band INTEGER NOT NULL,
  phon TEXT, pos TEXT, forms TEXT, lemma TEXT, lemma_forms TEXT, body BLOB NOT NULL);
CREATE TABLE en_key(key TEXT NOT NULL, id INTEGER NOT NULL, kind INTEGER NOT NULL, form TEXT,
  PRIMARY KEY(key, kind, id)) WITHOUT ROWID;
"""


def write_rows(db: sqlite3.Connection, rows: list[Row], bodies: list[bytes], zdict: bytes,
               fkeys: dict[tuple[str, int], str], n: int) -> int:
    for statement in SCHEMA.split(";"):  # not executescript(): it would commit the open transaction
        if statement.strip():
            db.execute(statement)
    db.execute("INSERT INTO body_dict VALUES(1, ?)", (zdict,))
    db.executemany("INSERT INTO en VALUES(?,?,?,?,?,?,?,?,?,?)", (
        (i, r.word, r.rank, band(r.rank), r.phon, r.pos,
         "/".join(f"{c}:{f}" for c, f in forms_of(r)) or None, *lemma_of(r), bodies[i - 1])
        for i, r in enumerate(rows[:n], 1)))
    keys = {(r.key, 0, i): None for i, r in enumerate(rows[:n], 1)}
    for (key, i), codes in fkeys.items():
        if i <= n:
            keys[(key, 1, i)] = codes
    db.executemany("INSERT INTO en_key VALUES(?,?,?,?)", sorted(
        (k, i, kd, f) for (k, kd, i), f in keys.items()))
    return len(keys)


def gzip_size(path: Path) -> int:
    """Size of gzip -9 of the file (no stored name or time)."""
    co = zlib.compressobj(9, zlib.DEFLATED, 31)
    total = 0
    with open(path, "rb") as fh:
        while chunk := fh.read(1 << 20):
            total += len(co.compress(chunk))
    return total + len(co.flush())
