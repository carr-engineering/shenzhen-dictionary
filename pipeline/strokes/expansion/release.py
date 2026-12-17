"""Small dependency-free reader used by the dictionary's normal packaging pipeline."""

import gzip
import hashlib
import json
import shutil
from pathlib import Path

HERE = Path(__file__).resolve().parent


def fingerprint(record):
    raw = json.dumps(record, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode()
    return hashlib.sha256(raw).hexdigest()


def read(codec, existing, folder=HERE):
    """Fail closed. Normal builds have no access to research candidates."""
    payload = json.loads(gzip.decompress((folder / 'released.json.gz').read_bytes()))
    records = payload['records']
    checks = payload['evidence']
    if payload['format'] != 1 or not records or records.keys() != checks.keys():
        raise ValueError('Missing release evidence')
    if records.keys() & existing.keys():
        raise ValueError('New release must not replace existing animation data')
    for ch, entry in records.items():
        evidence = checks[ch]
        if evidence['sha256'] != fingerprint(entry):
            raise ValueError(f'{ch} changed after review')
        if evidence['verification'] not in ('Chinese upstream', 'reviewed', 'reference consensus'):
            raise ValueError(f'{ch} lacks verification')
        if evidence['verification'] == 'reviewed' and not evidence.get('review', '').strip():
            raise ValueError(f'{ch} missing review')
        if evidence.get('method')=='compatibility':
            if (ch!='枅' or evidence['code']!='1234112112' or evidence['verification']!='reviewed'
                or evidence['compatibility']['basis']!='木干干' or evidence['compatibility']['pairs']!=13):
                raise ValueError('invalid compatibility form')
        if evidence.get('projected'):
            proj = evidence['projected']
            labels = evidence['parts']
            code = evidence['code']
            order = evidence['order']
            if (
                evidence['verification'] != 'reviewed'
                or proj['comparison'] not in ('exact', 'equivalent', 'nested')
                or proj['comparison'] != evidence['comparison']
                or len(proj['directions']) != len(code)
                or set(proj['directions']) - {'donor', 'placed', 'feature', 'review'}
                or set(evidence['resolved']) - {'layout', 'order', 'regional', 'unihan'}
                or proj['spatial'] + proj['unresolved_by_position']
                != sum(code.count(k) * (code.count(k) - 1) // 2 for k in '12345')
                or sorted(map(tuple, order))
                != [(i, j) for i, p in enumerate(labels) for j in range(len(p[2]))]
                or [i for i, j in order] != entry['strokeComponents']
                or [p[0] for p in labels] != entry['components']
                or len(proj['projection']) != len(labels)
                or ''.join(proj['projection'][a][labels[a][2][b]] for a, b in order) != code
            ):
                raise ValueError(f'{ch} invalid projection')
        if evidence.get('paired'):
            pair = evidence['paired']
            test = pair['checks']
            if (
                evidence['verification'] != 'reviewed'
                or pair['reference']['code'] != evidence['code']
                or test['unknown']
                and test['moved']
                or pair['distance'][0] > 85
                or pair['distance'][1] > 165
                or set(evidence['resolved']) - {'layout', 'order', 'regional', 'unihan'}
                or not (pair.get('ukai') or pair.get('babel'))
            ):
                raise ValueError(f'{ch} invalid paired verification')
        if evidence.get('method') == 'trajectory':
            t = evidence['trajectory']
            check = evidence['trace_checks']
            code = evidence['code']
            if 'segments' in t:
                segments = t['segments']
                indices = [s for group in segments for s in group]
                if (
                    len(segments) != len(code)
                    or not all(segments)
                    or sorted(indices) != list(range(len(indices)))
                ):
                    raise ValueError(f'{ch} incomplete skeleton provenance')
            if 'permutation' in t:
                perm = t['permutation']
                if sorted(perm) != list(range(len(code))) or ''.join(code[j] for j in perm) != code:
                    raise ValueError(f'{ch} invalid trajectory correction')
            if 'brushes' in t and (
                len(t['brushes']) != len(code)
                or any(k and (k[0] == ch or k[1] < 0) for k in t['brushes'])
            ):
                raise ValueError(f'{ch} invalid brush provenance')
            pairs = sum(code.count(k) * (code.count(k) - 1) // 2 for k in '12345')
            if (
                evidence['verification'] != 'reviewed'
                or check['unknown']
                or check['pairs']
                + check['distinct']
                + check.get('membership', 0)
                + check.get('template_pairs', 0)
                != pairs
                or bool(check.get('template_pairs')) != bool(check.get('templates'))
                or t['code'] != code
                or sorted(t['order']) != list(range(len(code)))
                or len(t['groups']) != len(code)
                or min(t['groups']) < 1
                or t['key'] != evidence['skeleton']
                or check['babel'][0] > 4.25
                or check['babel'][1] > 12
            ):
                raise ValueError(f'{ch} incomplete trajectory evidence')
        if evidence['verification'] == 'Chinese upstream' and evidence.get('method') not in (
            'ZhHans',
            'ZhHant',
        ):
            raise ValueError(f'{ch} unknown upstream')
        if evidence['verification'] == 'reference consensus':
            policy = evidence.get('policy')
            if policy not in ('two-part-v1', 'two-part-v2', 'occurrences-v1', 'spatial-v1'):
                raise ValueError(f'{ch} unknown approval policy')
            if policy in ('occurrences-v1', 'spatial-v1') and evidence.get('comparison') not in (
                'exact',
                'equivalent',
                'nested',
            ):
                raise ValueError(f'{ch} missing occurrence evidence')
            if (policy != 'occurrences-v1' or evidence.get('display')) and evidence.get(
                'wu'
            ) != evidence['code']:
                raise ValueError(f'{ch} missing code comparison')
            if policy == 'spatial-v1':
                code = evidence['code']
                count = sum(code.count(v) * (code.count(v) - 1) // 2 for v in '12345')
                if not count or count != evidence['pairs']:
                    raise ValueError(f'{ch} unverified repeated strokes')
                subsequences = [
                    ''.join(donor[j] for j in p[2])
                    for donor, p in zip(evidence['projection'], evidence['parts'], strict=True)
                ]
                if ''.join(subsequences[i][j] for i, j in evidence['order']) != code:
                    raise ValueError(f'{ch} unverified donor code')
            distances = evidence.get('ukai') or evidence.get('babel')
            if not distances or not evidence.get('glyphwiki'):
                raise ValueError(f'{ch} missing comparison font')
            expected = sorted(
                (i, j) for i, p in enumerate(evidence['parts']) for j in range(len(p[2]))
            )
            if (
                sorted(map(tuple, evidence['order'])) != expected
                or [a for a, b in evidence['order']] != entry['strokeComponents']
            ):
                raise ValueError(f'{ch} incomplete permutation')
            if [p[0] for p in evidence['parts']] != entry['components']:
                raise ValueError(f'{ch} wrong component names')
        if len(entry['medians']) != len(evidence['code']) or set(evidence['code']) - set('12345'):
            raise ValueError(f'{ch} invalid reference sequence')
    codec.validate(records, expected_count=None)
    return records


def notices(destination):
    for name in ('NOTICE.txt', 'AnimCJK-COPYING.txt', 'GlyphWiki-LICENSE.txt'):
        shutil.copyfile(HERE / name, destination / ('Stroke-expansion-' + name))
