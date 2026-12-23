"""Full-build invariants for Unicode radical indexing and the Cantonese fallback."""
import sqlite3
import zipfile
from collections import defaultdict
from pathlib import Path

import pytest

from szdict.core import RSRC, natural_key
from szdict.enc import natural_key_of
from szdict.roman import parse_jyutping
from szdict.unihan import read_unihan

PIPELINE = Path(__file__).resolve().parents[1]


def built_db(name, source):
    path = PIPELINE / "out" / name
    if not path.exists() or not source.exists():
        pytest.skip("Requires a full dataset build and the matching source archive")
    return sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)


def test_all_unicode_radical_memberships():
    source = PIPELINE / "sources/packs/unihan/Unihan.zip"
    with built_db("packs/decomposition.db", source) as db:
        chars = {c for c, in db.execute("SELECT ch FROM decomp WHERE length(ch)=1")}
        groups = {number: set(members) for number, members in db.execute("SELECT number,chars FROM radical_index")}
    with zipfile.ZipFile(source) as z, z.open("Unihan_IRGSources.txt") as lines:
        for line in lines:
            if not line.startswith(b"U+") or b"\tkRSUnicode\t" not in line:
                continue
            cp, _, values = line.decode().split("\t")
            c = chr(int(cp[2:], 16))
            if c in chars:
                for value in values.split():
                    number = int(value.split(".")[0].rstrip("'"))
                    assert c in groups[number], (c, value)


def test_missing_readings_searchable_and_keys_stable():
    source = PIPELINE / "sources/unihan/Unihan.zip"
    indexed = defaultdict(set)
    existing = set()
    with built_db("cantonese.db", source) as db:
        for ch, src, flags, key, tones, canon, trad, simp, disp, nkey in db.execute("""
                SELECT h.key, e.reading_source, e.flags, r.key, r.tones, e.reading_canonical,
                       e.trad, e.simp, e.reading_display, e.natural_key
                FROM headword h JOIN entry e ON e.id=h.entry_id LEFT JOIN reading r ON r.entry_id=e.id
                WHERE h.kind=0 AND length(h.key)=1"""):
            available = indexed[ch]
            if key and len(tones) == 1 and tones[0]:
                available.add(key + str(tones[0]))
            if src == RSRC["unihan"] and not (flags & 4):
                assert natural_key_of(trad, simp, canon, disp, nkey).hex() == natural_key(trad, simp, "")
            elif canon:
                existing.add(ch)
    data = read_unihan(source)
    for ch in indexed.keys() - existing:
        expected = {v for v in data.get(ch, {}).get("kCantonese", "").split() if parse_jyutping(v)[4]}
        assert expected <= indexed[ch], (ch, expected, indexed[ch])
