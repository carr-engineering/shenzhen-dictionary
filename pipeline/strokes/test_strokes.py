import csv
import os
from pathlib import Path
import sys
import unittest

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
