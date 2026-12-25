"""Out-of-library checks. Reference-specific arrangements live only here."""

import hashlib
import json
import shutil
from collections import Counter

import numpy as np
from engine import Plan, Unsupported
from PIL import Image

# Transcribed from the stroke-code line (not the headline total) of each
# https://www.hanyuguoxue.com/zidian/zi-{decimal code point} page.
HANYU = {
    '𰻞': '4453435115544111251554121115341211254444121115342245444454',
    '𰻝': '445343511554411125155431545513154224544454',
    '龘': '414312511151511141431251115151114143125111515111',
    '靐': '145244442512114524444251211452444425121',
    '麤': '413522115354135221153541352211535',
    '犇': '311231213112',
    '囍': '121251431251121251431251',
    '𡃁': '251112125112511135',
    '𨋢': '125111241431',
    '齉': '325111251211321251245251251112213524',
    '燚': '4334433443344334',
}
COMMONS = 'https://commons.wikimedia.org/wiki/File%3ABi%C3%A1ng-order%28complete%29.gif'
RIME = 'https://github.com/rime/rime-stroke/blob/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml'


def inventory(engine, groups, reference, codes, totals):
    rows = []
    for ch in sorted(groups['all'] - engine.corpus.keys()):
        row = {
            'hanzi': ch,
            'single': int(ch in groups['single']),
            'unihan': totals.get(ch),
            'references': len(reference.get(ch, ())),
        }
        rows.append(row)
        try:
            plan = engine.predict(ch)
        except Unsupported as e:
            row['reason'] = str(e)
            continue
        code = codes.project(plan)
        row.update(predicted=len(plan.order), donors=''.join(p.donor for p, _ in plan.parts))
        if ch in totals:
            row['count_match'] = int(totals[ch] == len(plan.order))
        if '?' not in code and reference.get(ch):
            row['code_match'] = int(code in reference[ch])
            row['first_match'] = int(code == reference[ch][0])
    summary = {}
    for name, chars in groups.items():
        sample = [r for r in rows if r['hanzi'] in chars]
        summary[name] = {
            'total': len(chars),
            'covered': len(chars) - len(sample),
            'missing': len(sample),
            'generated': sum('predicted' in r for r in sample),
            'count': sum(r.get('count_match', 0) for r in sample),
            'comparable_code': sum('code_match' in r for r in sample),
            'code': sum(r.get('code_match', 0) for r in sample),
            'first': sum(r.get('first_match', 0) for r in sample),
            'both': sum(r.get('count_match') == r.get('code_match') == 1 for r in sample),
        }
    return summary, rows


def read_gif(path):
    """Recover stroke boundaries and new black ink, independent of our artwork."""
    if (
        hashlib.sha256(path.read_bytes()).hexdigest()
        != 'd9e75c7150317ff76557f8a43f0557f53949978d9c37a115f12a3094e6284a19'
    ):
        raise ValueError('Expected the 2022 Commons version of the complete biáng GIF')
    cuts = []
    with Image.open(path) as gif:
        gif.seek(1)  # frame 0 is the completed title
        previous = np.asarray(gif.convert('L')) < 100
        for index in range(2, gif.n_frames):
            gif.seek(index)
            if gif.info['duration'] >= 200:
                image = np.asarray(gif.convert('L')) < 100
                y, x = np.where(image & ~previous)
                cuts.append(
                    {
                        'frame': index,
                        'left': int(x.min()),
                        'right': int(x.max()),
                        'top': int(y.min()),
                        'bottom': int(y.max()),
                    }
                )
                previous = image
    return cuts


# Occurrence IDs in the spatial tree, distinguishing the two 幺 and 長.
# GIF_ENDS lists the final frame of each manually identified group.
GIF_ORDER = [1, 4, 3, 5, 6, 8, 7, 10, 2, 9, 0]
GIF_ENDS = [32, 63, 89, 115, 153, 197, 239, 266, 300, 322, 359]
RIME_ORDER = [1, 4, 3, 5, 7, 6, 8, 2, 9, 10, 0]


def guided(plan, gif=False):
    labels = ''.join(p.label for p, b in plan.parts)
    if labels not in ('辶穴月幺言幺長馬長刂心', '辶穴月幺言幺长马长刂心'):
        raise ValueError('unexpected decomposition for biáng')
    order = []
    for i in GIF_ORDER if gif else RIME_ORDER:
        group = [(i, j) for j in range(len(plan.parts[i][0].indices))]
        if gif and plan.parts[i][0].label in '長馬':
            group[0], group[1] = group[1], group[0]  # vertical precedes top bar
        order.extend(group)
    if Counter(order) != Counter(plan.order):
        raise ValueError('incomplete variant')
    return Plan(plan.parts, order)


def sequence(plan):
    return ' '.join(plan.parts[i][0].label for i, j in plan.order if j == 0)


def study(engine, codes, reference, gif, build, codec, out):
    cuts = read_gif(gif)
    records, checks = [], []
    for ch, expected in HANYU.items():
        if ch in engine.corpus:
            raise ValueError('Update the external holdout before re-running')
        blind = engine.predict(ch)
        modes = [('Rules', blind)]
        if ch in '𰻞𰻝':
            modes.append(('Rime', guided(blind)))
        if ch == '𰻞':
            modes.append(('Commons', guided(blind, True)))
        for mode, plan in modes:
            code = codes.project(plan)
            rime = code in reference[ch]
            hanyu = code == expected
            row = {
                'hanzi': ch,
                'mode': mode,
                'strokes': len(plan.order),
                'sequence': sequence(plan),
                'code': code,
                'rime': int(rime),
                'hanyu': int(hanyu),
            }
            checks.append(row)
            link = f'https://www.hanyuguoxue.com/zidian/zi-{ord(ch)}'
            note = f'Hànyǔ Guóxué {"match" if hanyu else "differs"} · Rime {"match" if rime else "differs"}'
            if mode == 'Rime':
                if not rime:
                    raise ValueError('reference-guided code mismatch')
                link = RIME
                note = 'Guided by the Rime sequence · excluded from blind scores'
            if mode == 'Commons':
                link = COMMONS
                note = 'Guided by the GIF · vertical first in 長 and 馬 · excluded from blind scores'
                if len(cuts) != len(plan.order):
                    raise ValueError('GIF count mismatch')
                for n, (cut, (i, j)) in enumerate(zip(cuts, plan.order)):
                    cut.update(
                        stroke=n + 1,
                        component=plan.parts[i][0].label,
                        occurrence=i,
                        donor_stroke=j + 1,
                        blind_same=int(blind.order[n] == (i, j)),
                    )
                ends = [
                    c['frame']
                    for n, c in enumerate(cuts)
                    if n == len(cuts) - 1 or cuts[n + 1]['occurrence'] != c['occurrence']
                ]
                if ends != GIF_ENDS:
                    raise ValueError('component boundaries disagree with the GIF')
            entry = engine.render(plan, build.transform, codec)
            if engine.lines(plan) != entry['medians']:
                raise ValueError(f'{ch} benchmark and render transforms differ')
            codec.validate({ch: entry}, expected_count=None)
            codec.verify(codec.archive({ch: entry}), {ch: entry})
            records.append(
                dict(
                    hanzi=ch,
                    mode=mode,
                    link=link,
                    note=note,
                    order=code,
                    sequence=sequence(plan),
                    **entry,
                )
            )
    template = (build.HERE / 'preview.html').read_text(encoding='utf-8')
    payload = json.dumps(records, ensure_ascii=False, separators=(',', ':')).replace('<', r'\u003c')
    (out / 'preview.html').write_text(template.replace('/*RECORDS*/', payload), encoding='utf-8')
    for license_file in (codec.ROOT.parent / 'kotlin/bundled-data/src/commonMain/resources/licenses').glob('*.txt'):
        shutil.copyfile(license_file, out / license_file.name)
    shutil.copyfile(codec.ROOT / 'NOTICE', out / 'NOTICE')
    (out / 'MODIFICATIONS.txt').write_text(
        '2026-12-17 Shenzhen Dictionary stroke order experiment.\n'
        'Outlines and medians from the Arphic PL corpus described in NOTICE were refitted, '
        'reordered and combined. Component labels and mapping were recomputed.\n'
        'See pipeline/strokes/experiment for source, references and reproduction instructions.\n'
        'The samples are experimental and have not been approved for publication.\n'
    )
    return checks, cuts
