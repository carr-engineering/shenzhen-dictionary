"""Tests of the static pages and the word page renderer.

    python3 -m unittest discover -s site                         # URL rules only
    SZDICT_DATA=<dist>/data python3 -m unittest discover -s site # and rendering, from a release's datasets
"""
from __future__ import annotations

import os
from pathlib import Path
import unittest

import generate as g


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
        self.assertIn('hreflang="zh-Hant"', html)
        self.assertIn('data-strokes="电"', html)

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

    def test_earlier_links_resolve(self):
        e = next(iter(self.zh.entries.values()))
        self.assertIs(self.zh.by_key(e.key), e)
        self.assertIsNone(self.zh.by_key("ffffffffffffffff"))


if __name__ == "__main__":
    unittest.main()
