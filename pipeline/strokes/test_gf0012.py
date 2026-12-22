"""Offline checks on the transcription and the comparison snapshots."""
import csv
import json
import unittest
from collections import Counter

import gf0012
from compare_gf0012 import anim_headings, status

ROOT = gf0012.TABLE.parent


def read(path):
    with (ROOT / path).open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


class ReferenceTest(unittest.TestCase):
    def test_main_table_and_appendix(self):
        lookup = gf0012.load()
        main = {int(r["gf_number"]): (r["radical"], int(r["entries"])) for r in read("headings.csv")}
        self.assertEqual(set(main), set(range(1, 202)))
        self.assertEqual(Counter(lookup.values()), {key: n for key, n in main.values()})
        for row in read("radicals.csv"):
            self.assertEqual(main[int(row["gf_number"])][0], row["radical"])
        self.assertEqual("".join(lookup[c] for c in "朿譽鹽麼麽麾鼍"), "一言皿麻麻麻黾")
        self.assertEqual("".join(lookup[c] for c in "闻染赣我填搷口囗邗邘"), "门木音丿土手口囗干邑")

    def test_heading_and_written_form_are_distinct(self):
        self.assertEqual(status("月", anim_headings("月 (肉)")), "different")
        self.assertEqual(status("言", list("讠")), "variant")
        self.assertEqual(status("阜", list("阝")), "ambiguous")
        self.assertEqual(status("邑", anim_headings("阝 (阜 or 邑)")), "exact")
        self.assertEqual(status("一", list("二")), "different")
        self.assertEqual(status("木", []), "missing")

    def test_report_sets(self):
        gf = gf0012.load()
        summary = json.loads((ROOT / "reports/summary.json").read_text())
        self.assertEqual(summary["sha256"]["radicals.csv"], gf0012.SHA256)
        for name, left, right, both, total in [
            ("coverage", "gf_only", "animation_only", "shared", "animated"),
            ("dictionary-coverage", "gf_outside_pack", "pack_outside_gf", "pack_shared", "pack_characters"),
        ]:
            rows = read("reports/" + name + ".csv")
            self.assertEqual(len({r["character"] for r in rows}), len(rows))
            for r in rows:
                self.assertEqual(r["group"] == "gf_only", r["character"] in gf)
            self.assertEqual(len(rows), summary[left] + summary[right])
            self.assertEqual(len(gf), summary[left] + summary[both])
            self.assertEqual(summary[total], summary[right] + summary[both])
        differences = read("reports/differences.csv")
        self.assertEqual(len(differences), summary["differences"])
        self.assertEqual(sum(int(r["heading_disagreement"]) for r in differences), summary["heading_disagreements"])
        for source, counts in {**summary["sources"], "app": summary["app_index"]}.items():
            self.assertEqual(sum(counts.values()), len(gf))
            self.assertEqual(sum(r[source + "_status"] == "different" for r in differences), counts["different"])

    def test_unicode_alternates(self):
        summary = json.loads((ROOT / "reports/summary.json").read_text())
        rows = read("reports/unicode-alternates.csv")
        self.assertEqual(len(rows), summary["unicode_multiple_values"])
        self.assertEqual(len({r["character"] for r in rows}), len(rows))
        counts = Counter(summary["unicode_first"])
        for row in rows:
            headings = row["headings"].split()
            values = row["kRSUnicode"].split()
            self.assertGreater(len(values), 1)
            self.assertEqual(len({v.split(".")[0].rstrip("'") for v in values}),
                             int(row["distinct_radical_numbers"]))
            self.assertEqual(status(row["gf"], headings[:1]), row["first_status"])
            self.assertEqual(status(row["gf"], headings), row["any_status"])
            counts[row["first_status"]] -= 1
            counts[row["any_status"]] += 1
        self.assertEqual(counts, summary["sources"]["unicode"])
        self.assertEqual(sum(int(r["distinct_radical_numbers"]) > 1 for r in rows),
                         summary["unicode_multiple_numbers"])
