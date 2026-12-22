"""Audit single-character Jyutping in the built dictionary. Rime is review evidence only."""
import argparse
import csv
import hashlib
import sqlite3
from collections import Counter, defaultdict
from pathlib import Path

from szdict.core import RSRC
from szdict.unihan import read_unihan

ROOT = Path(__file__).resolve().parent
RIME_SHA256 = "9b053a594c80eae76545bcdd83239884a49b1ba48b89ca0ab9e8daac79f33013"


def compare(database, rime_path, output):
    if hashlib.sha256(rime_path.read_bytes()).hexdigest() != RIME_SHA256:
        raise ValueError("Expected Rime Cantonese jyut6ping3.chars version 2026.08.10 (see README)")
    rime = defaultdict(set)
    for line in rime_path.read_text(encoding="utf-8").splitlines():
        fields = line.split("\t")
        if len(fields) >= 2 and len(fields[0]) == 1:
            rime[fields[0]].add(fields[1])
    u = read_unihan(ROOT / "sources/unihan/Unihan.zip")
    before, after, sources, partners = (defaultdict(set) for _ in range(4))
    source_names = {v: k for k, v in RSRC.items()}
    with sqlite3.connect(database.resolve().as_uri() + "?mode=ro", uri=True) as db:
        for c, t, s, canon, src, flags, key, tones in db.execute("""
            SELECT h.key,e.trad,e.simp,e.reading_canonical,e.reading_source,e.flags,r.key,r.tones
            FROM headword h JOIN entry e ON h.entry_id=e.id LEFT JOIN reading r ON r.entry_id=e.id
            WHERE h.kind=0 AND length(h.key)=1"""):
            readings = {canon} if canon else set()
            if key and tones and len(tones) == 1 and tones[0]:
                readings.add(key + str(tones[0]))
            after[c].update(readings)
            if src == RSRC["unihan"] and not (flags & 4):
                continue  # Exclude only the new fallback when reconstructing the original comparison.
            before[c].update(readings)
            if readings:
                sources[c].add(source_names[src])
                partners[c].update({s, t} - {c})

    rows = []
    filled = []
    for c in sorted(after):
        target = set(u.get(c, {}).get("kCantonese", "").split())
        if not target or target & before[c]:
            continue
        if not before[c]:
            if not (target & after[c]):
                raise ValueError(f"Unfilled character {c}")
            filled.append(c)
            continue
        match_app = bool(before[c] & rime[c])
        match_unicode = bool(target & rime[c])
        evidence = ("both" if match_app and match_unicode else "app_only" if match_app else
                    "unicode_only" if match_unicode else "neither" if rime[c] else "not_listed")
        partner_support = {p for p in partners[c] if rime[p] & before[c]}
        if target & after[c]:
            disposition = "matched_via_shared_entry"
        elif evidence == "both":
            disposition = "both_attested"
        elif evidence == "app_only":
            disposition = "retain_attested_app"
        elif partner_support:
            disposition = "review_shared_form"
        else:
            disposition = "review_reading"
        rows.append(dict(character=c, codepoint=f"U+{ord(c):04X}", original=" ".join(sorted(before[c])),
                         kCantonese=" ".join(sorted(target)), current=" ".join(sorted(after[c])),
                         original_sources=" ".join(sorted(sources[c])), paired_forms=" ".join(sorted(partners[c])),
                         rime_agreement=evidence, rime_supports_app_on=" ".join(sorted(partner_support)),
                         tone_only=int(any(a[:-1] == b[:-1] and a[-1].isdigit() for a in before[c] for b in target)),
                         disposition=disposition))
    output.parent.mkdir(exist_ok=True, parents=True)
    with output.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
    print(len(filled), "filled,", len(rows), "original disagreements")
    for key in ("rime_agreement", "disposition", "tone_only", "original_sources"):
        print(key, Counter(row[key] for row in rows))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("rime", type=Path)
    parser.add_argument("--database", type=Path, default=ROOT / "out/cantonese.db")
    parser.add_argument("--out", type=Path, default=ROOT / "reports/cantonese-readings.csv")
    args = parser.parse_args()
    compare(args.database, args.rime, args.out)
