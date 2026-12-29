"""Tests of the static pages and the word page renderer.

    python3 -m unittest discover -s site                         # URL rules only
    SZDICT_DATA=<dist>/data python3 -m unittest discover -s site # and rendering, from a release's datasets
"""
from __future__ import annotations

import gzip
from http.client import HTTPConnection
from http.server import ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import sqlite3
import struct
import tempfile
import threading
from types import SimpleNamespace
import unittest
from unittest import mock
from urllib.parse import unquote
import zlib

import generate as g
import server
import ui


class AppRouteTest(unittest.TestCase):
    """GLB-113: every page with an app route opens the app, by the service worker, the page or its button."""

    def test_the_same_pages_open_the_app_everywhere(self):
        root = Path(__file__).resolve().parents[1]
        worker = (root / "app/composeApp/src/wasmJsMain/resources/sw.js").read_text("utf-8")
        script = (root / "site/assets/site.js").read_text("utf-8")
        routes = {
            "sw.js": re.compile(re.search(r"const APP_ROUTE = /(.+)/;", worker).group(1)),
            "site.js": re.compile(re.search(r"var HAS_APP_ROUTE = /(.+)/;", script).group(1)),
            "HEAD_SCRIPT": re.compile(re.search(r"&&/(\^.+?\$)/\.test\(p\)", g.HEAD_SCRIPT).group(1)),
        }
        opens = ["/", "/zh", "/yue", "/zh/search", "/zh/hsk", "/zh/hsk/3", "/reading", "/ocr", "/privacy",
                 "/zh-hans/word/%E6%B0%B4/shui3", "/yue-hant/word/%E6%B0%B4", "/en/word/water",
                 "/zh/grammar/some-lesson-a1b2c3", "/yue/grammar/some-lesson-a1b2c3"]
        for name, route in routes.items():
            for path in opens:
                with self.subTest(name=name, path=path):
                    self.assertTrue(route.search(path[1:] if name == "sw.js" else path))
            with self.subTest(name=name, path="/credits"):
                self.assertFalse(route.search("credits" if name == "sw.js" else "/credits"))


class OpensOnRequestTest(unittest.TestCase):
    """GLB-113: a page opens the web app only through a link that says so."""

    def test_the_page_script_navigates_only_on_submit(self):
        script = (Path(g.HERE) / "assets/site.js").read_text("utf-8")
        moves = re.findall(r".*location\.(?:assign|replace)\(.*", script)
        self.assertEqual(1, len(moves), moves)
        self.assertIn('addEventListener("submit"', moves[0])

    def test_links_into_the_app_name_it(self):
        for key in ("app.web", "en.open", "reading.button", "ocr.button"):
            with self.subTest(key=key):
                english, hans, hant = ui.LABELS[key]
                self.assertIn("web app", english)
                self.assertIn("网页版", hans)
                self.assertIn("網頁版", hant)


class ReadingSlugTest(unittest.TestCase):
    """The same cases as RoutesTest in app/core: the app and the pages must write the same URLs."""

    def test_cases(self):
        self.assertEqual("dian4-nao3", g.reading_slug("dian4 nao3"))
        self.assertEqual("nv3-ren2", g.reading_slug("nü3 ren2"))
        self.assertEqual("lv4", g.reading_slug("lu:4"))
        self.assertEqual("yi1-shi4-yi1-er4-shi4-er4", g.reading_slug("yi1 shi4 yi1 , er4 shi4 er4"))
        self.assertEqual("Wang2", g.reading_slug("Wang2"))
        self.assertEqual("_", g.reading_slug(""))

    def test_word_url(self):
        self.assertEqual("/zh-hans/word/电脑/dian4-nao3", g.word_url("zh", "hans", "电脑", "dian4-nao3"))
        self.assertEqual("/yue-hant/word/一係%2E%2E%2E一係/jat1-hai6-jat1-hai6",
                         g.word_url("yue", "hant", "一係...一係", "jat1-hai6-jat1-hai6").replace("...", "%2E%2E%2E"))
        self.assertEqual("https://szdict.com/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3",
                         g.absolute("/zh-hans/word/电脑/dian4-nao3"))


class PracticeRouteTest(unittest.TestCase):
    def test_practice_sheet_urls(self):
        import server
        m = server.PRACTICE.match("/zh-hans/word/电脑/dian4-nao3/practice.pdf")
        self.assertEqual(m.groups(), ("zh", "hans", "电脑", "dian4-nao3"))
        self.assertIsNone(server.WORD.match("/zh-hans/word/电脑/dian4-nao3/practice.pdf"))
        self.assertIsNone(server.PRACTICE.match("/zh-hans/word/电脑/practice.pdf"))


@unittest.skipUnless(__import__("importlib").util.find_spec("reportlab"), "reportlab is not installed")
class PracticeSheetTest(unittest.TestCase):
    def test_plan_never_splits_and_fills_the_last_page(self):
        import practice_sheet as ps
        # Three tall characters: two pages, the word rows on the last with the last character.
        pages = ps.plan([150.0, 150.0, 150.0], 3, 200.0, 230.0)
        self.assertEqual([p for p, _, _ in pages], [[0], [1, 2]] if 150 * 2 + ps.GAP + ps.word_height(1) <= 230 else [[0], [1], [2]])
        self.assertGreaterEqual(pages[-1][2], 1)

    def test_stroke_archive_keeps_a_limited_number_of_glyphs(self):
        # Keeping every decoded character made the service grow until its memory limit killed it (2026-12-28).
        import practice_sheet as ps
        chars = [chr(0x4E00 + i) for i in range(ps.StrokeArchive.MAX_GLYPHS + 50)]
        with tempfile.TemporaryDirectory() as folder:
            for ch in chars:
                # Two characters per archive; no strokes, and a part label that names the character.
                records = [bytes([0, 2, len(c.encode())]) + c.encode() for c in (chr(ord(ch) + ps.STROKE_SHARDS), ch)]
                directory = struct.pack("<IIIIII", ord(ch) + ps.STROKE_SHARDS, 0, len(records[0]),
                                        ord(ch), len(records[0]), len(records[1]))
                raw = b"HZB1" + struct.pack("<II", 2, len(directory)) + bytes(8) + directory + b"".join(records)
                (Path(folder) / f"{ord(ch) % ps.STROKE_SHARDS}.hzb").write_bytes(raw)
            archive = ps.StrokeArchive(Path(folder))
            for ch in chars + chars[:3]:             # the first ones again, after they were dropped
                self.assertEqual([ch], archive.get(ch).components)
                self.assertIs(archive.get(ch), archive.get(ch))
            self.assertIsNone(archive.get("鿿"))     # no archive
            self.assertEqual(ps.StrokeArchive.MAX_GLYPHS, len(archive._glyphs))

    def test_sheets_are_kept_on_disk(self):
        import practice_sheet as ps
        with mock.patch.dict(os.environ, {"CACHE_DIRECTORY": "/var/cache/szdict-pages"}):
            self.assertEqual(Path("/var/cache/szdict-pages/practice"), ps.sheets_folder())
        with mock.patch.dict(os.environ), mock.patch.object(ps.sys, "platform", "linux"):
            os.environ.pop("CACHE_DIRECTORY", None)
            self.assertEqual(Path("/var/tmp/szdict-pages/practice"), ps.sheets_folder())   # /tmp is memory on the host


DATA = Path(os.environ.get("SZDICT_DATA", Path(__file__).resolve().parents[1]
                           / "app/composeApp/build/dist/wasmJs/productionExecutable/data"))


@unittest.skipUnless((DATA / "mandarin.db").is_file(), "no release datasets (set SZDICT_DATA)")
class RenderTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        g.Assets.version = "test"
        cls.zh = g.Dataset(DATA, g.MODES["zh"])
        cls.yue = g.Dataset(DATA, g.MODES["yue"])

    def test_word_page(self):
        html = g.render_word(self.zh, "hans", "电脑", "dian4-nao3")
        self.assertIsNotNone(html)
        self.assertIn('<link rel="canonical" href="https://szdict.com/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3">', html)
        self.assertIn('hreflang="zh-Hant" href="https://szdict.com/zh-hant/word/%E9%9B%BB%E8%85%A6/dian4-nao3?hl=zh-Hant"', html)
        self.assertIn('hreflang="zh-Hans" href="https://szdict.com/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3?hl=zh-Hans"', html)
        self.assertIn('hreflang="x-default" href="https://szdict.com/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3"', html)
        self.assertIn('data-strokes="电"', html)
        # MED-090: the practice sheet of the word, in a new tab.
        self.assertIn('href="/zh-hans/word/电脑/dian4-nao3/practice.pdf" target="_blank"', html)
        self.assertIn('<html lang="en"', html)

    def test_word_page_languages(self):
        """GLB-115: Simplified Chinese on the Simplified page, Traditional on the Traditional page."""
        hans = g.render_word(self.zh, "hans", "电脑", "dian4-nao3", "zh-Hans")
        self.assertIn('<html lang="zh-Hans"', hans)
        self.assertIn('<link rel="canonical" href="https://szdict.com/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3?hl=zh-Hans">', hans)
        self.assertIn(">笔顺<", hans)
        self.assertIn('?hl=zh-Hans"', hans)                    # links stay in the language
        hant = g.render_word(self.zh, "hant", "電腦", "dian4-nao3", "zh-Hant")
        self.assertIn('<link rel="canonical" href="https://szdict.com/zh-hant/word/%E9%9B%BB%E8%85%A6/dian4-nao3?hl=zh-Hant">', hant)
        self.assertIn(">筆順<", hant)
        # Traditional interface on the Simplified page names the Traditional page.
        mixed = g.render_word(self.zh, "hans", "电脑", "dian4-nao3", "zh-Hant")
        self.assertIn('<link rel="canonical" href="https://szdict.com/zh-hant/word/%E9%9B%BB%E8%85%A6/dian4-nao3?hl=zh-Hant">', mixed)
        self.assertNotIn('rel="alternate" hreflang', mixed)
        # The English page of the other script stays canonical on its own, outside the language set.
        other = g.render_word(self.zh, "hant", "電腦", "dian4-nao3")
        self.assertIn('<link rel="canonical" href="https://szdict.com/zh-hant/word/%E9%9B%BB%E8%85%A6/dian4-nao3">', other)
        self.assertNotIn('rel="alternate" hreflang', other)
        # A word written alike in both scripts: its canonical page in each language.
        same = g.render_word(self.zh, "hans", "你好", "ni3-hao3", "zh-Hant")
        self.assertIn('rel="canonical" href="https://szdict.com/zh-hans/word/%E4%BD%A0%E5%A5%BD/ni3-hao3?hl=zh-Hant"', same)
        self.assertIn('hreflang="en" href="https://szdict.com/zh-hans/word/%E4%BD%A0%E5%A5%BD/ni3-hao3"', same)

    def test_traditional_page_and_same_form_canonical(self):
        self.assertIsNotNone(g.render_word(self.zh, "hant", "電腦", "dian4-nao3"))
        # 你好 is written alike in both scripts: the Traditional URL names the Simplified one.
        html = g.render_word(self.zh, "hant", "你好", "ni3-hao3")
        self.assertIn('href="https://szdict.com/zh-hans/word/%E4%BD%A0%E5%A5%BD/ni3-hao3"', html)

    def test_shared_headword_lists_every_entry(self):
        entries = g.word_entries(self.zh, "hans", "干", "gan1")
        self.assertGreater(len(entries), 1)
        self.assertIn("entries are written", g.render_word(self.zh, "hans", "干", "gan1"))

    def test_unknown_word(self):
        self.assertIsNone(g.render_word(self.zh, "hans", "电脑", "dian4"))
        self.assertIsNone(g.render_word(self.zh, "hans", "不存在的词", "_"))

    def test_cantonese_page(self):
        self.assertIsNotNone(g.render_word(self.yue, "hant", "唔該", "m4-goi1"))

    def test_headword_without_reading(self):
        # One word: a redirect to it. Several readings: a page listing each. None: not found.
        self.assertEqual(g.render_headword(self.zh, "hans", "恨不得"),
                         ("redirect", "/zh-hans/word/恨不得/hen4-bu5-de5"))
        kind, html = g.render_headword(self.zh, "hans", "行")
        self.assertEqual(kind, "page")
        for slug in ("xing2", "hang2"):
            self.assertIn(f'href="/zh-hans/word/行/{slug}"', html)
        self.assertIn('<meta name="robots" content="noindex">', html)
        self.assertIsNone(g.render_headword(self.zh, "hans", "不存在的词"))

    def test_script_switch(self):
        html = g.render_word(self.zh, "hans", "电脑", "dian4-nao3")
        self.assertIn('<a href="/zh-hant/word/電腦/dian4-nao3" data-script-pick="hant">', html)
        self.assertIn('data-script-pick="hans" aria-current=true', html)

    def test_hsk_words_counted_once(self):
        # 多 is listed at HSK 1 and HSK 2: "words up to HSK 2" is fewer than the two lists together.
        counts = self.zh.hsk_counts()
        self.assertLess(self.zh.hsk_words_through(2), counts[1] + counts[2])
        self.assertEqual(self.zh.hsk_words_through(1), counts[1])

    def test_earlier_links_resolve(self):
        e = next(iter(self.zh.entries.values()))
        self.assertIs(self.zh.by_key(e.key), e)
        self.assertIsNone(self.zh.by_key("ffffffffffffffff"))


def make_english_db(path: Path) -> None:
    """A tiny packs/english.db after contract/SCHEMA.md ("packs/english.db"): bank, banked, apple(s),
    seat belt, Marcus."""
    zdict = "n. vt. vi. a. 银行 [医] ".encode("utf-8")
    db = sqlite3.connect(path)
    db.executescript("""
        CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
        CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL);
        CREATE TABLE en(key TEXT NOT NULL, id INTEGER NOT NULL, word TEXT, use INTEGER NOT NULL, phon TEXT,
          forms TEXT, PRIMARY KEY(key, id)) WITHOUT ROWID;
        CREATE TABLE en_form(key TEXT NOT NULL, head TEXT NOT NULL, form TEXT, PRIMARY KEY(key, head)) WITHOUT ROWID;
        CREATE TABLE body(block INTEGER PRIMARY KEY, data BLOB NOT NULL);
    """)
    db.execute("INSERT INTO meta VALUES ('pack_version', '2026.12.20')")
    db.execute("INSERT INTO body_dict VALUES (1, ?)", (zdict,))
    rows = [
        ("apple", None, 20, "ˈæpl", "s0", "n. 苹果, 家伙"),
        ("bank", None, 5, "bæŋk", "p0d0i030s0",
         "n. 银行, 堤, 岸\nvt. 存入银行; 筑堤\nvi. 存款\n[医] 库\n[网络] 银行业"),
        ("banked", None, 60, "bæŋkt", None, "a. 有堤的, (使)倾斜的"),
        ("go", None, 1, "gəʊ", "i031/p:went/d:gone", "vi. 去"),
        ("marcus", "Marcus", 130, "ˈmɑːkəs", None, "n. 马库斯（男子名）"),
        ("seat belt", None, 140, None, "s0", "n. 安全带"),
    ]
    db.executemany("INSERT INTO en VALUES (?,?,?,?,?,?)", [(k, i, *r) for i, (k, *r, _) in enumerate(rows)])
    db.executemany("INSERT INTO en_form VALUES (?,'go',NULL)", [("went",), ("gone",)])
    co = zlib.compressobj(9, zlib.DEFLATED, -15, 9, zlib.Z_DEFAULT_STRATEGY, zdict)
    db.execute("INSERT INTO body VALUES (0, ?)", (co.compress("\0".join(r[-1] for r in rows).encode("utf-8")) + co.flush(),))
    db.commit()
    db.close()


class LabelsTest(unittest.TestCase):
    def test_every_label_has_three_languages_with_the_same_arguments(self):
        for key, row in ui.LABELS.items():
            self.assertEqual(3, len(row), key)
            self.assertTrue(all(x for x in row), key)
            names = [set(re.findall(r"\{(\w+)\}", x)) for x in row]
            self.assertEqual(names[0], names[1], key)
            self.assertEqual(names[0], names[2], key)

    def test_hl(self):
        self.assertEqual("zh-Hans", ui.parse_hl("zh-hans"))
        self.assertEqual("zh-Hant", ui.parse_hl("ZH_HANT"))
        self.assertEqual("en", ui.parse_hl("en"))
        self.assertIsNone(ui.parse_hl("fr"))
        self.assertIsNone(ui.parse_hl(""))
        self.assertEqual("", ui.hl_query("en"))
        self.assertEqual("?hl=zh-Hant", ui.hl_query("zh-Hant"))

    def test_localized_links(self):
        html = ('<a href="/zh/hsk/3">x</a><a href="/assets/site.css?v=1">y</a><a href="/zh/hsk/3#characters">z</a>'
                '<a href="https://tatoeba.org">w</a><a href="/zh/search?q=a">s</a>')
        out = g.localize_links(html, "zh-Hant")
        self.assertIn('href="/zh/hsk/3?hl=zh-Hant"', out)
        self.assertIn('href="/assets/site.css?v=1"', out)
        self.assertIn('href="/zh/hsk/3?hl=zh-Hant#characters"', out)
        self.assertIn('href="https://tatoeba.org"', out)
        self.assertIn('href="/zh/search?q=a&hl=zh-Hant"', out)
        self.assertEqual(html, g.localize_links(html, "en"))


class EnglishTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        g.Assets.version = "test"
        cls.tmp = tempfile.TemporaryDirectory()
        path = Path(cls.tmp.name) / "english.db"
        make_english_db(path)
        cls.en = g.EnglishDataset(path)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def test_url_round_trip(self):
        for word in ("bank", "seat belt", "Marcus", "rock 'n' roll", "AC/DC", "café", "50%"):
            url = g.en_word_url(word)
            segment = url[len("/en/word/"):]
            self.assertNotIn("/", segment)
            self.assertNotIn(" ", segment)
            self.assertEqual(word, unquote(segment))
        self.assertEqual("/en/word/seat%20belt", g.en_word_url("seat belt"))
        self.assertEqual("https://szdict.com/en/word/seat%20belt?hl=zh-Hans", g.absolute("/en/word/seat belt", "zh-Hans"))

    def test_keys_and_audio_slugs(self):
        self.assertEqual("seat belt", g.en_key("  Seat-Belt "))
        self.assertEqual("rock 'n' roll", g.en_key("Rock ’n’ Roll"))
        self.assertEqual("e-2", g.en_key("e-2"))
        self.assertEqual("cafe_au_lait", g.en_audio_slug("Café au lait"))
        self.assertEqual("/data/packs/audio-en/se/seat_belt.ogg", g.en_audio_url("seat belt"))
        self.assertIsNone(g.en_audio_url("…"))

    def test_resolve(self):
        self.assertEqual("bank", self.en.resolve("bank")[0].word)
        self.assertEqual((None, "apple"), self.en.resolve("apples"))
        self.assertEqual((None, "seat belt"), self.en.resolve("Seat-Belt"))
        self.assertEqual((None, "go"), self.en.resolve("went"))
        self.assertEqual(["go", "bank", "apple"], self.en.sitemap_words(3))
        self.assertEqual((None, "Marcus"), self.en.resolve("marcus"))
        self.assertEqual((None, None), self.en.resolve("nowhere"))
        self.assertIsNone(g.render_english(self.en, "nowhere"))

    def test_line_markers(self):
        self.assertEqual((["n."], ["银行", "堤", "岸"]), g.en_line("n. 银行, 堤, 岸"))
        self.assertEqual((["[医]"], ["库"]), g.en_line("[医] 库"))
        self.assertEqual((["vt.", "vi."], ["打"]), g.en_line("vt. & vi. 打"))
        self.assertEqual(([], ["CD-ROM"]), g.en_line("CD-ROM"))

    def test_bank(self):
        html = g.render_english(self.en, "bank")
        self.assertIn('<span class="hw" lang="en">bank</span>', html)
        self.assertIn("/bæŋk/", html)
        self.assertIn('data-audio="/data/packs/audio-en/ba/bank.ogg" data-tts="bank"', html)
        self.assertIn('data-t="en.band1">Top 1k<', html)
        self.assertIn('data-t="mk.noun">Noun<', html)
        self.assertIn('data-t="mk.vt">Transitive verb<', html)
        self.assertIn('data-t="mk.med">Medicine<', html)
        self.assertIn('data-t="mk.web">Internet<', html)
        # Each Chinese term searches the app for itself; no entry is guessed.
        self.assertIn('href="/zh/search?q=%E9%93%B6%E8%A1%8C" data-term="银行">银行</a>', html)
        self.assertIn('data-term="筑堤"', html)
        self.assertNotIn("/zh-hans/word/", html)
        self.assertIn('<a href="/en/word/banked" lang="en">banked</a>', html)
        self.assertIn('<span lang="en">banking</span>', html)
        self.assertIn('href="/en/word/bank?app=1"', html)
        self.assertIn('<link rel="canonical" href="https://szdict.com/en/word/bank">', html)
        self.assertIn('<link rel="alternate" hreflang="zh-Hant" href="https://szdict.com/en/word/bank?hl=zh-Hant">', html)
        self.assertIn('<link rel="alternate" hreflang="x-default" href="https://szdict.com/en/word/bank">', html)

    def test_banked_names_its_lemma(self):
        html = g.render_english(self.en, "banked")
        self.assertIn('<p class="form-of" data-t="en.form_of"', html)
        self.assertIn('>past tense</span>', html)
        self.assertIn('>past participle</span>', html)
        self.assertIn('<a href="/en/word/bank" lang="en">bank</a>', html)
        self.assertIn('data-term="倾斜的"', html)     # "(使)" dropped from the query, kept in the text
        self.assertIn(">(使)倾斜的</a>", html)

    def test_languages(self):
        html = g.render_english(self.en, "seat belt", "zh-Hans")
        self.assertIn('<html lang="zh-Hans" data-ui="zh-Hans"', html)
        self.assertIn('<link rel="canonical" href="https://szdict.com/en/word/seat%20belt?hl=zh-Hans">', html)
        self.assertIn(">名词<", html)
        self.assertIn('href="/en/word/seat%20belt?hl=zh-Hant" hreflang="zh-Hant" lang="zh-Hant" data-hl="zh-Hant"', html)
        self.assertIn('href="/en/word/seat%20belt" hreflang="en"', html)
        labels = json.loads(re.search(r'<script type="application/json" id="ui-labels">(.*?)</script>', html).group(1))
        self.assertEqual(["en", "zh-Hans", "zh-Hant"], labels["langs"])
        self.assertEqual(["Noun", "名词", "名詞"], labels["labels"]["mk.noun"])
        self.assertEqual(3, len(labels["labels"]["_title"]))
        self.assertEqual(3, len(set(labels["labels"]["brand"])))
        # every marked label on the page is in the switch's data
        for key in set(re.findall(r'data-t="([^"]+)"', html)):
            self.assertIn(key, labels["labels"])
        self.assertIn('<a href="/" class="brand">'.replace('"/"', '"/?hl=zh-Hans"'), html)

    def test_sitemap(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            urls = [g.en_word_url(w) for w in self.en.sitemap_words()]
            count = g.sitemaps(root, [("main", ["/zh/hsk", ("/zh/hsk", "zh-Hans")], "2026-12-20"),
                                      ("en", urls, "2026-12-20")])
            self.assertEqual(8, count)
            en = gzip.decompress((root / "sitemap-en-1.xml.gz").read_bytes()).decode()
            self.assertIn("<loc>https://szdict.com/en/word/seat%20belt</loc>", en)
            self.assertIn("<loc>https://szdict.com/en/word/Marcus</loc>", en)
            main = gzip.decompress((root / "sitemap-main-1.xml.gz").read_bytes()).decode()
            self.assertIn("<loc>https://szdict.com/zh/hsk?hl=zh-Hans</loc>", main)
            self.assertIn("sitemap-en-1.xml.gz", (root / "sitemap.xml").read_text())


def make_grammar_db(path: Path) -> None:
    """A tiny packs/grammar.db after contract/SCHEMA.md ("packs/grammar.db"): two points of HSK 3, one
    lesson with every kind of block, one outside the syllabus."""
    ba = {"w": "从来", "h": "從來", "k": "00000000000000aa"}
    body = {"pat": [[{"t": f"Pattern {n} + "}, ba] for n in range(1, 6)],
            "x": [{"b": "p", "r": [{"t": "Use "}, ba, {"t": " with <care>", "s": 1}]}, {"b": "h", "l": 1, "r": [{"t": "Heading"}]},
                  {"b": "pat", "r": [{"t": "Subj. + "}, ba]},
                  {"b": "ex", "bad": 1, "x": [["从来吃", "從來吃", "cónglái chī", "wrong"]]},
                  {"b": "tab", "h": [[{"t": "A"}], [{"t": "B"}]], "c": [[[{"t": "a1"}], [{"t": "b1"}]]]},
                  {"b": "ol", "i": [[{"t": "one"}], [{"t": "two"}]]}],
            "ex": [["他从来不吃肉。", "他從來不吃肉。", "Tā cónglái bù chī ròu.", "He never eats meat.", [0, 1, 0, 0, 2, 1, 0, 1, 0, 0, 1, 0, 0, 1, 0]]],
            "see": ["bbbbb2"], "src": [{"t": "Adapted from "}, {"t": "a wiki", "u": "https://example.org/x"}]}

    def deflate(value) -> bytes:
        c = zlib.compressobj(9, zlib.DEFLATED, -15)
        return c.compress(json.dumps(value, ensure_ascii=False).encode()) + c.flush()

    db = sqlite3.connect(path)
    db.executescript("""CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
        CREATE TABLE category(id INTEGER PRIMARY KEY, en TEXT, hans TEXT, hant TEXT);
        CREATE TABLE point(id INTEGER PRIMARY KEY, level INTEGER, ord INTEGER, category INTEGER, hans TEXT, hant TEXT,
          gloss_en TEXT, gloss_hans TEXT, gloss_hant TEXT);
        CREATE TABLE lesson(id TEXT PRIMARY KEY, slug TEXT, title TEXT, levels TEXT, body BLOB);
        CREATE TABLE point_lesson(point INTEGER, ord INTEGER, lesson TEXT, PRIMARY KEY(point, ord)) WITHOUT ROWID;
        CREATE TABLE word(key BLOB PRIMARY KEY, hans TEXT, hant TEXT) WITHOUT ROWID;
        CREATE TABLE word_lesson(key BLOB, ord INTEGER, lesson TEXT, PRIMARY KEY(key, ord)) WITHOUT ROWID;
        INSERT INTO category VALUES(1, 'Word classes', '词类', '詞類');
        INSERT INTO point VALUES(1, 3, 0, 1, '从来', '從來', 'Always', '一直', '一直'), (2, 3, 1, 1, '把', '把', 'Object first', '处置', '處置');
        INSERT INTO point_lesson VALUES(1, 0, 'aaaaa1'), (2, 0, 'aaaaa1'), (2, 1, 'bbbbb2');""")
    db.execute("INSERT INTO lesson VALUES('aaaaa1', 'always-with-conglai', ?, '[3]', ?)",
               (json.dumps([{"t": "Always with "}, ba], ensure_ascii=False), deflate(body)))
    db.execute("INSERT INTO lesson VALUES('bbbbb2', 'other', ?, '[3, 7]', ?)", (json.dumps([{"t": "Other"}]), deflate({"x": []})))
    db.execute("INSERT INTO word VALUES(?, '从来', '從來')", (bytes.fromhex("00000000000000aa"),))
    db.execute("INSERT INTO word_lesson VALUES(?, 0, 'aaaaa1')", (bytes.fromhex("00000000000000aa"),))
    db.commit()
    db.close()


class NoWords:
    """A dataset without the words the lessons name: they stay plain text."""

    def __init__(self, mode: str = "zh"):
        self.mode = g.MODES[mode]

    def lesson_word(self, run: dict):
        return None


class CantoneseWords(NoWords):
    """從來 in two readings; the lessons are about the second."""
    taught = {2}

    def __init__(self):
        super().__init__("yue")
        self.entries = [g.Entry(self.mode, i, "從來", "从来", jy, jy, f"{i:016x}", [], 0, None, "", None)
                        for i, jy in ((1, "cung4 loi6"), (2, "cung4 loi4"))]
        self.by_form = {"hans": {"从来": self.entries}}

    lesson_word = g.Dataset.lesson_word


class GrammarTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        g.Assets.version = "test"
        cls.tmp = tempfile.TemporaryDirectory()
        path = Path(cls.tmp.name) / "grammar.db"
        make_grammar_db(path)
        cls.grammar = g.GrammarDataset(path)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def test_resolve(self):
        lesson = self.grammar.lessons["aaaaa1"]
        self.assertEqual("/zh/grammar/always-with-conglai-aaaaa1", lesson.url)
        for segment in ("always-with-conglai-aaaaa1", "aaaaa1", "renamed-aaaaa1"):
            self.assertIs(lesson, self.grammar.resolve(segment))
        for segment in ("aaaaa", "always-with-conglai", "xaaaaa1", "zzzzz9"):
            self.assertIsNone(self.grammar.resolve(segment))
        self.assertEqual([lesson], self.grammar.of_words(["00000000000000aa", "00000000000000aa", "00000000000000bb"]))

    def test_lesson_page(self):
        html = g.render_lesson(NoWords(), self.grammar, self.grammar.lessons["aaaaa1"])
        self.assertIn("<title>Always with 从来 | Chinese grammar | Shenzhen Dictionary</title>", html)
        self.assertIn('<link rel="canonical" href="https://szdict.com/zh/grammar/always-with-conglai-aaaaa1">', html)
        self.assertIn('<span data-hant="從來" lang="zh-Hans">从来</span>', html)
        self.assertIn("<strong> with &lt;care&gt;</strong>", html)
        self.assertIn("2 more patterns", html)                      # five patterns, three shown
        self.assertIn('<ul class="card g-examples g-bad">', html)
        self.assertEqual(1, html.count('data-tts="'))               # an incorrect sentence is not played
        self.assertIn("<ol><li>one</li><li>two</li></ol>", html)
        self.assertIn('href="/zh/hsk/3#g2"', html)
        self.assertIn('<span class="gl-level hsk3">HSK 3–9</span>', html)
        self.assertIn('<a href="https://example.org/x">a wiki</a>', html)
        labels = json.loads(re.search(r'<script type="application/json" id="ui-labels">(.*?)</script>', html).group(1))
        self.assertEqual(["Always", "一直", "一直"], labels["labels"]["g.point.1"])
        for key in set(re.findall(r'data-t="([^"]+)"', html)):
            self.assertIn(key, labels["labels"])

    def test_lessons_by_level_those_without_one_last(self):
        lessons = [SimpleNamespace(levels=l) for l in ([], [5], [2, 7])]
        with mock.patch.object(self.grammar, "of_words", return_value=lessons):
            self.assertEqual([[2, 7], [5], []], [l.levels for l in self.grammar.of_entries(CantoneseWords(), [])])

    def test_cantonese(self):
        """The same lessons with Cantonese entries behind the words, found by their form (DATA-219)."""
        ds, lesson = CantoneseWords(), self.grammar.lessons["aaaaa1"]
        self.assertEqual([], self.grammar.of_entries(ds, ds.entries[:1]))
        self.assertEqual([lesson], self.grammar.of_entries(ds, ds.entries))
        html = g.render_lesson(ds, self.grammar, lesson)
        self.assertIn('data-mode="yue"', html)
        self.assertIn('<link rel="canonical" href="https://szdict.com/zh/grammar/always-with-conglai-aaaaa1">', html)
        self.assertIn(f'href="{ds.entries[1].url_in("hans")}"', html)
        self.assertNotIn(f'href="{ds.entries[0].url_in("hans")}"', html)
        self.assertIn('href="/yue/grammar/other-bbbbb2"', html)
        self.assertIn('href="/yue/grammar/always-with-conglai-aaaaa1?app=1"', html)

    def test_level_section(self):
        with ui.language("zh-Hans"):
            html = g.grammar_section(self.grammar, 3)
        self.assertIn('<h2 id="grammar-h"><span data-t="hsk.level_grammar"', html)
        self.assertIn('<span class="count">2</span>', html)
        self.assertEqual(1, html.count('class="g-cat"'))
        self.assertIn(">词类</h3>", html)
        self.assertEqual(2, html.count('href="/zh/grammar/always-with-conglai-aaaaa1"'))


class ServerTest(unittest.TestCase):
    """The service's routes for English words, lessons and languages, on a release with only those packs."""

    @classmethod
    def setUpClass(cls):
        g.Assets.version = "test"
        cls.tmp = tempfile.TemporaryDirectory()
        root = Path(cls.tmp.name)
        (root / "data" / "packs").mkdir(parents=True)
        make_english_db(root / "data" / "packs" / "english.db")
        (root / "index.html").write_text("APP SHELL")
        release = server.Release.__new__(server.Release)
        release.root, release.name, release.datasets = root, "test", {}
        release.english = g.EnglishDataset(root / "data" / "packs" / "english.db")
        make_grammar_db(root / "data" / "packs" / "grammar.db")
        release.grammar = g.GrammarDataset(root / "data" / "packs" / "grammar.db")
        release.datasets.update(zh=NoWords(), yue=NoWords("yue"))
        release.not_found = {"en": b"NOT FOUND", "zh-Hans": "未找到".encode()}
        release.etag = '"test-test"'
        handler = type("H", (server.Handler,), {"release": release, "preview": False})
        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        threading.Thread(target=cls.httpd.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.httpd.shutdown()
        cls.httpd.server_close()
        cls.tmp.cleanup()

    def get(self, path: str):
        c = HTTPConnection("127.0.0.1", self.httpd.server_address[1])
        c.request("GET", path)
        r = c.getresponse()
        body = r.read().decode()
        c.close()
        return r, body

    def test_routes(self):
        r, body = self.get("/en/word/bank")
        self.assertEqual(200, r.status)
        self.assertIn("/bæŋk/", body)
        r, body = self.get("/en/word/seat%20belt?hl=zh-Hant")
        self.assertEqual(200, r.status)
        self.assertIn('<html lang="zh-Hant"', body)
        self.assertTrue(r.getheader("ETag").endswith('-zh-Hant"'))
        r, _ = self.get("/en/word/apples?hl=zh-Hans")
        self.assertEqual(301, r.status)
        self.assertEqual("/en/word/apple?hl=zh-Hans", r.getheader("Location"))
        r, _ = self.get("/en/word/Seat-Belt")
        self.assertEqual("/en/word/seat%20belt", r.getheader("Location"))
        r, body = self.get("/en/word/nowhere")
        self.assertEqual((404, "NOT FOUND"), (r.status, body))
        r, body = self.get("/en/word/nowhere?hl=zh-Hans")
        self.assertEqual((404, "未找到"), (r.status, body))
        r, body = self.get("/en/word/bank?app=1")
        self.assertEqual((200, "APP SHELL"), (r.status, body))

    def test_lesson_routes(self):
        r, body = self.get("/zh/grammar/always-with-conglai-aaaaa1?hl=zh-Hant")
        self.assertEqual(200, r.status)
        self.assertIn('<html lang="zh-Hant"', body)
        r, _ = self.get("/zh/grammar/aaaaa1?hl=zh-Hans")
        self.assertEqual((301, "/zh/grammar/always-with-conglai-aaaaa1?hl=zh-Hans"), (r.status, r.getheader("Location")))
        r, _ = self.get("/yue/grammar/aaaaa1")
        self.assertEqual((301, "/yue/grammar/always-with-conglai-aaaaa1"), (r.status, r.getheader("Location")))
        r, _ = self.get("/yue/grammar/always-with-conglai-aaaaa1")
        self.assertEqual(200, r.status)
        r, _ = self.get("/zh/grammar/nothing-zzzzz9")
        self.assertEqual(404, r.status)
        r, body = self.get("/zh/grammar/always-with-conglai-aaaaa1?app=1")
        self.assertEqual((200, "APP SHELL"), (r.status, body))


if __name__ == "__main__":
    unittest.main()
