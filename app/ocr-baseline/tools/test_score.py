"""Regression checks for the missing-box sentinels found in the real ReCTS sample."""
import argparse
import unittest

from score import Tally, inside, poly, score


class MissingBoxTest(unittest.TestCase):
    def test_degenerate_polygon_contains_no_points(self):
        self.assertFalse(inside((30, 30), poly([-1] * 8)))
        self.assertFalse(inside((0, 0), []))

    def test_missing_label_box_cannot_hide_junk_or_count_as_a_miss(self):
        gt = {"lines": [
            {"points": [0, 0, 10, 0, 10, 10, 0, 10], "transcription": "中", "ignore": 0},
            {"points": [-1] * 8, "transcription": "北仑店", "ignore": 0},
        ], "chars": []}
        junk_box = [25, 25, 35, 25, 35, 35, 25, 35]
        result = {"file": "example.jpg", "ours": {"ms": 1, "lines": [
            {"box": junk_box, "text": "山", "chars": [
                {"box": junk_box, "text": "山", "alts": [["山", 1]]},
            ]},
        ]}}
        tally = Tally()
        score(gt, result, "ours", tally, argparse.Namespace(iou=.5, all_chars=False, topk=5), None)
        self.assertEqual(tally.gt_lines, 1)
        self.assertEqual(tally.hit_lines, 0)
        self.assertEqual(tally.det_chars, 1)
        self.assertEqual(tally.junk, 1)


if __name__ == "__main__":
    unittest.main()
