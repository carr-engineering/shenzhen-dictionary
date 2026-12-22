import gzip
import hashlib
import json
import unittest

import component_data as layer


class OwnershipTest(unittest.TestCase):
    def test_reject_broken_metadata(self):
        row = dict(strokes=[1, 2, 3], components=['木', '木'], strokeComponents=[0, 1, 0], radStrokes=[0, 2])
        layer.validate('林', row)
        for change in (dict(radStrokes=[]), dict(radStrokes=[2, 0]), dict(radStrokes=[0, 1]),
                       dict(radStrokes=[3]), dict(radStrokes=[0, 0]), dict(strokeComponents=[1, 0, 0]),
                       dict(components=['木', '']), dict(strokeComponents=[0, True, 0]),
                       dict(strokeComponents=[0, 0, 0]), dict(strokeComponents=[0, None, 1]),
                       dict(strokeComponents=[0, 1]), dict(components=None)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                layer.validate('林', row | change)

    def test_ranges(self):
        self.assertEqual(layer.positions('1-2,5', 5), [0, 1, 4])
        for spec in ('0', '1,1', '5-3', '3,2', '2-3,3', '6', '1-', '', '-1'):
            with self.subTest(spec=spec), self.assertRaises(ValueError):
                layer.positions(spec, 5)

    def test_pinned_sources(self):
        raw = gzip.decompress(layer.BASE.read_bytes())
        self.assertEqual(hashlib.sha256(raw).hexdigest(), layer.BASE_SHA256)
        with self.assertRaises(ValueError):
            layer.apply_base({}, 'changed')
        with self.assertRaises(ValueError):
            layer.checked(b'edited', layer.EXPANSION_SHA256)
        base = json.loads(raw)['characters']
        self.assertEqual(len(base), 9574)
        for ch, record in base.items():
            layer.validate(ch, record | dict(strokes=record['strokeComponents']))
        for ch in '辦辩辫':
            self.assertEqual(base[ch]['components'][::2], ['辛', '辛'])
        self.assertEqual(base['翰']['radStrokes'], [8, 9, 10, 12, 13, 15])
        self.assertEqual(base['螞']['radStrokes'], [0, 1, 2, 3, 4, 12])
        self.assertEqual(base['巿']['strokeComponents'], [0, 1, 1, 1])
        self.assertEqual(base['嗇']['strokeComponents'][7:], [1, 1, 2, 2, 2, 1])

    def test_entire_expansion(self):
        records = json.loads(gzip.decompress(layer.RELEASE.read_bytes()))['records']
        originals = {c: (r['strokes'], r['medians']) for c, r in records.items()}
        layer.apply_expansion(records)
        self.assertEqual(len(records), 13319)
        for c, r in records.items():
            self.assertIs(originals[c][0], r['strokes'])
            self.assertIs(originals[c][1], r['medians'])
        self.assertEqual([c for c, r in records.items() if not r['radStrokes']], ['〇'])
        self.assertEqual(records['𠈌']['strokeComponents'], [0, 0, 1, 1, 0, 0, 1, 1])
        for c in '卍卐':
            self.assertEqual(records[c]['radStrokes'], [0, 2])
        for c in '𰻝𰻞':
            self.assertEqual(len(records[c]['components']), layer.PALETTE_SIZE)
            self.assertEqual(records[c]['components'][-1], '辶')
            self.assertEqual(records[c]['strokeComponents'][-3:], [10, 10, 10])
