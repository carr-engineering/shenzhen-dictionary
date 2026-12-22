"""Regression checks for the local reviewer and, if available, its built snapshot."""

import json
import hashlib
import re
from pathlib import Path
from contextlib import closing
import sqlite3
import tempfile
import unittest

import serve


class ReviewTests(unittest.TestCase):
    def test_review_reload_and_concurrent_edit(self):
        r = dict(
            c="森",
            fingerprint="data-A",
            status="agree",
            art=[1],
            draft=False,
            seq="⿱木林",
            alternate=None,
            refs=[],
            labels=["木", "林"],
            owners=[],
            paths=[],
            radIds=[],
            source="ids",
            parts=[],
            artwork="base",
            layer="animator",
            referenceOrder=None,
            flags=[],
        )
        request = dict(
            fingerprint="data-A",
            note="木 on top.\n林 below.",
            choice="Comment only",
            revision=0,
        )
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "notes.jsonl"
            history = serve.History(path)
            item = history.save(request, r)
            reopened = serve.History(path)
            self.assertEqual(reopened.rows, [item])
            with self.assertRaises(RuntimeError):
                reopened.save(request, r)
            request.update(revision=1, choice="Keep shipped drawing")
            with self.assertRaises(RuntimeError):
                reopened.save(request, dict(r, fingerprint="data-B"))
            with self.assertRaises(ValueError):
                reopened.save(dict(request, note=" "), r)
            reopened.save(request, r)
            self.assertEqual(len(serve.History(path).rows), 2)

    @unittest.skipUnless(
        (serve.OUT / "snapshot.db").exists(), "prepare the local review snapshot first"
    )
    def test_local_fonts(self):
        fonts = serve.OUT / "fonts"
        manifest = json.loads((fonts / "index.json").read_text())
        rules = (fonts / "han.css").read_text()
        css_points = set()
        for lo, hi in re.findall(r"U\+([A-F0-9]+)(?:-([A-F0-9]+))?", rules):
            css_points.update(range(int(lo, 16), int(hi or lo, 16) + 1))
        self.assertEqual(css_points, set(manifest["points"]))
        self.assertTrue(set(map(ord, "𢆶𠂉𡕰𱍸㢳㭚㇒⿱")) <= css_points)
        for file, digest in manifest["files"].items():
            data = (fonts / file).read_bytes()
            self.assertEqual(hashlib.sha256(data).hexdigest(), digest)
            if file.endswith(".woff"):
                self.assertTrue(data.startswith(b"wOFF"))
                self.assertIn(file, rules)
        self.assertTrue(all(ord(x[0]) in css_points for x in serve.snapshot("index", True)
                            if ord(x[0]) >= 0x2e80))

    @unittest.skipUnless(
        (serve.OUT / "snapshot.db").exists(), "prepare the local review snapshot first"
    )
    def test_snapshot(self):
        rows = serve.snapshot("index", True)
        self.assertEqual(len(rows), len({x[0] for x in rows}))
        self.assertEqual(sum(x[2] for x in rows), 30)
        self.assertFalse(any(x[1] == "art" for x in rows))
        refreshed = {x[0] for x in rows if x[11]}
        self.assertTrue(set("㐁㐡㑙㑨㑴㑹㔺㢳㭚") <= refreshed)
        refits = json.loads((serve.HERE.parent / 'components/refits.json').read_text())
        self.assertEqual(len(refreshed), 35 + len(refits))
        self.assertTrue(set("㳤㳷䏿䐨䘕䘙䢥䥥䭬䯧") <= refits.keys())
        self.assertEqual({x[0] for x in rows if x[12]}, refits.keys())
        self.assertFalse(any(x[10] for x in rows), "recheck decisions against new evidence")
        for x in rows:
            if x[11]:
                r = serve.snapshot(x[0])
                self.assertEqual(len(r["art"]), len(r["previous"]))
                self.assertNotEqual(r["art"], r["previous"])
                if x[12]:
                    self.assertEqual(r["refit"]["kind"], x[12])
                    self.assertEqual(r["refit"]["changed"], [
                        j for j, (a, b) in enumerate(zip(r["art"], r["previous"])) if a != b
                    ])
        for ch in "楱榍毄碹舯":
            self.assertEqual(serve.snapshot(ch)["status"], "agree")
        self.assertEqual(serve.snapshot("⺮")["status"], "stop")
        self.assertEqual(serve.snapshot("龺")["seq"], "⿱十早")
        if serve.snapshot("章").get("cjkvi"):
            self.assertEqual(serve.snapshot("章")["comparison"], "drawing")
        self.assertEqual(sum(x[3] for x in rows), 1305)
        self.assertEqual({x[0] for x in rows if x[1] == "neither"}, set("灡𧮛𬨕𱋧"))
        self.assertEqual({x[0] for x in rows if x[1] == "conflict"}, set("戋釜"))
        self.assertEqual(
            serve.snapshot("森")["checks"][1]["slots"],
            [list(range(4, 8)), list(range(8, 12))],
        )
        self.assertEqual(serve.snapshot("螞")["referenceOrder"], list(range(16)))
        self.assertEqual(serve.snapshot("螞")["status"], "agree")
        for glyph, radical, strokes in [("亐", "二", [0, 1]), ("勗", "力", [9, 10])]:
            r = serve.snapshot(glyph)
            self.assertEqual((r["rad"], r["radIds"]), (radical, strokes))
            self.assertGreater(len(r["rs"].split()), 1)
        for c, name in zip("㐡㑙㑞㕄", "耎𦔮灷𢆰"):
            self.assertEqual(serve.snapshot(c)["focus"][1]["label"], name)
        self.assertEqual(serve.snapshot("㑨")["triage"], "equivalent")
        self.assertEqual(serve.snapshot("釜")["focus"][0]["ids"], list(range(4)))
        self.assertEqual(serve.snapshot("㔺")["focus"][2]["ids"], [2, 3])
        self.assertEqual(serve.snapshot("三")["original"], "三")
        for c in "照明森林钟鐘鍾声聲教室米粥":
            r = serve.snapshot(c)
            self.assertEqual(len(r["art"]), len(r["medians"]))
        with closing(sqlite3.connect(
            (serve.OUT / "snapshot.db").as_uri() + "?mode=ro", uri=True
        )) as db:
            for c, raw in db.execute("select c,data from records"):
                r = json.loads(raw)
                self.assertEqual(bool(r["art"]), r["status"] != "gap" or r["draft"], c)
                if r.get("focus"):
                    groups = r["focus"]
                    ids = [i for g in groups for i in g["ids"]]
                    self.assertEqual(sorted(set(ids)), list(range(len(r["art"]))), c)
                    if c not in "釜㔺":
                        self.assertEqual(len(ids), len(set(ids)), c)
                for ref in r["refs"]:
                    self.assertNotEqual(ref["a"], ref["b"])
                    for group in ref["a"] + ref["b"]:
                        self.assertTrue(all(0 <= i < len(r["art"]) for i in group), c)
                for check in r["checks"]:
                    self.assertTrue(check["ordered"], c)


if __name__ == "__main__":
    unittest.main()
