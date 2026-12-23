import csv
import os
from pathlib import Path
import shutil
import sys
import tempfile
from types import SimpleNamespace
import unittest
import zlib

import build
import review


class InventoryTest(unittest.TestCase):
    def test_top_twenty(self):
        with (build.HERE / 'characters.tsv').open(encoding='utf-8') as f:
            rows = list(csv.DictReader(f, delimiter='\t'))
        self.assertEqual([r['hanzi'] for r in rows[:20]], [ch for ch, _ in review.rank()[:20]])
        self.assertEqual(sum(r['parts'] != '-' for r in rows[:20]), 14)
        self.assertTrue(set('佢冇喺') <= {r['hanzi'] for r in rows[:20]})

    def test_select_in_drawing_order(self):
        self.assertEqual(build.indices('4-5,7,6', 7), [3, 4, 6, 5])
        for bad in ('0', '3-2', '1-4,3', '8'):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                build.indices(bad, 7)


class PackTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        self.codec = SimpleNamespace(ROOT=self.root)
        self.file = self.root / 'tools/fixtures' / build.PACK
        self.file.parent.mkdir(parents=True)

    def write(self, count):
        body = b'HZP1' + bytes([count & 127 | 128, count >> 7]) + b'data'
        self.file.write_bytes(body + zlib.crc32(body).to_bytes(4, 'big'))

    def test_accepts_a_complete_pack(self):
        self.write(300)
        self.assertEqual(build.pack_manifest(build.read_pack(self.codec, 300))['characterCount'], 300)

    def test_refuses_missing_damaged_or_outdated(self):
        with self.assertRaisesRegex(SystemExit, 'missing'):
            build.read_pack(self.codec, 300)
        self.write(300)
        with self.assertRaisesRegex(SystemExit, 'repack'):
            build.read_pack(self.codec, 301)
        self.file.write_bytes(self.file.read_bytes()[:-1] + b'\0\0')
        with self.assertRaisesRegex(SystemExit, 'damaged'):
            build.read_pack(self.codec, 300)


class WebRecordsTest(unittest.TestCase):
    """The word pages show the same parts as the app (PackedStrokesTest.kt holds the same cases)."""

    def parts(self, children, child_of, leaves, leaf_of):
        return build.shown_parts(dict(children=children, childOf=child_of, leaves=leaves, leafOf=leaf_of))

    def test_groups_by_direct_child(self):
        self.assertEqual(self.parts('九耎', [0, 1, 1], '九而大', [0, 1, 2]), (['九', '耎'], [0, 1, 1]))

    def test_opens_a_child_without_a_character(self):
        self.assertEqual(self.parts(['亠', '⿱冖儿'], [0, 1, 1], '亠冖儿', [0, 1, 2]),
                         (['亠', '冖', '儿'], [0, 1, 2]))

    def test_never_splits_a_radical(self):
        self.assertEqual(self.parts('冂一', [0, 0, 1], '囗', [0, 0, 0]), (['囗'], [0, 0, 0]))

    def test_site_reads_as_many_files_as_are_written(self):
        site = build.ROOT / 'site'
        self.assertIn(f'SHARDS = {build.WEB_SHARDS},', (site / 'assets/site.js').read_text(encoding='utf-8'))
        self.assertIn(f'STROKE_SHARDS = {build.WEB_SHARDS} ', (site / 'practice_sheet.py').read_text(encoding='utf-8'))


class CorpusTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        tools = Path(os.environ.get('ANIMATOR_DIR', build.ANIMATOR)) / 'tools'
        sys.path.insert(0, str(tools))
        import generate_stroke_data
        cls.codec = generate_stroke_data
        cls.corpus = build.load_corpus(cls.codec)
        with (build.HERE / 'characters.tsv').open(encoding='utf-8') as f:
            cls.rows = list(csv.DictReader(f, delimiter='\t'))
        cls.data = build.generate(cls.codec, cls.corpus, cls.rows)

    def test_reviewed_playback_and_radicals(self):
        row = self.corpus["螞"]
        self.assertEqual(row["radStrokes"], list(range(6)))
        self.assertEqual(row["strokeComponents"], [0] * 6 + [1] * 10)
        rows = build.component_data.apply_expansion(build.release.read(self.codec, self.corpus))
        original = {k: rows[k] for k in build.REFRESHED}
        build.apply_reviews(self.codec, self.corpus, rows)
        self.assertEqual(rows["亐"]["radStrokes"], [0, 1])
        self.assertEqual(rows["勗"]["radStrokes"], [9, 10])
        for c, before in original.items():
            after = rows[c]
            self.assertNotEqual(before["strokes"], after["strokes"])
            if c in build.REFITS:
                self.assertEqual(len(after['strokes']),len(before['strokes']),c)
                if build.REFITS[c]['kind']=='weight':
                    self.assertEqual(before['medians'],after['medians'],c)
            elif c in build.joins.CONTACTS:
                self.assertEqual(before["medians"], after["medians"])
                self.assertEqual(sum(a != b for a, b in zip(before["strokes"], after["strokes"])), 2)
            else:
                self.assertNotEqual(before["medians"], after["medians"])
            for field in ("components", "strokeComponents", "radStrokes"):
                self.assertEqual(before[field], after[field], c)

    def test_non_destructive(self):
        for row in self.rows:
            ch = row['hanzi']
            if row['parts'] == '-':
                self.assertIs(self.data[ch], self.corpus[ch])
            else:
                self.assertNotIn(ch, self.corpus)
                self.assertNotIn(None, self.data[ch]['strokeComponents'])
        self.assertIn('𠮶', self.data)

    def test_radical_and_components(self):
        self.assertEqual(self.data['冇']['radStrokes'], [2, 3])
        self.assertEqual(self.data['喺']['strokeComponents'], [0] * 3 + [1] * 9)
        self.assertEqual(self.data['佢']['medians'][:2], self.corpus['仁']['medians'][:2])
        self.assertEqual(self.data['喎']['components'], ['口', '咼'])
        self.assertEqual(len(self.data['嚿']['medians']), 20)

    def test_seven_stroke_keoi(self):
        record = self.data['佢']
        self.assertEqual(record['strokeComponents'], [0, 0, 1, 1, 1, 1, 1])
        self.assertEqual(record['radStrokes'], [0, 1])
        vertical, baseline = record['medians'][3], record['medians'][6]
        self.assertGreater(vertical[0][1] - vertical[-1][1], 450)
        self.assertLess(abs(vertical[-1][0] - vertical[0][0]), 100)
        self.assertGreater(baseline[-1][0] - baseline[0][0], 450)
        self.assertLess(abs(baseline[-1][1] - baseline[0][1]), 100)

    def test_thirty_most_frequent_gaps_covered(self):
        missing = [ch for ch, _ in review.rank() if ch not in self.corpus]
        self.assertTrue(set(missing[:30]) <= self.data.keys())

    def test_outline_and_median_share_transform(self):
        donor = dict(strokes=['M 10 100 L 30 200 Z'], medians=[[[10, 100], [30, 200]]])
        paths, medians = build.transform(self.codec, donor, '', '150,180,100,300')
        self.assertEqual(paths, ['M 150 600 L 180 800 Z'])
        self.assertEqual(medians, [[[150, 600], [180, 800]]])

    def test_reject_wrong_order_and_overwrite(self):
        row = next(r for r in self.rows if r['hanzi'] == '佢')
        for change in (dict(order='321515'), dict(order='2312511'), dict(hanzi='仁')):
            with self.subTest(change=change), self.assertRaises(ValueError):
                build.generate(self.codec, self.corpus, [row | change])


if __name__ == '__main__':
    unittest.main()
