"""The English → Chinese pack (contract/SCHEMA.md "packs/english.db", docs/07-data.md DATA-174…DATA-179).

Pure logic, used by build_packs.py (`--only english`): reading ECDICT, the usefulness order, the
key and phonetic normalisation, the bodies and the preset dictionary, and writing one SQLite file. wordfreq is imported only by `zipf_scores`, so the tests can import the
normalisation helpers without it.

Steps: read ECDICT → order by usefulness → select (`select`) → apply the reviewed corrections and
clean the text (`tidy`) → write the compact file (`write_pack`), sorted by key, bodies in blocks,
regular inflections as rule numbers. Reading it, and what both sides share, is english_pack.py.
"""
from __future__ import annotations

import csv
import re
import sqlite3
import zlib
from collections import Counter
from dataclasses import dataclass, replace
from pathlib import Path

from english_pack import (BAND_STEPS, BODY_BLOCK, FORM_CODES, decode_forms, norm_key, order_codes,  # noqa: F401
                          regular_forms, stems)

WORDFREQ_VERSION = "3.1.1"   # keep equal to the pin in build_packs.py's PEP 723 header
BUDGET_BYTES = 5_000_000     # gzip -9 of the finished file may not exceed this (DATA-178)
DICT_SIZE = 32768            # preset DEFLATE dictionary (the window size)
GENERAL_POSITION = 200_000   # DATA-178: general rows are kept up to this place in the usefulness order

UNRANKED = 10 ** 7

csv.field_size_limit(1 << 30)


# ------------------------------------------------------------------------------------------------
# normalisation (the app does the same to a query)
# ------------------------------------------------------------------------------------------------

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


def forms_of(r: Row) -> list[tuple[str, str]]:
    """(code, form) of this headword's own inflections, the headword itself left out."""
    return [(c, r.exchange[c]) for c in FORM_CODES
            if c in r.exchange and norm_key(r.exchange[c]) != r.key]


def lemma_of(r: Row) -> tuple[str | None, str | None]:
    lemma = r.exchange.get("0")
    if not lemma or norm_key(lemma) == r.key:
        return None, None
    return lemma, order_codes(r.exchange.get("1", "")) or None


# ------------------------------------------------------------------------------------------------
# selection and clean-up (DATA-174, DATA-178)
# ------------------------------------------------------------------------------------------------

_HAN = re.compile("[\u3007\u3400-\u9fff\uf900-\ufaff\U00020000-\U000323af]")
_BROKEN = re.compile("[\ufffd\ue000-\uf8ff\x00-\x08\x0b-\x1f]")
_MARKER = re.compile(r"\s*(?:\[[^\]]+\]|(?:n|v|vt|vi|a|adj|adv|prep|conj|pron|int|interj|num|art|aux|abbr|pl|suf|pref)\.(?:\s*&)?)\s*")
_NAME_LINE = re.compile(r"^\[人名\]|(?:男子名|女子名|姓氏|人名|姓)[）)]?$")
_POINTER = re.compile(r"^(?:[a-z]+\.\s*)*[=＝]\s*(.+?)(?:\s*\(\d+\))?$")
_ARTICLE = re.compile(r"^(?:to|a|an|the) ")


def split_terms(text: str) -> list[tuple[str, str]]:
    """(term, separator after it) of a line without its markers, split at , ， ; ； outside brackets."""
    out, start, depth = [], 0, 0
    for i, c in enumerate(text):
        if c in "(（":
            depth += 1
        elif c in ")）":
            depth = max(0, depth - 1)
        elif c in ",，;；" and depth == 0:
            out.append((text[start:i].strip(), c))
            start = i + 1
    out.append((text[start:].strip(), ""))
    return [(t, sep) for t, sep in out if t]


def split_marker(line: str) -> tuple[str, str]:
    """A line's leading part-of-speech and field markers, and the rest."""
    end = 0
    while m := _MARKER.match(line, end):
        end = m.end()
    return line[:end].strip(), line[end:].strip()


def clean_lines(lines: list[str]) -> list[str]:
    """The lines without terms that hold a broken character, and without repeated terms: a term is
    dropped when its own part of speech already has it, and from a field-labelled or unlabelled line
    when any line above has it. A line that loses nothing stays as the source wrote it."""
    out, seen_any, seen = [], set(), {}
    for line in lines:
        marker, rest = split_marker(line)
        terms = split_terms(rest)
        labelled = bool(marker) and not marker.startswith("[")
        have = seen.setdefault(marker, set()) if labelled else seen_any
        kept, here = [], set()
        for term, sep in terms:
            if _BROKEN.search(term) or term in have or term in here or (labelled and term in seen.get("", ())):
                continue
            here.add(term)
            kept.append((term, sep))
        seen_any |= here
        seen.setdefault(marker, set()).update(here)
        if not kept:
            continue
        if len(kept) == len(terms):
            out.append(line)
        else:
            text = "".join(t + ({",": ", ", ";": "; "}.get(sep, sep) if i < len(kept) - 1 else "")
                           for i, (t, sep) in enumerate(kept))
            out.append(f"{marker} {text}".strip())
    return out


def gloss_terms(sources: list[Path]) -> set[str]:
    """Keys of the English meanings in the Chinese dictionaries (CC-CEDICT format): what a user can
    meet in the app as a definition, so an English entry for it is worth its bytes."""
    out = set()
    for path in sources:
        with open(path, encoding="utf-8") as fh:
            for line in fh:
                if line.startswith("#") or "/" not in line:
                    continue
                for part in re.split(r"[/;]", re.sub(r"\([^)]*\)", "", line[line.index("/"):])):
                    if key := norm_key(part):
                        out.add(_ARTICLE.sub("", key))
    return out


def read_corrections(path: Path) -> list[tuple[str, str, str | None, list[str]]]:
    """(op, word, phon, lines) of sources-pinned/english/corrections.tsv."""
    out = []
    for line in path.read_text("utf-8").splitlines():
        if not line or line.startswith("#") or line.startswith("op\t"):
            continue
        op, word, phon, text = line.split("\t")
        if op not in ("set", "first"):
            raise SystemExit(f"{path.name}: unknown op {op!r}")
        out.append((op, word, phon or None, text.split(" / ")))
    return out


def resolve_pointers(rows: list[Row]) -> int:
    """A row that only says "= schoolchild" takes the translation of that headword; returns how many."""
    by_key: dict[str, Row] = {}
    for r in rows:
        by_key.setdefault(r.key, r)
    n = 0
    for r in rows:
        if len(r.lines) == 1 and not _HAN.search(r.lines[0]) and (m := _POINTER.match(r.lines[0])):
            target = by_key.get(norm_key(m[1]))
            if target and target is not r and any(_HAN.search(line) for line in target.lines):
                r.lines = list(target.lines)
                n += 1
    return n


def select(rows: list[Row], glosses: set[str], pinned: set[str]) -> tuple[list[Row], dict]:
    """The rows worth shipping, in usefulness order (DATA-178). `rows` is the whole ordered source."""
    heads: dict[str, set[str]] = {}
    for key, i in form_keys(rows):
        heads.setdefault(key, set()).add(rows[i - 1].key)
    stats: Counter[str] = Counter()
    kept = []
    for place, r in enumerate(rows, 1):
        why = None
        if r.key not in pinned and not r.listed:
            technical = kind(r) == "technical"
            if r.key in glosses:
                pass
            elif all(line.startswith("[网络]") for line in r.lines):
                why = "web_translation_only"
            elif technical:
                why = "technical"
            elif place > GENERAL_POSITION:
                why = "rare"
        if why:
            stats["dropped_" + why] += 1
        else:
            kept.append(r)
    # "parliaments" leads to "parliament" without a row of its own, as long as that row is there.
    keys = {r.key for r in kept}
    out = [r for r in kept if r.listed or r.key in pinned or not lemma_of(r)[0]
           or not heads.get(r.key, set()) & keys]
    stats["dropped_form_of_another_row"] = len(kept) - len(out)
    return out, dict(stats)


def tidy(rows: list[Row], corrections) -> tuple[list[Row], dict]:
    """Merges spellings, applies the reviewed corrections and cleans the lines. Keeps the order."""
    stats: Counter[str] = Counter()
    by_key: dict[str, list[Row]] = {}
    for r in rows:
        by_key.setdefault(r.key, []).append(r)
    for op, word, phon, lines in corrections:
        key = norm_key(word)
        have = by_key.get(key)
        stats["corrections_" + op] += 1
        if op == "first" and not have:
            raise SystemExit(f"corrections.tsv: {word!r} is not in ECDICT; use set")
        if not have:
            stats["corrections_added"] += 1
            by_key[key] = [Row(word=word, key=key, rank=None, listed=False, phon=phon, pos=None,
                               exchange={}, lines=lines)]
        elif op == "set":
            first = have[0]
            by_key[key] = [replace(first, word=word, phon=phon or first.phon, lines=lines)]
        else:
            have[0] = replace(have[0], word=word, phon=phon or have[0].phon, lines=lines + have[0].lines)
    out = []
    for key, same in by_key.items():
        # Spellings of a phrase that differ in hyphens, spaces or capitals are one entry under the
        # most useful spelling; single words that differ in capitals (polish, Polish) stay apart.
        if len(same) > 1 and " " in key:
            stats["merged_spellings"] += len(same) - 1
            same = [replace(same[0], phon=next((r.phon for r in same if r.phon), None),
                            exchange=next((r.exchange for r in same if forms_of(r)), {}),
                            lines=[line for r in same for line in r.lines])]
        for r in same:
            lines = clean_lines(r.lines)
            stats["lines_cleaned"] += lines != r.lines
            if not any(_HAN.search(line) for line in lines):
                stats["dropped_no_chinese"] += 1
                continue
            word = r.word
            if re.fullmatch(r"(?!mc)[a-z]+", word) and all(_NAME_LINE.search(line) for line in lines):
                word = word.capitalize()
                stats["names_capitalised"] += 1
            out.append(replace(r, word=word, lines=lines))
    return out, dict(stats)


def form_keys(rows: list[Row]) -> dict[tuple[str, int], str]:
    """(form key, position + 1 of its headword) → merged codes, over every row: from the headword's
    own exchange, and from every inflected-form row naming it as its lemma."""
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
# regular inflections (rules: english_pack.py)
# ------------------------------------------------------------------------------------------------

def encode_forms(r: Row) -> str | None:
    """`en.forms`: regular inflections as code + rule number ("p0d0i030s0"), then the others spelled
    out, each after a slash ("i030s0/p:went/d:gone")."""
    rules, spelled = "", ""
    for code, form in forms_of(r):
        regular = regular_forms(r.word, code)
        if form in regular and r.key in stems(norm_key(form)):
            rules += f"{code}{regular.index(form)}"
        else:
            spelled += f"/{code}:{form}"
    return rules + spelled or None


# ------------------------------------------------------------------------------------------------
# the file
# ------------------------------------------------------------------------------------------------

SCHEMA = """
CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL);
CREATE TABLE en(key TEXT NOT NULL, id INTEGER NOT NULL, word TEXT, use INTEGER NOT NULL, phon TEXT,
  forms TEXT, PRIMARY KEY(key, id)) WITHOUT ROWID;
CREATE TABLE en_form(key TEXT NOT NULL, head TEXT NOT NULL, form TEXT, PRIMARY KEY(key, head)) WITHOUT ROWID;
CREATE TABLE body(block INTEGER PRIMARY KEY, data BLOB NOT NULL);
"""
def use_steps(rows: list[Row]) -> list[int]:
    """`en.use` of rows in usefulness order: 0 (most useful) … 255; its range gives the band."""
    places: dict[int, list[int]] = {0: [], 1: [], 2: [], 3: []}
    for i, r in enumerate(rows):
        places[band(r.rank)].append(i)
    out = [0] * len(rows)
    for b, lo, hi in BAND_STEPS:
        n = len(places[b])
        for j, i in enumerate(places[b]):
            out[i] = lo + j * (hi - lo) // n
    return out


def write_pack(db: sqlite3.Connection, rows: list[Row], fkeys: dict[tuple[str, str], str]) -> dict:
    """Writes `rows` (usefulness order). `fkeys`: (form key, key of its headword) → codes."""
    for statement in SCHEMA.split(";"):  # not executescript(): it would commit the open transaction
        if statement.strip():
            db.execute(statement)
    texts = ["\n".join(r.lines) for r in rows]
    zdict = train_dictionary(texts)
    db.execute("INSERT INTO body_dict VALUES(1, ?)", (zdict,))
    use = use_steps(rows)
    order = sorted(range(len(rows)), key=lambda i: (rows[i].key, i))
    own: dict[tuple[str, str], set[str]] = {}     # what the app finds from en.forms alone
    for i in order:
        r = rows[i]
        for code, form in decode_forms(r.word, encode_forms(r)):
            own.setdefault((norm_key(form), r.key), set()).add(code)
    db.executemany("INSERT INTO en VALUES(?,?,?,?,?,?)", (
        (rows[i].key, n, rows[i].word if rows[i].word != rows[i].key else None, use[i], rows[i].phon, encode_forms(rows[i]))
        for n, i in enumerate(order)))
    keys = {r.key for r in rows}
    irregular = []
    for (key, head), codes in sorted(fkeys.items()):
        if head not in keys or key == head:
            continue
        same = order_codes(own.get((key, head), ())) == codes
        if not same or head not in stems(key):
            irregular.append((key, head, None if same else codes))
    db.executemany("INSERT INTO en_form VALUES(?,?,?)", irregular)
    for start in range(0, len(order), BODY_BLOCK):
        db.execute("INSERT INTO body VALUES(?,?)", (
            start // BODY_BLOCK, deflate("\0".join(texts[i] for i in order[start:start + BODY_BLOCK]), zdict)))
    return {"en_form_rows": len(irregular), "body_blocks": -(-len(order) // BODY_BLOCK)}


def gzip_size(path: Path) -> int:
    """Size of gzip -9 of the file (no stored name or time)."""
    co = zlib.compressobj(9, zlib.DEFLATED, 31)
    total = 0
    with open(path, "rb") as fh:
        while chunk := fh.read(1 << 20):
            total += len(co.compress(chunk))
    return total + len(co.flush())
