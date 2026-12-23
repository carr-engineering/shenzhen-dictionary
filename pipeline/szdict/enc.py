"""Primitive encodings of contract/SCHEMA.md."""
from __future__ import annotations

import json
import zlib


def varint(n: int) -> bytes:
    if n < 0:
        raise ValueError("varint must be unsigned")
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def read_varints(buf: bytes) -> list[int]:
    out, n, shift = [], 0, 0
    for b in buf:
        n |= (b & 0x7F) << shift
        if b & 0x80:
            shift += 7
        else:
            out.append(n)
            n, shift = 0, 0
    return out


def delta_list(ids) -> bytes:
    out = bytearray()
    prev = 0
    for i, v in enumerate(ids):
        out += varint(v if i == 0 else v - prev)
        prev = v
    return bytes(out)


def read_delta_list(buf: bytes) -> list[int]:
    out, acc = [], 0
    for i, v in enumerate(read_varints(buf)):
        acc = v if i == 0 else acc + v
        out.append(acc)
    return out


def plain_list(ids) -> bytes:
    return b"".join(varint(v) for v in ids)


def cjson(obj) -> str:
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"))


def zjson(obj, zdict: bytes | None = None) -> bytes:
    """Raw DEFLATE of compact JSON, with the dataset's preset dictionary when it has one."""
    if zdict:
        co = zlib.compressobj(9, zlib.DEFLATED, -15, 9, zlib.Z_DEFAULT_STRATEGY, zdict)
    else:
        co = zlib.compressobj(9, zlib.DEFLATED, -15)
    return co.compress(cjson(obj).encode("utf-8")) + co.flush()


def unzjson(buf: bytes, zdict: bytes | None = None):
    do = zlib.decompressobj(-15, zdict) if zdict else zlib.decompressobj(-15)
    return json.loads((do.decompress(buf) + do.flush()).decode("utf-8"))


def body_dict(con) -> bytes | None:
    """The preset dictionary stored in a dataset file (`body_dict`), or None."""
    try:
        row = con.execute("SELECT dict FROM body_dict ORDER BY id LIMIT 1").fetchone()
    except Exception:  # noqa: BLE001 - table absent
        return None
    return bytes(row[0]) if row else None


def derive_reading_tokens(canonical: str) -> tuple[tuple[str, ...], tuple[int, ...]]:
    """What the app derives from `reading_canonical` when `syllables` / `tones` are NULL (schema
    version 2): tokens split at spaces, a trailing digit being the tone."""
    syl, tones = [], []
    for raw in canonical.strip().split(" "):
        if not raw:
            continue
        if raw[-1].isdigit() and len(raw) > 1:
            syl.append(raw[:-1].lower().replace("u:", "ü").replace("v", "ü"))
            tones.append(int(raw[-1]))
        else:
            syl.append(raw.lower().replace("u:", "ü"))
            tones.append(0)
    return tuple(syl), tuple(tones)


# ------------------------------------------------------------------------------------------
# Compact bodies in blocks (schema version 3)

BODY_BLOCK = 64                       # entries per `body` row: block = entry id // 64
_SRC_OF_BLOCK = {"cantonese": "cccanto", "cantonese_adapted": "cccanto_adapted", "hsk_patch": "hsk_patch",
                 "unihan": "unihan"}
_marked: dict[str, str | None] = {}


def _display_of(canonical: str) -> str | None:
    """The Pinyin display the app renders for a canonical reading, None where it cannot be derived."""
    if canonical not in _marked:
        from .roman import parse_pinyin
        p = parse_pinyin(canonical) if canonical else None
        _marked[canonical] = p[0] if p and p[5] else None
    return _marked[canonical]


def _compact_ref(o: dict) -> dict:
    o = dict(o)
    if "c" in o:
        if o.get("d") is None:
            o["d"] = ""
        elif o["d"] == _display_of(o["c"]):
            del o["d"]
        if o.get("rom") is None:
            o["rom"] = ""
        elif o["rom"] == "pinyin":
            del o["rom"]
    if "tr" in o and o.get("si") == o["tr"]:
        del o["si"]
    if o.get("k") == "ref":
        del o["k"]
    return o


def _expand_ref(o: dict, segment: bool = True) -> dict:
    o = dict(o)
    if segment and "k" not in o:
        o["k"] = "ref"
    if "c" in o:
        if "d" not in o:
            o["d"] = _display_of(o["c"])
        elif o["d"] == "":
            del o["d"]
        if "rom" not in o:
            o["rom"] = "pinyin"
        elif o["rom"] == "":
            del o["rom"]
    if "tr" in o:
        o.setdefault("si", o["tr"])
    return o


def _seg_text(seg: list[dict]) -> str:
    return "".join(s["t"] if "t" in s else s.get("tr") or "" for s in seg)


def compact_body(body: dict) -> dict:
    """The stored form of an entry body: what `expand_compact_body` can derive is left out."""
    b = json.loads(cjson(body))
    senses, blocks = b.get("senses", []), b.get("blocks", [])
    pos = 0
    for i, blk in enumerate(blocks):
        src = _SRC_OF_BLOCK.get(blk["kind"])
        if src:
            for s in senses[blk["first"]:blk["first"] + blk["count"]]:
                if s.get("src") == src:
                    del s["src"]
                elif "src" not in s:
                    s["src"] = "cedict"
        if blk["label"] == "block_" + blk["kind"]:
            del blk["label"]
        if not blk["collapsed"]:
            del blk["collapsed"]
        groups = blk.get("readings", [])
        if len(groups) == 1 and (groups[0]["first"], groups[0]["count"]) == (blk["first"], blk["count"]):
            del groups[0]["first"], groups[0]["count"]
        for r in groups:
            if r["d"] == _display_of(r["c"]):
                del r["d"]
        end = blk["first"] + blk["count"]
        if blk["first"] == pos:
            del blk["first"]
        if i == len(blocks) - 1 and end == len(senses):
            del blk["count"]
        pos = end
    for o, key in [(s, "t") for s in senses] + ([(b["redirect"], "text")] if b.get("redirect") else []):
        if "seg" in o:
            if _seg_text(o["seg"]) == o[key]:
                del o[key]
            o["seg"] = [{"t": s["t"]} if s == {"k": "t", "t": s.get("t")} else _compact_ref(s) for s in o["seg"]]
    for n in b.get("notes", []):
        if n["label"] == n["kind"]:
            del n["label"]
        for k in ("reading", "extra"):
            if n.get(k) is None:
                n.pop(k, None)
        n["refs"] = [_compact_ref(r) for r in n["refs"]]
        if not n["refs"]:
            del n["refs"]
    for a in b.get("alt", []):
        if a["d"] == _display_of(a["c"]):
            del a["d"]
    if not senses:
        b.pop("senses", None)
    return b


def expand_compact_body(b: dict) -> dict:
    """Inverse of `compact_body` (what the app does when it decodes a body)."""
    b.setdefault("senses", [])
    senses, pos = b["senses"], 0
    for blk in b.get("blocks", []):
        blk.setdefault("first", pos)
        blk.setdefault("count", len(senses) - blk["first"])
        pos = blk["first"] + blk["count"]
        blk.setdefault("label", "block_" + blk["kind"])
        blk.setdefault("collapsed", False)
        for r in blk.get("readings", []):
            r.setdefault("d", _display_of(r["c"]))
            r.setdefault("first", blk["first"])
            r.setdefault("count", blk["count"])
        src = _SRC_OF_BLOCK.get(blk["kind"])
        if src:
            for s in senses[blk["first"]:pos]:
                if s.setdefault("src", src) == "cedict":
                    del s["src"]
    for o, key in [(s, "t") for s in senses] + ([(b["redirect"], "text")] if b.get("redirect") else []):
        if "seg" in o:
            o["seg"] = [{"k": "t", "t": s["t"]} if set(s) == {"t"} else _expand_ref(s) for s in o["seg"]]
            o.setdefault(key, _seg_text(o["seg"]))
    for n in b.get("notes", []):
        n.setdefault("label", n["kind"])
        n["refs"] = [_expand_ref(r, segment=False) for r in n.get("refs", [])]
        n.setdefault("reading", None)
        n.setdefault("extra", None)
    for a in b.get("alt", []):
        a.setdefault("d", _display_of(a["c"]))
    return b


def deflate(raw: bytes, zdict: bytes | None = None) -> bytes:
    co = (zlib.compressobj(9, zlib.DEFLATED, -15, 9, zlib.Z_DEFAULT_STRATEGY, zdict) if zdict
          else zlib.compressobj(9, zlib.DEFLATED, -15))
    return co.compress(raw) + co.flush()


def inflate(blob: bytes, zdict: bytes | None = None) -> bytes:
    do = zlib.decompressobj(-15, zdict) if zdict else zlib.decompressobj(-15)
    return do.decompress(blob) + do.flush()


def body_blocks(bodies: dict[int, dict]) -> dict[int, bytes]:
    """entry id -> body, as the text of each `body` row: one line of compact JSON per id of the block,
    an empty line for an id without an entry, trailing empty lines left out."""
    lines: dict[int, list[bytes]] = {}
    for i, body in sorted(bodies.items()):
        small = compact_body(body)
        if expand_compact_body(json.loads(cjson(small))) != body:
            raise ValueError(f"entry {i}: the compact body does not expand to the original")
        block = lines.setdefault(i // BODY_BLOCK, [])
        block.extend([b""] * (i % BODY_BLOCK - len(block)))
        block.append(cjson(small).encode("utf-8"))
    return {k: b"\n".join(v) for k, v in lines.items()}


def _block_bodies(block: int, blob: bytes, zdict: bytes | None):
    for i, line in enumerate(inflate(blob, zdict).split(b"\n")):
        if line:
            yield block * BODY_BLOCK + i, expand_compact_body(json.loads(line))


def _has_blocks(con) -> bool:
    return con.execute("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'body'").fetchone() is not None


def iter_bodies(con):
    """(entry id, body) of every entry in id order; reads schema versions 2 and 3."""
    zdict = body_dict(con)
    if not _has_blocks(con):
        for i, blob in con.execute("SELECT id, body FROM entry ORDER BY id"):
            yield i, unzjson(blob, zdict)
        return
    for block, blob in con.execute("SELECT block, data FROM body ORDER BY block"):
        yield from _block_bodies(block, blob, zdict)


def read_body(con, entry_id: int, zdict: bytes | None = None) -> dict | None:
    """The body of one entry; reads schema versions 2 and 3."""
    zdict = zdict or body_dict(con)
    if not _has_blocks(con):
        row = con.execute("SELECT body FROM entry WHERE id = ?", (entry_id,)).fetchone()
        return unzjson(row[0], zdict) if row else None
    row = con.execute("SELECT data FROM body WHERE block = ?", (entry_id // BODY_BLOCK,)).fetchone()
    return dict(_block_bodies(entry_id // BODY_BLOCK, row[0], zdict)).get(entry_id) if row else None


# ------------------------------------------------------------------------------------------
# Natural keys (schema version 3: derived, stored only where the derivation differs)

def derived_natural_key(trad: str, simp: str, canonical: str, display: str | None) -> bytes:
    """sha256(trad ' ' simp ' ' reading)[:8]. The reading is the canonical one, each token capitalised
    when the token of the stored display string at the same position starts with an upper-case letter."""
    import hashlib
    reading = canonical
    if display:
        tokens, shown = canonical.split(" "), display.split(" ")
        if len(tokens) == len(shown):
            reading = " ".join(t[:1].upper() + t[1:] if s[:1] != s[:1].lower() else t for t, s in zip(tokens, shown))
    return hashlib.sha256(f"{trad} {simp} {reading}".encode("utf-8")).digest()[:8]


NATURAL_COLUMNS = "trad, simp, reading_canonical, reading_display, natural_key"


def natural_key_of(trad, simp, canonical, display, stored) -> bytes:
    """The natural key of a row of NATURAL_COLUMNS."""
    return bytes(stored) if stored is not None else derived_natural_key(trad, simp, canonical, display)


def find_natural_key(con, key: bytes) -> int | None:
    """The entry id of a natural key: a binary search over `natural_order` (schema version 3)."""
    row = None
    if con.execute("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'natural_order'").fetchone():
        row = con.execute("SELECT ids FROM natural_order").fetchone()
    if row is None:
        found = con.execute("SELECT id FROM entry WHERE natural_key = ?", (key,)).fetchone()
        return found[0] if found else None
    ids, lo, hi = row[0], 0, len(row[0]) // 3 - 1
    while lo <= hi:
        mid = (lo + hi) // 2
        i = int.from_bytes(ids[mid * 3:mid * 3 + 3], "big")
        k = natural_key_of(*con.execute(f"SELECT {NATURAL_COLUMNS} FROM entry WHERE id = ?", (i,)).fetchone())
        if k == key:
            return i
        if k < key:
            lo = mid + 1
        else:
            hi = mid - 1
    return None
