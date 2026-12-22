"""Full drawing inventory, including non-shipping drafts. Run after refine.py."""

import csv
import gzip
import json
from collections import Counter

import refine
from consensus import FontCheck
from quality import ink, severity, weak_joins, weights
from references import FILES, UKAI, build, verify


def main():
    out = build.ROOT / "pipeline/out/drawing-quality"
    out.mkdir(exist_ok=True, parents=True)
    rows, evidence = refine.load()
    codec = refine.codec
    sources = build.ROOT / "work/coverage"
    verify(sources / UKAI, FILES[UKAI])
    holdout = FontCheck(sources / UKAI)
    with (build.HERE / "characters.tsv").open() as stream:
        additions = build.generate(
            codec, refine.BASE, csv.DictReader(stream, delimiter="\t")
        )
    base = refine.BASE
    inventory = base | additions | rows
    with gzip.open(
        build.ROOT / "pipeline/out/stroke-coverage/drafts.json.gz"
    ) as stream:
        drafts = json.load(stream)
    drafts = {c: v for c, v in drafts.items() if c not in inventory}
    counts = Counter()
    errors = []
    with (out / "all-drawings.tsv").open("w") as stream:
        write = csv.writer(stream, delimiter="\t", lineterminator="\n").writerow
        write(
            [
                "character",
                "source",
                "method",
                "before",
                "after",
                "change",
                "strokes_changed",
                "ukai_before",
                "ukai_after",
            ]
        )
        for c, row in sorted((inventory | drafts).items()):
            source = (
                "animator"
                if c in base
                else "expansion"
                if c in rows
                else "draft"
                if c in drafts
                else "Cantonese"
            )
            counts[source] += 1
            orig = severity(weights(row))
            plan = build.REFITS.get(c)
            current = row
            before_ref = after_ref = None
            if plan:
                current = build.refit.replay(codec, build.transform, base, row, plan)
                build.component_data.validate(c, current)
                counts["changed"] += 1
                counts[plan["kind"]] += 1
                if plan["reference"][0]:
                    counts["babel"] += 1
                if weak_joins(current) or set(ink(current)) - set(ink(row)):
                    errors.append(c)
                before_ref = holdout.match(c, row)
                if before_ref:
                    after_ref = holdout.match(c, current)
                    counts["ukai"] += 1
                    if (
                        after_ref[0] > before_ref[0] + 1
                        or after_ref[1] > before_ref[1] + 3
                    ):
                        counts["check_font"] += 1
                        print(c, before_ref, after_ref)
            n = sum(
                a != b for a, b in zip(row["strokes"], current["strokes"], strict=True)
            )
            score = severity(weights(current)) if plan else orig
            if plan and (not n or plan["severity"] != [orig, score]):
                errors.append(c)
            counts["changed_strokes"] += n
            if source == "expansion":
                for k in (1.42, 1.75):
                    counts[f"before_{k}"] += orig > k
                    counts[f"after_{k}"] += score > k
            write(
                [
                    c,
                    source,
                    evidence.get(c, {}).get("method"),
                    orig,
                    score,
                    plan["kind"] if plan else None,
                    n,
                    before_ref,
                    after_ref,
                ]
            )
    print(dict(counts), len(errors), "regressions")
    (out / "inventory.json").write_text(json.dumps(counts, indent=2))
    if errors or counts["changed"] != len(build.REFITS):
        raise ValueError(errors)


if __name__ == "__main__":
    main()
