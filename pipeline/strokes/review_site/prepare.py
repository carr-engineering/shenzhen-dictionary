"""Build the offline review snapshot from real shipped records and independent inputs."""

from collections import Counter, defaultdict
from pathlib import Path
from tempfile import TemporaryDirectory
import argparse
import csv
import gzip
import hashlib
import json
import sqlite3
import sys

HERE = Path(__file__).resolve().parent
STROKES = HERE.parent
PIPE = STROKES.parent
OUT = PIPE / "out"
DEST = OUT / "hanzi-review"
CACHE = PIPE.parent / "work/coverage"
sys.path[:0] = list(map(str, [STROKES, PIPE, PIPE / "packs"]))
import build_packs as packs
from compare_radicals import read_pack, JVM, build, occurrences
from component_data import validate
import audit_components as audit
import review_fonts

sys.path.insert(0, str(build.ANIMATOR / "tools"))
from generate_stroke_data import decode_record, parse_path
from build_components import load_animcjk
from acjk import parse, strokes, radical_strokes
from release import fingerprint
from szdict.unihan import read_unihan
from szdict.enc import unzjson, body_dict
from szdict.roman import parse_pinyin


def js(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def db(path):
    return sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)


def zipped(path):
    with gzip.open(path) as f:
        return json.load(f)


def csvout(folder, name, header, rows):
    with (folder / name).open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(header)
        w.writerows(rows)


def svg(seq):
    return " ".join(
        cmd + " ".join(str(round(900 - x if j % 2 else x)) for j, x in enumerate(nums))
        for cmd, nums in seq
    )


def comparison(labels, owners, parts, paths):
    if parts is None:
        return "art" if labels else "neither"
    if not labels:
        return "gap"
    if not parts:
        return "stop"
    if Counter(labels) != Counter(parts):
        return "group"
    if (
        not paths
        or len(paths) != len(owners)
        or any(not p or p[0] not in range(len(parts)) for p in paths)
    ):
        return "partial"

    def signature(names, indexes):
        return sorted(
            (s, [i for i, j in enumerate(indexes) if j == k])
            for k, s in enumerate(names)
        )

    return (
        "agree"
        if signature(labels, owners) == signature(parts, [p[0] for p in paths])
        else "conflict"
    )


def review_refs(reviews, records):
    """Reproduce audit_components.py's exact comparisons, retaining both lists of indices."""
    refs = load_animcjk()
    model = audit.Comparator(CACHE / "chai.tgz")
    out = defaultdict(list)
    for lang in ("model", "Hans", "Hant"):
        if lang != "model":
            from references import FILES

            name = "graphicsZh" + lang + ".txt"
            raw = (CACHE / name).read_bytes()
            if hashlib.sha256(raw).hexdigest() != FILES[name]:
                raise ValueError(name)
            shapes = {}
            for line in raw.decode().splitlines():
                if line.strip():
                    g = json.loads(line)
                    if g["character"] in reviews or g["character"] == "螞":
                        shapes[g["character"]] = g
        for c, (flags, key, note) in reviews.items():
            labels = [
                f.split(" ", 1)[1] for f in flags.split("|") if f.startswith(lang + " ")
            ]
            if not labels:
                continue
            r = records[c]
            if audit.review_key(r) != key:
                raise ValueError("Stale review " + c)
            ours = audit.parts(r)
            if lang == "model":
                other = audit.named_parts(model, c)
            else:
                tree = parse(dict(refs[c])[lang.lower()])
                cols, dist = audit.align(
                    audit.sampled(shapes[c]["medians"]), audit.sampled(r["medians"])
                )
                if dist.mean() > 60 or dist.max() > 150:
                    raise ValueError("Uncertain alignment " + c)
                groups = defaultdict(list)
                for i, chain in enumerate(strokes(tree)):
                    for node in chain:
                        if node.label:
                            groups[node.label, node.identity()].append(int(cols[i]))
                other = [(k[0], v) for k, v in groups.items()]
            for label in labels:
                if label == "radical":
                    a, b = (
                        [r["radStrokes"]],
                        [sorted(int(cols[i]) for i in radical_strokes(tree))],
                    )
                else:
                    a, b = [
                        sorted(sorted(v) for l, v in gs if l == label)
                        for gs in [ours, other]
                    ]
                if not b or a == b:
                    raise ValueError("No discrepancy " + c + label)
                out[c].append(
                    dict(
                        source="Hanzi Chai" if lang == "model" else "AnimCJK " + lang,
                        label=label,
                        a=a,
                        b=b,
                    )
                )
    if out.keys() != reviews.keys():
        raise ValueError("Review coverage")
    # Here comparison needs actual shapes in their own playback order, not just class codes.
    g = shapes["螞"]
    cols, dist = audit.align(
        audit.sampled(g["medians"]), audit.sampled(records["螞"]["medians"])
    )
    print(
        "螞 AnimCJK → packaged positions",
        cols + 1,
        "mean",
        dist.mean(),
        "max",
        dist.max(),
    )
    return out, g["strokes"], [int(v) for v in cols]


def dictionary(lang):
    con = db(OUT / (lang + ".db"))
    z = body_dict(con)
    keys = defaultdict(list)
    targets = {
        c
        for row in con.execute("select distinct simp,trad from entry")
        for w in row
        for c in w
        if packs.is_han(c)
    }
    for k, i, s, t, r, d, body, rank in con.execute("""
      select distinct h.key,e.id,e.simp,e.trad,e.reading_canonical,e.reading_display,e.body,e.freq_rank
      from headword h join entry e on e.id=h.entry_id where length(h.key)=1
      order by e.freq_rank,e.id"""):
        senses = unzjson(body, z)["senses"]
        display = d or (parse_pinyin(r)[0] if lang == "mandarin" and r else r)
        keys[k].append(
            dict(
                id=i,
                s=s,
                t=t,
                r=r,
                d=display,
                meanings=[
                    ("Surname " if "surname" in a.get("tags", []) else "") + a["t"]
                    for a in senses
                ],
                sources=sorted({a.get("src", "cedict") for a in senses}),
            )
        )
    return keys, targets


def profile(keys, chars):
    result = Counter()
    for c in chars:
        entries = keys.get(c, [])
        reads = {e["r"] for e in entries if e["r"]}
        result[
            "multiple entries"
            if len(entries) > 1
            else "one entry"
            if entries
            else "no entry"
        ] += 1
        result[
            "multiple readings"
            if len(reads) > 1
            else "one reading"
            if reads
            else "no reading"
        ] += 1
    return dict(total=len(chars), **result)


def regional_checks(c, ids, parts, paths, medians):
    # Use exact path prefixes for nested slots. Validate physical order on this very drawing.
    checks = []

    def visit(label, indices, depth):
        if not indices or depth > 12 or label not in ids:
            return
        seq = ids[label][0]
        kids = parts[label]
        if not seq or seq[0] not in "⿰⿱⿲⿳" or not kids:
            return
        if any(
            not paths[i]
            or len(paths[i]) <= depth
            or paths[i][depth] not in range(len(kids))
            for i in indices
        ):
            return
        slots = [[i for i in indices if paths[i][depth] == j] for j in range(len(kids))]
        if not all(slots):
            return
        axis = 0 if seq[0] in "⿰⿲" else 1
        centers = [
            round(
                float(audit.np.median(medians[group, :, axis]))
                * (1 if not axis else -1),
                2,
            )
            for group in slots
        ]
        checks.append(
            dict(
                node=label,
                labels=kids,
                slots=slots,
                axis="left to right" if not axis else "top to bottom",
                ordered=all(y > x for x, y in zip(centers, centers[1:])),
            )
        )
        for k, v in zip(kids, slots):
            visit(k, v, depth + 1)

    visit(c, list(range(len(paths))), 0)
    return checks


def cjkvi_sequences():
    """Optional read-only reference. Never feed it to the app's pack builder."""
    path = PIPE.parent / "work/hanzi-explorer/cjkvi-ids.txt"
    if not path.exists():
        return {}
    if hashlib.sha256(path.read_bytes()).hexdigest() != "bfc70a8c09f9f5616ebf0543bd6681e67314e9f7ae2307e5ae8c6f15bdc5c6a6":
        raise ValueError("Unexpected CJKVI IDS revision")
    return {cells[1]: cells[2:] for line in path.read_text().splitlines()
            if line.startswith("U+") and len(cells := line.split("\t")) >= 3}


def focus_groups(c, labels, owners, parts, partmap, seq):
    """Mirror alignComponents. Never infer strokes from a different drawing."""
    slots = [[i for i, j in enumerate(owners) if j == k] for k in range(len(labels))]
    if c == "釜" and labels == ["父", "金"] and list(map(len, slots)) == [2, 8]:
        slots[0] += slots[1][:2]
    elif c == "㔺" and labels == ["十", "一", "丨", "乚"] and list(map(len, slots)) == [2, 1, 1, 1]:
        labels = ["十", "一", "十", "乚"]
        slots[2] = slots[1] + slots[2]
    elif parts and 2 <= len(parts) < len(labels):
        grouped, at = [], 0
        reversed_order = (seq and seq[0] in "⿴⿵⿶⿷⿸⿹⿺" and len(parts) == 2
                          and labels[-1] == parts[0] and labels[0] != labels[-1])
        for name in (parts[::-1] if reversed_order else parts):
            children = [name] if labels[at:at+1] == [name] else partmap.get(name, [])
            end = at + len(children)
            if not children or labels[at:end] != children or any(k in ("？", "?") for k in children):
                return None
            if children != [name] and len(children) < 2:
                return None
            grouped.append(sorted(i for group in slots[at:end] for i in group))
            at = end
        if at != len(labels):
            return None
        labels, slots = parts, grouped[::-1] if reversed_order else grouped
    else:
        return None
    return [dict(label=k, ids=v) for k, v in zip(labels, slots)]


def classify(r, partmap):
    """Filter compatible groupings without treating them as proof of stroke ownership."""
    if r["status"] != "group":
        return None
    if r["c"] == "㔺":
        return "shared"
    if r["focus"]:
        return "joined"

    def expand(label):
        if label and label[0] in packs.ARITY:
            try:
                return list(map(packs.tree_text, packs.parse_ids(label)[1]))
            except packs.IdsError:
                return []
        return partmap.get(label, [])

    # Expanding a named or inline subtree is legitimate only when every operand
    # can be consumed. Retain order and multiplicity, including repeated children.
    def matches(source, target, depth=0):
        if not source or not target:
            return not source and not target
        head, *rest = source
        if head == target[0] and matches(rest, target[1:], depth):
            return True
        if depth >= 4 or len(source) >= len(target):
            return False
        children = expand(head)
        if len(children) < 2:
            return False
        if matches(children + rest, target, depth + 1):
            return True
        # In overlapped and enclosed pieces, writing order may reverse the operands.
        return head.startswith(("⿻", "⿺", "⿹", "⿸")) and matches(children[::-1] + rest, target, depth + 1)

    labels, parts = r["labels"], r["parts"]
    if not r["ids"] or "&U-" in (r["seq"] or "") or any(k in (r["seq"] or "") for k in ("？", "?", "�")) or all(
        not ids or ids == r["c"] or any(k in ids for k in ("？", "?", "�")) for _, ids in r["ids"]
    ):
        return "incomplete"
    if matches(parts, labels) or matches(labels, parts):
        return "equivalent"
    return "different"


def prepare(folder, archive=None):
    covered = review_fonts.build()
    required = set()
    extra = cjkvi_sequences()
    # The old and new IDs bind a resolution to the reviewed comparison. A later
    # change to the evidence must re-open it without overwriting the user's notes.
    resolved = {c: (old, new, note) for c, old, new, note in csv.reader(
        (HERE / "resolutions.tsv").read_text().splitlines()[1:], delimiter="\t"
    )}
    assessment = Counter()
    triage = Counter()
    sha, arc = read_pack(
        archive or PIPE.parent / f"app/local-maven/engineering/carr/{JVM}/0.1.0/{JVM}-0.1.0.jar"
    )
    pack = OUT / "packs/decomposition.db"
    rows = dict((c, v) for c, *v in db(pack).execute("select * from decomp"))
    provenance = {}
    copy = folder / "check.db"
    packs.build_decomposition(provenance=provenance, destination=copy)
    if rows != {c: v for c, *v in db(copy).execute("select * from decomp")}:
        raise ValueError("Source replay differs from the built decomposition pack")
    src = packs.SRC
    ids = packs.load_ids()[0]
    partmap = {c: json.loads(v[1]) for c, v in rows.items()}
    mm = {
        x["character"]: x
        for x in map(json.loads, (src / "mmah/dictionary.txt").read_text().splitlines())
    }
    uni = read_unihan(PIPE / "sources/unihan/Unihan.zip")
    raw = set.union(*packs.headword_chars())
    unicode_rs, _, unidef = packs.load_unihan()
    reviews = {
        c: v
        for c, *v in csv.reader(
            (STROKES / "components/review.tsv").read_text().splitlines()[1:],
            delimiter="\t",
        )
    }
    refs, alt, order = review_refs(reviews, {c: decode_record(arc[c]) for c in set(reviews) | {"螞"}})
    base = zipped(STROKES / "components/base.json.gz")["characters"]
    basis = {
        s[0]: s[-1]
        for s in csv.reader(
            (STROKES / "components/expansion.tsv").read_text().splitlines()[2:],
            delimiter="\t",
        )
    }
    release = zipped(STROKES / "expansion/released.json.gz")
    evidence = release["evidence"]
    previous = {c: [svg(parse_path(path)) for path in release["records"][c]["strokes"]]
                for c in build.REFRESHED}
    del release
    ledger = zipped(OUT / "stroke-coverage/ledger.json.gz")
    drafts = {
        k: v
        for k, v in zipped(OUT / "stroke-coverage/drafts.json.gz").items()
        if k not in arc
    }
    keys, targets = {}, set()
    langs = ["mandarin", "cantonese"]
    for lang in langs:
        keys[lang], chars = dictionary(lang)
        targets.update(chars)
    if drafts.keys() != targets - arc.keys():
        raise ValueError("Draft set does not cover the current targets")
    store = sqlite3.connect(folder / "snapshot.db")
    store.execute("create table records (c text primary key, data text)")
    index = []
    counts = Counter()
    missing = Counter()
    terminals = Counter()
    physical = Counter()
    drawings = set()
    problems = []
    gaps = []
    for c in sorted(arc.keys() | {x for x in rows if len(x) == 1} | targets):
        r = decode_record(arc[c]) if c in arc else None
        draft = drafts.get(c)
        if r:
            validate(c, dict(r, strokes=r["outlines"]))
        if draft and ledger[c]["sha256"] != fingerprint(draft):
            raise ValueError("Draft changed " + c)
        labels = r["components"] if r else []
        owners = r["strokeComponents"] if r else []
        if len(labels) > 1:
            drawings.update(x for x in labels if len(x) == 1)
        parts = partmap.get(c)
        seq, _, rad, n, name, _, paths = rows.get(c, [None] * 7)
        paths = json.loads(paths) if paths else []
        status = comparison(labels, owners, parts, paths)
        counts[status] += 1
        source, original = provenance.get(c, ("absent", ""))
        reason = {
            "primitive": "App rule for indexing forms and strokes",
            "missing": "No usable sequence",
            "cycle": "Recursion stopped",
            "absent": "No pack row",
        }.get(
            source, "BabelStone self or alias" if source.startswith("ids") else source
        )
        if status == "stop":
            terminals[reason] += 1
        origin = (
            "Headword"
            if c in targets
            else "Source dictionary"
            if c in raw
            else "Additional Unihan"
            if c in unidef
            else "Component dependency"
        )
        if status in ("gap", "neither"):
            missing[origin if status == "gap" else "No pack row"] += 1
            gaps.append(
                [
                    c,
                    f"U+{ord(c):04X}",
                    origin,
                    "Draft" if draft else "None",
                    seq,
                    source,
                    " ".join(ledger[c]["flags"]) if draft else "",
                ]
            )
        m = mm.get(c, {})
        why = (
            "No Make Me a Hanzi row"
            if not m
            else "No usable matches in Make Me a Hanzi"
            if not any(m.get("matches") or [])
            else "Map excluded by the pack builder"
            if not paths
            else "Different stroke totals"
            if r and len(paths) != len(owners)
            else "Incomplete paths"
            if not all(paths)
            else "Stored paths"
        )
        checks = []
        if r and paths and len(paths) == len(owners):
            checks = regional_checks(
                c, rows, partmap, paths, audit.sampled(r["medians"])
            )
            for check in checks:
                physical["splits"] += 1
                if not check["ordered"]:
                    physical["inspect"] += 1
            if checks:
                physical["characters"] += 1
        flag = any(not x["ordered"] for x in checks)
        if flag:
            problems.append(c)
        if r:
            art = [svg(p) for p in r["outlines"]]
        else:
            art = draft["strokes"] if draft else []
        if c in base:
            artwork = "Hanzi Writer"
            tier = base[c]["tier"]
            layer = {
                "verified": "Animator stroke override",
                "reviewed": "Animator review",
                "animcjk": "AnimCJK",
                "fallback": "Make Me a Hanzi",
                "whole": "Single piece",
            }.get(tier, tier)
        elif c in evidence:
            artwork = "Expansion · " + evidence[c]["method"]
            layer = "Expansion assignments · " + basis[c]
        elif r:
            artwork, layer = "Cantonese recipe", "characters.tsv"
        elif draft:
            artwork, layer = "Draft · " + ledger[c]["method"], "Unapproved draft"
        else:
            artwork, layer = "No drawing", "No assignment"
        if c in build.REFRESHED:
            if c in build.REFITS:
                artwork += " · " + {"weight": "balanced weight", "unit": "matched component", "brush": "matched pen strokes",
                                     "spacing": "adjusted spacing", "layout": "refitted layout"}[build.REFITS[c]["kind"]]
            elif c in build.joins.CONTACTS:
                artwork += " · reinforced joint"
            elif c in build.TRAVEL:
                artwork = "Reviewed drawing · 旅 donor"
            else:
                artwork = "Reviewed drawing · build.REDRAW"
        if c in "亐勗螞":
            layer = "Reviewed assignment · strokes/build.py"
        detail = dict(
            c=c,
            status=status,
            origin=origin,
            seq=seq,
            source=source,
            original=original,
            reason=reason,
            ids=ids.get(c, []),
            mm=m.get("decomposition"),
            mapReason=why,
            parts=parts,
            paths=paths,
            rad=rad,
            n=n,
            name=name,
            rs=" ".join(unicode_rs.get(c, [])) or None,
            gloss=uni.get(c, {}).get("kDefinition"),
            labels=labels,
            owners=owners,
            radIds=r["radStrokes"] if r else [],
            art=art,
            artwork=artwork,
            layer=layer,
            draft=bool(draft),
            flags=ledger[c]["flags"] if draft else [],
            review=reviews.get(c),
            refs=refs.get(c, []),
            checks=checks,
            alternate=alt if c == "螞" else None,
            referenceOrder=order if c == "螞" else None,
            readings={l: keys[l].get(c, []) for l in langs},
        )
        detail["focus"] = focus_groups(c, labels, owners, parts, partmap, seq)
        detail["triage"] = classify(detail, partmap)
        if detail["triage"]:
            triage[detail["triage"]] += 1
        detail["fingerprint"] = fingerprint(detail)
        prior, current, note = resolved.get(c, (None, None, None))
        applied = current == detail["fingerprint"][:16]
        detail["resolution"] = note if applied else None
        detail["prior"] = prior if applied else None
        # Supplementary cross-checks are separate from the saved drawing/pack decisions.
        detail["cjkvi"] = extra.get(c, [])
        if c in previous:
            detail["previous"] = previous[c]
            if len(art) != len(previous[c]) or art == previous[c]:
                raise ValueError("Missing before/after comparison for " + c)
        if c in build.REFITS:
            plan = build.REFITS[c]
            detail["refit"] = dict(kind=plan["kind"], method=evidence[c]["method"],
                                   changed=[i for i,(a,b) in enumerate(zip(previous[c],art)) if a != b],
                                   donors=list(dict.fromkeys(p[0] for p in plan["pieces"] if p[0])))

        if status == "group":
            sequences = {s.split("[")[0] for s in detail["cjkvi"]}
            flat = "".join(labels)
            # Literal immediate operands of simple binary and ternary regional descriptions.
            simple = {s[1:] for s in sequences if s and len(s) == 1 + packs.ARITY.get(s[0], -1)
                      and not any(x in packs.ARITY for x in s[1:])}
            drawing = len(labels) > 1 and flat in simple
            structure = seq in sequences
            match = ("both" if structure and drawing else "pack" if structure else
                     "drawing" if drawing else "neither" if sequences else "missing")
            assessment[match] += 1
            detail["comparison"] = match
            detail["expanded"] = [partmap.get(k) or [k] for k in (parts or [])]
        if r and c in "照明森林钟鐘鍾声聲教室米粥":
            detail["medians"] = [
                [[x, 900 - y] for x, y in line] for line in r["medians"]
            ]
        # Include names in the independent references and readings, not only root characters.
        raw_record = js(detail)
        required.update(ord(k) for k in set(raw_record) if review_fonts.han(ord(k)))
        store.execute("insert into records values(?,?)", (c, raw_record))
        index.append(
            [
                c,
                status,
                c in reviews,
                bool(draft),
                flag,
                detail["fingerprint"][:16],
                "".join(labels) + " " + (seq or ""),
                len(art),
                detail["triage"],
                detail["prior"],
                bool(note and not applied),
                c in previous,
                build.REFITS.get(c, {}).get("kind"),
                evidence.get(c, {}).get("method") if c in build.REFITS else None,
            ]
        )
    cohorts = {
        "drawing children": drawings,
        "pack children": {
            k for v in partmap.values() for k in v if len(k) == 1 and k != "？"
        },
        "artwork roots": set(arc),
        "headword characters": targets,
    }
    if required - covered:
        raise ValueError("Missing review glyphs " + "".join(map(chr, sorted(required - covered))))
    summary = dict(
        refits=Counter(p["kind"] for p in build.REFITS.values()),
        font_points=len(covered),
        review_glyphs=len(required),
        archive=sha,
        pack=hashlib.sha256(pack.read_bytes()).hexdigest(),
        counts=counts,
        cjkvi_group_comparison=assessment,
        breakdowns=triage,
        missing=missing,
        terminals=terminals,
        physical=physical,
        targets=len(targets),
        shipped=len(targets & arc.keys()),
        readings={
            group: {l: profile(keys[l], chars) for l in langs}
            for group, chars in cohorts.items()
        },
    )
    print(js(summary))
    print("check positions", problems[:40])
    store.execute("create table info (key text primary key, data text)")
    for key, val in [("index", index), ("summary", summary)]:
        store.execute("insert into info values(?,?)", (key, js(val)))
    store.commit()
    store.close()
    (folder / "summary.json").write_text(
        json.dumps(summary, indent=2, ensure_ascii=False)
    )
    csvout(
        folder,
        "gaps.csv",
        [
            "Hanzi",
            "Code",
            "Scope",
            "Artwork",
            "Pack IDS",
            "Sequence source",
            "Draft flags",
        ],
        gaps,
    )
    csvout(
        folder,
        "readings.csv",
        [
            "Character",
            "Code",
            "In artwork children",
            "In pack children",
            "Has artwork",
            "Mandarin entries",
            "Pinyin",
            "Cantonese entries",
            "Jyutping",
        ],
        (
            [
                c,
                f"U+{ord(c):04X}",
                c in drawings,
                c in cohorts["pack children"],
                c in arc,
                *[
                    item
                    for l in langs
                    for item in (
                        len(keys[l].get(c, [])),
                        " ".join(
                            sorted({e["r"] for e in keys[l].get(c, []) if e["r"]})
                        ),
                    )
                ],
            ]
            for c in sorted(set.union(*cohorts.values()))
        ),
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path, help="Built HZB or JVM jar to review")
    args = parser.parse_args()
    DEST.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=DEST) as t:
        folder = Path(t)
        prepare(folder, args.archive)
        for name in ["gaps.csv", "readings.csv", "summary.json", "snapshot.db"]:
            (folder / name).replace(DEST / name)
