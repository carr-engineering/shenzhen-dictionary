"""Run using the same environment as validate.py. Tests require no network or source checkout."""

import gzip
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

import release
from approve import decisions, pending_joins
from compose import dependencies
from consensus import display_form
from corrections import feature_matches, preserved, reviewed
from crosscheck import merge, number
from engine import Unsupported
from generate import save_json
from quality import classes, ink, weak_joins
from references import HERE, load_shapes, read_wu
from skeleton import Segment, Shapes
from trajectory import draw, grouped
from variants import BIANG


class ExpansionTests(unittest.TestCase):
    def test_weak_joins_require_two_meeting_endpoints_and_too_little_ink(self):
        row = dict(strokes=['M 40 190 L 200 200 L 40 210 Z', 'M 200 200 L 210 30 L 190 30 Z'],
                   medians=[[[40, 200], [200, 200]], [[200, 200], [200, 30]]])
        self.assertEqual(list(weak_joins(row)), [(2, -1)])
        batch = dict.fromkeys('甲乙丙', row)
        manual = {'丙': {'decision': 'accepted'}}
        self.assertEqual(pending_joins(batch, {'乙': row}, manual), {'甲': weak_joins(row)})
        row["medians"][1][0] = [200, 190]
        self.assertFalse(weak_joins(row))
        row["medians"][1][0] = [200, 200]
        row["strokes"] = ["M 40 170 L 230 170 L 230 230 L 40 230 Z",
                          "M 170 200 L 230 200 L 230 30 L 170 30 Z"]
        self.assertFalse(weak_joins(row))

    def test_refit_detects_stretched_crossbar_and_preserves_contacts(self):
        from quality import severity, weights
        from refine import safe
        from reflow import resize

        row = dict(strokes=['M 50 300 L 550 300 L 550 350 L 50 350 Z'],
                   medians=[[[50,325],[550,325]]],strokeComponents=[0])
        thick = dict(row, strokes=['M 50 240 L 550 240 L 550 410 L 50 410 Z'])
        self.assertLess(severity(weights(row)),1.42)
        self.assertGreater(severity(weights(thick)),1.75)
        joined = dict(strokes=row["strokes"]+['M 200 320 L 250 320 L 250 100 L 200 100 Z'],
                      medians=row["medians"]+[[[225,320],[225,100]]],strokeComponents=[0,0])
        split = dict(joined, strokes=row["strokes"]+['M 200 280 L 250 280 L 250 100 L 200 100 Z'])
        self.assertFalse(safe(joined,split,[]))
        proof = dict(parts=[['一','一',[0],[50,950,50,500]],['目','目',list(range(5)),[50,950,510,950]]],
                     order=[[0,0]]+[[1,i] for i in range(5)])
        a,b=resize(row, proof)
        self.assertLess(int(a[2].split(',')[3]),500)
        self.assertLess(int(b[2].split(',')[2]),510)

    def test_global_assignment(self):
        from search import schedules,BudgetExceeded
        domains=[{0,1,2},{0,1},{1,2}]
        constraints={(1,2):{0:{1},1:set()}}
        self.assertEqual(list(schedules(domains,constraints)),[[2,0,1]])
        with self.assertRaises(BudgetExceeded):
            list(schedules(domains,constraints,limit=1))

    def test_repeated_class_hypotheses(self):
        from alternatives import hypotheses, reorder

        spec = {'order': [1, 2, 0], 'code': '121'}
        rec = {'medians': ['a', 'b', 'c'], 'strokes': ['A', 'B', 'C'], 'strokeComponents': [0, 1, 2]}
        self.assertIn([2, 1, 0], hypotheses(None, [], spec['code']))
        changed, plan = reorder(rec, spec, [2, 1, 0])
        self.assertEqual(plan['order'], [0, 2, 1])
        self.assertEqual(changed['strokes'], ['C', 'B', 'A'])
        self.assertEqual(changed['medians'], ['c', 'b', 'a'])
        with self.assertRaises(ValueError):
            reorder(rec, spec, [0, 2, 1])
        with self.assertRaises(ValueError):
            reorder(rec, spec, [2, 1, 2])

    def test_component_provenance(self):
        from blocks import normalize
        from skeleton import names

        shapes = load_shapes(HERE)
        for c in '𬉡𫝧𰷭𰿁𰾞':
            key = shapes.get(c)[0]
            self.assertIn(key, names(c))
            groups, ids = normalize(shapes, key)
            self.assertEqual(len(groups), len(ids))
            self.assertLess(len(groups), len(grouped(shapes.read(key))))
            self.assertEqual(sorted(j for g in ids for j in g), list(range(len(shapes.read(key)))))

    def test_template_must_be_unique_and_ordered(self):
        from template_check import confirmed

        a = [[[0, 0], [180, 0]], [[0, 80], [180, 80]], [[90, 0], [90, 200]]]
        b = [[[100 + 2 * x, 10 + 3 * y] for x, y in m] for m in a]
        self.assertTrue(confirmed(a, b))
        self.assertFalse(confirmed(a, [b[1], b[0], b[2]]))
        self.assertFalse(confirmed(a + [a[0]], b + [b[0]]))

    def test_closing_and_delayed_frame(self):
        self.assertEqual(dependencies('⿴', '囗', [[1, 2, 3], [4, 5]]), [1, 2, 4, 5, 3])
        self.assertEqual(dependencies('⿺', '辶', [[1, 2, 3], [4, 5]]), [4, 5, 1, 2, 3])
        self.assertEqual(dependencies('⿵', '門', [[1, 2], [3, 4]]), [1, 2, 3, 4])
        self.assertEqual(dependencies('⿲', '木', [[1], [2], [3]]), [1, 2, 3])
        with self.assertRaises(ValueError):
            dependencies('⿰', '木', [[1], [1]])

    def test_exception_is_bound_to_ids_and_size(self):
        self.assertEqual(
            dependencies('⿰', '丿', [[1], [2, 3, 4, 5]], ch='戊', labels='丿戈'), [2, 1, 3, 4, 5]
        )
        with self.assertRaises(Unsupported):
            dependencies('⿰', '丿', [[1], [2, 3, 4]], ch='戊', labels='丿戈')
        with self.assertRaises(Unsupported):
            dependencies('⿰', '丿', [[1], [2, 3, 4, 5]], ch='戊', labels='丿心')

    def test_versioned_reference_and_cycle(self):
        shapes = Shapes(
            {
                'x': '99:0:0:10:50:110:150:y@2',
                'y@2': '1:0:0:0:0:200:200',
                'y': '1:0:0:0:0:60:30',
                'z': '99:0:0:0:0:200:200:z',
            }
        )
        self.assertEqual(shapes.read('x')[0].points, ((10, 50), (110, 150)))
        with self.assertRaises(ValueError):
            shapes.read('z')
        self.assertTrue(load_shapes(HERE).get('𰻞')[1])

    def test_fold_vs_contact(self):
        a = Segment(1, 0, 2, ((20, 30), (170, 30)))
        b = Segment(1, 22, 0, ((170, 30), (170, 150)))
        self.assertEqual(len(grouped([a, b])), 1)
        self.assertEqual(len(grouped([a, Segment(1, 0, 0, b.points)])), 2)
        rec = draw([a, b])
        self.assertEqual(ink(rec), [])
        self.assertEqual(len(rec['medians']), 1)

    def test_scaling_and_donor_evidence(self):
        self.assertEqual(reviewed()['蕨', 2], '2')
        self.assertIn('3', classes([[100, 250], [20, 120]]))
        self.assertTrue(preserved([[1, 0], [30, 40]], [[12, 65], [45, 75]]))
        self.assertFalse(preserved([[1, 0], [30, 40]], [[12, 65], [45, 61]]))

    def test_display_form_needs_each_reference(self):
        inputs = SimpleNamespace(wu={'木': ['1234']}, refs={'木': ['1234']})
        engine = SimpleNamespace(inputs=inputs)
        row = {'flags': ['unihan'], 'code': '1234'}
        self.assertEqual(display_form(engine, '木', row, 'exact')['flags'], [])
        self.assertEqual(display_form(engine, '木', row, 'features'), row)
        inputs.wu = {}
        self.assertEqual(display_form(engine, '木', row, 'exact'), row)
        self.assertEqual(row['flags'], ['unihan'])

    def test_feature_geometry(self):
        self.assertTrue(feature_matches('竖', [[606, 837], [621, 828], [639, 796], [572, 619]]))
        self.assertFalse(feature_matches('竖', [[606, 837], [200, 200]]))
        self.assertFalse(feature_matches('横折', [[80, 200], [80, 0]]))
        self.assertTrue(feature_matches('横折', [[10, 200], [90, 200], [90, 0]]))

    def test_scheduled_reference(self):
        schedule = [
            {'index': 0, 'strokes': 2},
            {'index': 1, 'strokes': 0},
            {'index': 0, 'strokes': 0},
        ]
        self.assertEqual(merge([('a', 'b', 'c'), ('d',)], schedule), ('a', 'b', 'd', 'c'))
        self.assertEqual(''.join(map(number, ['横', '竖钩', '平撇', '平捺', '竖提'])), '12345')
        with self.assertRaises(ValueError):
            merge([[1], [2]], schedule)

    def test_reference_columns(self):
        with tempfile.TemporaryDirectory() as root:
            p = Path(root) / 'order.tsv'
            p.write_text('1\t佢\tU+4F62\t6\t321515\t3212511\t1234\n')
            self.assertEqual(read_wu(p), {'佢': ('321515', '3212511')})

    def test_review_digest_and_notes(self):
        with tempfile.TemporaryDirectory() as root:
            p = Path(root) / 'review.json'
            record = {'hanzi': '木', 'sha256': 'old', 'decision': 'accepted', 'note': 'source line'}
            p.write_text(json.dumps([record]))
            with self.assertRaisesRegex(ValueError, 'stale'):
                decisions([p], {'木': {'sha256': 'new'}})
            with self.assertRaisesRegex(ValueError, 'duplicate'):
                decisions([p, p], {'木': record})
            record['note'] = ' '
            p.write_text(json.dumps([record]))
            with self.assertRaisesRegex(ValueError, 'evidence'):
                decisions([p], {'木': record})

    def test_no_overwrite_or_mutation(self):
        codec = SimpleNamespace(validate=lambda *a, **k: None)
        with tempfile.TemporaryDirectory() as root:
            f = Path(root) / 'released.json.gz'
            rec = {'medians': [[[1, 0], [30, 40]]]}
            data = {
                'format': 1,
                'records': {'一': rec},
                'evidence': {
                    '一': {
                        'code': '1',
                        'verification': 'reviewed',
                        'review': 'source',
                        'sha256': release.fingerprint(rec),
                    }
                },
            }
            save_json(f, data)
            self.assertIn('一', release.read(codec, {}, Path(root)))
            with self.assertRaisesRegex(ValueError, 'replace'):
                release.read(codec, {'一': {}}, Path(root))
            rec['medians'][0].reverse()
            save_json(f, data)
            with self.assertRaisesRegex(ValueError, 'changed'):
                release.read(codec, {}, Path(root))

    def test_release_and_biang(self):
        with gzip.open(HERE / 'released.json.gz') as f:
            data = json.load(f)
        for ch, n in [('𰻞', 57), ('𰻝', 42)]:
            rec = data['records'][ch]
            proof = data['evidence'][ch]
            self.assertEqual(proof['code'], BIANG[ch][1])
            self.assertEqual(len(rec['strokes']), n)
            self.assertEqual(rec['strokeComponents'][-3:], [0] * 3)
            self.assertEqual(ink(rec), [])
        self.assertEqual(data['records'].keys(), data['evidence'].keys())
        for ch, entry in data['records'].items():
            self.assertEqual(release.fingerprint(entry), data['evidence'][ch]['sha256'])

    def test_donor_order_moves_ink_path_and_ownership_together(self):
        from corrections import corrected_corpus, original_indices, permutations
        from engine import Part, Plan

        rules = permutations()
        for order, code in rules.values():
            self.assertEqual(sorted(order), list(range(len(code))))
        code = '25211'
        inputs = SimpleNamespace(refs={'冉': [code]}, wu={'冉': [code]})
        v = [[50, 100], [50, 0]]
        h = [[0, 5], [100, 5]]
        record = {
            'strokes': list('abcde'),
            'medians': [v, h, h, v, h],
            'strokeComponents': [0, 0, 1, 2, 1],
        }
        copy = corrected_corpus(inputs, {'冉': record})['冉']
        self.assertEqual(copy['medians'], [v, h, v, h, h])
        self.assertEqual(copy['strokes'], list('abdce'))
        self.assertEqual(copy['strokeComponents'], [0, 0, 2, 1, 1])
        self.assertEqual(record['strokes'], list('abcde'))
        plan = Plan([(Part('冉', '冉', (0, 1, 2, 3, 4)), None)], [])
        self.assertEqual(original_indices(plan), {'0': (0, 1, 3, 2, 4)})
        inputs.wu['冉'] = []
        with self.assertRaisesRegex(ValueError, 'unconfirmed'):
            corrected_corpus(inputs, {'冉': record})

    def test_spatial_negative_controls(self):
        from crosscheck import explicit_interleave
        from spatial_check import check_relations

        paths = [((50, 25),), ((50, 75),)]
        strokes = [[[0, 800], [900, 800]], [[0, 110], [900, 110]]]
        self.assertEqual(check_relations(paths, '11', strokes), (1, [], []))
        self.assertEqual(check_relations(paths, '11', strokes[::-1]), (1, [(0, 1)], []))
        mixed = {
            'mix': 1,
            'operandList': ['匚', '口'],
            'order': [
                {'index': 0, 'strokes': 1},
                {'index': 1, 'strokes': 0},
                {'index': 0, 'strokes': 0},
            ],
        }
        self.assertTrue(explicit_interleave(mixed))
        mixed['mix'] = 2
        self.assertFalse(explicit_interleave(mixed))

    def test_stable_assignment_and_rejection(self):
        from trace_order import assign, joins

        self.assertEqual(assign('15211', ['5', '1', '1', '2', '1']), [1, 0, 3, 2, 4])
        self.assertIsNone(assign('214', ['2', '1', '1']))
        a = Segment(2, 0, 7, ((12, 10), (10, 14), (7, 16)))
        b = Segment(2, 7, 8, ((7, 16), (8, 17), (10, 20)))
        self.assertEqual(list(joins([[a], [b]], 1)), [[[a, b]]])
        self.assertEqual(list(joins([[a], [b]], 2)), [[[a], [b]]])
        self.assertEqual(list(joins([[b], [a]], 1)), [])

    def test_trajectory_release_needs_every_same_class_pair(self):
        codec = SimpleNamespace(validate=lambda *a, **kw: None)
        with tempfile.TemporaryDirectory() as root:
            record = {'medians': [[[1, 20], [20, 20]], [[1, 10], [20, 10]]]}
            proof = {
                'method': 'trajectory',
                'verification': 'reviewed',
                'sha256': release.fingerprint(record),
                'review': 'two horizontals',
                'code': '11',
                'skeleton': 'u4e8c',
                'trajectory': {'key': 'u4e8c', 'code': '11', 'order': [0, 1], 'groups': [1, 1]},
                'trace_checks': {'unknown': 0, 'distinct': 0, 'pairs': 1, 'babel': [1, 5]},
            }
            payload = {'format': 1, 'records': {'二': record}, 'evidence': {'二': proof}}
            file = Path(root) / 'released.json.gz'
            save_json(file, payload)
            self.assertIn('二', release.read(codec, {}, Path(root)))
            proof['trace_checks']['pairs'] = 0
            save_json(file, payload)
            with self.assertRaisesRegex(ValueError, 'trajectory'):
                release.read(codec, {}, Path(root))
