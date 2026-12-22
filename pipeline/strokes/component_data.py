"""Versioned stroke ownership, separate from approval of outlines and animation order."""
import gzip
import hashlib
import json
import re
from pathlib import Path

HERE = Path(__file__).resolve().parent
BASE = HERE / 'components/base.json.gz'
EXPANSION = HERE / 'components/expansion.tsv'
RELEASE = HERE / 'expansion/released.json.gz'
PALETTE_SIZE = 11
# Pin the inspected assignments separately from the source drawings. Update after rerunning the audit.
BASE_SHA256 = 'b9292457227ee0e1c6211d31637960cf6c05ebeb0978d51418c4a822c9103acd'
EXPANSION_SHA256 = '3edf5e397478d31c67eab2aae9c620306397d52ef4367f0e3f3ea9842a9bb51e'


def checked(data, digest):
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError('Unexpected component metadata. Recheck and pin the reviewed layer.')
    return data


def validate(ch, row):
    """The optional codec fields are required for dictionary component colouring."""
    n = len(row['strokes'])
    labels, owners, rad = (row[k] for k in ('components', 'strokeComponents', 'radStrokes'))
    if (not isinstance(labels, list) or not isinstance(owners, list) or not labels or len(labels) > PALETTE_SIZE or any(not isinstance(x, str) or not x for x in labels)
            or len(owners) != n or any(type(i) is not int for i in owners)
            or list(dict.fromkeys(owners)) != list(range(len(labels)))):
        raise ValueError(f'{ch}: incomplete or unordered component occurrences')
    if (not isinstance(rad, list) or any(type(i) is not int or not 0 <= i < n for i in rad)
            or sorted(set(rad)) != rad or len({owners[i] for i in rad}) != (0 if ch == '〇' else 1)):
        raise ValueError(f'{ch}: missing, invalid or split radical')


def apply_base(records, source_hash):
    layer = json.loads(checked(gzip.decompress(BASE.read_bytes()), BASE_SHA256))
    if (layer['format'] != 'component-units/1' or layer['corpusSha256'] != source_hash
            or records.keys() != layer['characters'].keys()):
        raise ValueError('Animator corpus differs from pinned component layer')
    for ch, row in records.items():
        data = layer['characters'][ch]
        row.update({k: data[k] for k in ('components', 'strokeComponents', 'radStrokes')})
        validate(ch, row)


def positions(spec, n):
    if spec == '-':
        return []
    result = []
    for token in spec.split(','):
        if not re.fullmatch(r'[1-9][0-9]*(?:-[1-9][0-9]*)?', token):
            raise ValueError(f'invalid stroke range {token}')
        a, _, b = token.partition('-')
        start, end = int(a), int(b or a)
        if not 1 <= start <= end <= n:
            raise ValueError(f'invalid stroke range {token} for {n}')
        result.extend(range(start - 1, end))
    if sorted(set(result)) != result:
        raise ValueError(f'duplicate or out-of-order stroke in {spec}')
    return result


def apply_expansion(records):
    """Run only after release.read has checked the unmodified donor and review evidence."""
    header, *rows = checked(EXPANSION.read_bytes(), EXPANSION_SHA256).decode('utf-8').splitlines()
    if header != '# SHA256 ' + hashlib.sha256(RELEASE.read_bytes()).hexdigest():
        raise ValueError('Expansion changed. Recheck component ownership against the new drawings.')
    seen = set()
    for line in rows:
        if line.startswith('#'):
            continue
        ch, radical, strokes, spec, basis = line.split('\t')
        if ch in seen or ch not in records or not radical or (radical == '-') != (ch == '〇'):
            raise ValueError(f'{ch}: invalid component metadata')
        seen.add(ch)
        row = records[ch]
        n = len(row['strokes'])
        labels, owners = [], [None] * n
        for group in spec.split():
            label, raw = group.split(':')
            for i in positions(raw, n):
                if owners[i] is not None:
                    raise ValueError(f'{ch}: stroke {i + 1} assigned twice')
                owners[i] = len(labels)
            labels.append(label)
        if basis in ('release', 'order'):
            # Compare occurrence sets including duplicates, independent of display order.
            def groups(names, ids):
                return sorted((l, [s for s, v in enumerate(ids) if v == j]) for j, l in enumerate(names))
            if groups(labels, owners) != groups(row['components'], row['strokeComponents']):
                raise ValueError(f'{ch}: component does not match release evidence')
            if (basis == 'release') != (owners == row['strokeComponents'] and labels == row['components']):
                raise ValueError(f'{ch}: incorrect occurrence order provenance')
        elif basis not in ('atomic', 'ids') or (basis == 'atomic') != (len(labels) == 1):
            raise ValueError(f'{ch}: unknown assignment basis')
        row.update(components=labels, strokeComponents=owners, radStrokes=positions(strokes, n))
        validate(ch, row)
    if seen != records.keys():
        raise ValueError('Incomplete expansion metadata')
    return records
