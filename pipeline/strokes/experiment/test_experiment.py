import unittest
from collections import Counter

import benchmark
from engine import Engine, Part, Plan, Unsupported, schedule
from external import guided, sequence


def block(labels=(), indices=(None,)):
    return {
        'components': list(labels),
        'strokeComponents': list(indices),
        'medians': [[[100, 400], [900, 400]]] * len(indices),
        'strokes': ['M 50 450 L 950 450 L 950 350 L 50 350 Z'] * len(indices),
    }


class RulesTest(unittest.TestCase):
    def test_frame_rules(self):
        self.assertEqual(schedule('⿺', '辶', [[1, 2, 3], [4, 5]]), [4, 5, 1, 2, 3])
        self.assertEqual(schedule('⿺', '走', [[1, 2, 3], [4, 5]]), [1, 2, 3, 4, 5])
        self.assertEqual(schedule('⿴', '囗', [[1, 2, 3], [4, 5]]), [1, 2, 4, 5, 3])
        self.assertEqual(schedule('⿷', '匚', [[1, 2], [3, 4]]), [1, 3, 4, 2])
        self.assertEqual(schedule('⿹', '弋', [[1, 2, 3], [4, 5]]), [1, 4, 5, 2, 3])
        self.assertEqual(schedule('⿵', '門', [[1, 2], [3, 4]]), [1, 2, 3, 4])

    def test_target_is_never_a_template(self):
        trees = {'甲': ('⿰', ['乙', '丙'])}
        base = {'甲': block('乙丙', [0, 1]), '乙': block()}
        with self.assertRaises(Unsupported):
            Engine(base, trees).predict('甲')
        base['丙'] = block()
        with_target = Engine(base, trees).predict('甲')
        del base['甲']
        self.assertEqual(with_target, Engine(base, trees).predict('甲'))

    def test_abstentions(self):
        for tree in [('⿻', ['一', '二']), ('⿰', ['甲', '一']), ('⿿', ['一'])]:
            engine = Engine({'一': block(), '二': block()}, {'甲': tree})
            with self.assertRaises(Unsupported):
                engine.predict('甲')

    def test_repeated_occurrences(self):
        engine = Engine({'口': block()}, {'品': ('⿱', ['口', ('⿰', ['口', '口'])])})
        plan = engine.predict('品')
        self.assertEqual(plan.order, [(0, 0), (1, 0), (2, 0)])
        self.assertEqual(len({box for _, box in plan.parts}), 3)

    def test_alignment_is_order_blind(self):
        lines = [[[100, 500], [900, 500]], [[100, 300], [900, 300]]]
        self.assertEqual(benchmark.align(lines, lines), ([0, 1], 0))
        self.assertEqual(benchmark.align(lines, lines[::-1]), ([1, 0], 0))

    def test_variant_comparison(self):
        labels = '辶穴月幺言幺長馬長刂心'
        sizes = (3, 5, 4, 3, 7, 3, 8, 10, 8, 2, 4)
        parts = [(Part(c, c, tuple(range(n))), None) for c, n in zip(labels, sizes)]
        plan = Plan(parts, [(i, j) for i in [*range(1, 11), 0] for j in range(sizes[i])])
        commons = guided(plan, True)
        self.assertEqual(sequence(commons), '穴 言 幺 幺 長 長 馬 心 月 刂 辶')
        self.assertEqual(sequence(guided(plan)), '穴 言 幺 幺 馬 長 長 月 刂 心 辶')
        self.assertEqual(Counter(plan.order), Counter(commons.order))
        self.assertEqual(sum(a == b for a, b in zip(plan.order, commons.order)), 8)
        self.assertEqual(commons.order[18:20], [(6, 1), (6, 0)])


if __name__ == '__main__':
    unittest.main()
