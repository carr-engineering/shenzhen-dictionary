"""Compare the complete GF 0012 table with Unihan, Make Me a Hanzi and both AnimCJK dictionaries."""
import argparse
import csv
import json
import re
import sqlite3
from collections import Counter
from pathlib import Path

from compare_radicals import JVM, PACKS, ROOT, build, digest, read_pack, unihan

import gf0012

ALIASES = {glyph: key for key, forms in gf0012.FORMS.items() for glyph in forms}


def status(gf, headings):
    if not headings:
        return "missing"
    if gf in headings:
        return "exact"
    if any(ALIASES.get(r) == gf for r in headings):
        return "variant"
    if "阝" in headings and gf in "邑阜":
        return "ambiguous"
    return "different"


def anim_headings(value):
    # 月 (肉) declares a written form and its dictionary heading. Do not
    # interpret this as permission to match either heading.
    if len(value) <= 1:
        return list(value)
    match = re.fullmatch(r". \((.(?: or .)*)\)", value)
    if not match:
        raise ValueError(f"Unexpected AnimCJK radical {value!r}")
    return match[1].split(" or ")


def dictionary(path):
    result = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.strip():
            row = json.loads(line)
            ch = row["character"]
            if ch in result:
                raise ValueError(f"Duplicate {ch} in {path}")
            result[ch] = row.get("radical") or ""
    return result


def write_csv(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def compare(args):
    gf = gf0012.load()
    sha, archive = read_pack(args.archive)
    animated = set(archive)
    with sqlite3.connect(args.pack.resolve().as_uri() + "?mode=ro", uri=True) as db:
        lookup = {c: r for c, r in db.execute("SELECT ch,radical FROM decomp WHERE length(ch)=1")}
    names, rs, _, _, _ = unihan(gf)
    fixtures = args.animator / "strokes/fixtures/animcjk"
    files = [PACKS / "mmah/dictionary.txt", fixtures / "dictionaryZhHans.txt", fixtures / "dictionaryZhHant.txt"]
    mmah, hans, hant = map(dictionary, files)
    sources = ["unicode", "mmah", "anim_hans", "anim_hant", "anim_either"]
    counts = {key: Counter() for key in sources}
    differences = []
    unicode_first = Counter()
    alternates = []
    app_counts = Counter()
    for c, radical in gf.items():
        uni = list(dict.fromkeys(names[v.split(".")[0]] for v in rs[c]))
        app = lookup.get(c) or ""
        app_status = status(radical, list(app))
        app_counts[app_status] += 1
        first = status(radical, uni[:1])
        unicode_first[first] += 1
        if len(rs[c]) > 1:
            numbers = {v.split(".")[0].rstrip("'") for v in rs[c]}
            alternates.append(dict(character=c, codepoint=f"U+{ord(c):04X}", gf=radical,
                                   kRSUnicode=" ".join(rs[c]), headings=" ".join(uni),
                                   distinct_radical_numbers=len(numbers), first_status=first,
                                   any_status=status(radical, uni), app_heading=app))
        mm = mmah.get(c, "")
        hs, ht = hans.get(c, ""), hant.get(c, "")
        s, t = anim_headings(hs), anim_headings(ht)
        row = dict(character=c, codepoint=f"U+{ord(c):04X}", gf=radical,
                   animated=int(c in animated), app_heading=app, app_status=app_status,
                   unicode=" ".join(uni), kRSUnicode=" ".join(rs[c]),
                   mmah=mm, anim_hans=hs, anim_hant=ht)
        for key, headings in zip(sources, [uni, list(mm), s, t, s + t]):
            result = status(radical, headings)
            counts[key][result] += 1
            row[key + "_status"] = result
        # Keep even spelling-only differences and dissenting alternate headings.
        if any(r != radical for r in uni + list(mm) + s + t + list(app)) or any(
                value and value[0] != radical for value in (hs, ht)):
            row["heading_disagreement"] = int(any(row[k + "_status"] == "different" for k in sources))
            differences.append(row)

    args.out.mkdir(parents=True, exist_ok=True)
    write_csv(args.out / "differences.csv", differences)
    write_csv(args.out / "unicode-alternates.csv", alternates)
    coverage = []
    keys = gf.keys()
    for label, group in [("gf_only", keys - animated), ("animation_only", animated - keys)]:
        for c in sorted(group):
            coverage.append(dict(group=label, character=c, codepoint=f"U+{ord(c):04X}",
                                 gf=gf.get(c, ""), in_dictionary_pack=int(c in lookup),
                                 app_heading=lookup.get(c)))
    write_csv(args.out / "coverage.csv", coverage)
    pack_delta = [dict(group="gf_only" if c in gf else "pack_only", character=c,
                       codepoint=f"U+{ord(c):04X}", gf=gf.get(c, ""), animated=int(c in animated),
                       app_heading=lookup.get(c)) for c in sorted(keys ^ lookup.keys())]
    write_csv(args.out / "dictionary-coverage.csv", pack_delta)
    files.extend([PACKS / "ucd/CJKRadicals.txt", PACKS / "unihan/Unihan.zip"])
    summary = dict(gf=len(gf), animated=len(animated), shared=len(keys & animated),
                   gf_only=len(keys - animated), animation_only=len(animated - keys),
                   pack_characters=len(lookup), pack_shared=len(keys & lookup.keys()),
                   gf_outside_pack=len(keys - lookup.keys()), pack_outside_gf=len(lookup.keys() - keys),
                   animation_outside_pack=len(animated - lookup.keys()), app_index=app_counts,
                   unicode_first=unicode_first, unicode_multiple_values=len(alternates),
                   unicode_multiple_numbers=sum(r["distinct_radical_numbers"] > 1 for r in alternates),
                   differences=len(differences), heading_disagreements=sum(r["heading_disagreement"] for r in differences),
                   sources=counts, sha256={"HZB1": sha, "decomposition.db": digest(args.pack.read_bytes()),
                                           gf0012.TABLE.name: gf0012.SHA256,
                                           **{f.name: digest(f.read_bytes()) for f in files}})
    text = json.dumps(summary, indent=2, sort_keys=True)
    (args.out / "summary.json").write_text(text + "\n", encoding="utf-8")
    print(text)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path, default=ROOT / f"app/local-maven/engineering/carr/{JVM}/0.1.0/{JVM}-0.1.0.jar")
    parser.add_argument("--pack", type=Path, default=ROOT / "pipeline/out/packs/decomposition.db")
    parser.add_argument("--animator", type=Path, default=build.ANIMATOR)
    parser.add_argument("--out", type=Path, default=ROOT / "pipeline/out/gf0012")
    compare(parser.parse_args())
