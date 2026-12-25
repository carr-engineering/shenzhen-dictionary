"""Read-only checks against the local animator layer and partgen explorer. Python 3.10+.
Pass --animator PATH or run in the dictionary root with the sibling animator present.
Exit 1 indicates a regression or an unresolved finding. Stroke numbers below start at 1.
"""
import argparse
import json
from collections import Counter
from pathlib import Path

# These expectations refer to the actual paths in this corpus, not a canonical stroke order.
SHARED = {
    '翰': ('羽', [9,10,11,13,14,16]), '螞': ('虫', [1,2,3,4,5,13]),
    '巿': ('巾', [2,3,4]), '嗇': ('囗', [8,9,13]), '哥': ('丁', [1,5]),
    '乘': ('禾', [1,2,3,9,10]), '亾': ('人', [1,2]), '啟': ('攵', [5,6,7,8]),
    '夾': ('大', [1,2,3]), '衙': ('行', [1,2,3,4,5,6]), '忒': ('心', [2,3,4,5]),
    '臧': ('臣', [6,7,8,9,10,11]), '衮': ('公', [3,4,5,6]), '袤': ('矛', [3,4,5,6,7]),
    '觳': ('角', [7,8,9,10,11,12,13]), '奭': ('大', [1,14,15]),
    '戌': ('一', [3]), '戍': ('丶', [3]), '噩': ('王', [1,2,9,16]),
    '国': ('囗', [1,2,8]), '林': ('木', [1,2,3,4]), '街': ('行', [1,2,3,10,11,12]),
    '好': ('女', [1,2,3]), '语': ('讠', [1,2]), '語': ('言', [1,2,3,4,5,6,7]),
}
DETAIL = {
    '語': ('訁', [1,2,3,4,5,6,7]),
    '螞': ('虫', [1,2,3,4,5,6]),            # as released: 虫 is finished first (build.py correct_playback)
    '𠈌': ('从', [1,2,5,6]), '为': ('力', [2,3]), '州': ('川', [2,4,6]), '蘁': ('王', [4,5,12,19]), '㦪': ('忄', [1,2,3]),
    '㰔': ('木', [1,2,3,4]), '劚': ('刂', [22,23]), '蠹': ('丨', [3]),
    '縉': ('厶', [8,10]),
}
AXIS = {**dict.fromkeys('够梆甑禅競翊翩肋腫腸膠', '⿰'), **dict.fromkeys('岌晕笫筵苹荤菁菜蕖蘋', '⿱')}
RADICAL = {'翰':'羽','螞':'虫','巿':'巾','啟':'攵','亾':'人','夾':'大','奭':'大','忒':'心','臧':'臣','衙':'行','觳':'角','衮':'衣','袤':'衣'}
ARITY = {**dict.fromkeys('⿰⿱⿴⿵⿶⿷⿸⿹⿺⿻⿼⿽',2),'⿲':3,'⿳':3}


def groups(labels, assignment):
    return [(label, [s for s,k in enumerate(assignment,1) if k==i]) for i,label in enumerate(labels)]


def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--animator',type=Path,default=Path('../shenzhen_hanzi_animator_kmp'))
    root=ap.parse_args().animator
    layer=json.loads((root/'strokes/fixtures/component-units.json').read_bytes())['characters']
    import gzip
    snapshot = Path(__file__).resolve().parent/'components/base.json.gz'
    if gzip.decompress(snapshot.read_bytes()) != (root/'strokes/fixtures/component-units.json').read_bytes():
        raise ValueError('The app and animator have different base layers')
    explorer=root/'build/partgen/explorer'
    index=json.loads((explorer/'index.json').read_bytes())['chars']
    failures=Counter()

    def fail(c,check,actual,expected):
        failures[check]+=1
        print(f'{check}\t{c}\t{actual} -> {expected}')

    def check_anchor(c,kind,pieces,test):
        label,expected=test
        actual=[idx for name,idx in pieces if name==label]
        if expected not in actual:
            fail(c,kind,f'{label} {actual}',expected)

    for c,test in SHARED.items():
        r=layer[c]
        check_anchor(c,'library ownership',groups(r['components'],r['strokeComponents']),test)
        if c in RADICAL:
            expected=test[1] if RADICAL[c]==test[0] else [
                i for i in range(1,len(r['strokeComponents'])+1) if i not in test[1]]
            actual=[i+1 for i in r['radStrokes']]
            if actual!=expected:
                fail(c,'radical',actual,expected)
    for c,r in layer.items():
        owners={r['strokeComponents'][i] for i in r['radStrokes']}
        if len(owners)!=1:
            fail(c,'radical split',len(owners),1)
    tests=SHARED|DETAIL
    seen=set()
    for shard in sorted((explorer/'d').glob('*.json')):
        for row in json.loads(shard.read_bytes()):
            c=row['c']
            if c in seen:
                raise ValueError(f'Duplicate {c}')
            seen.add(c)
            for key in ('p','q'):
                labels=[p['l'] for p in row[key.upper()]]
                if len(row[key])!=len(row['o']) or set(row[key])!=set(range(len(labels))):
                    fail(c,'partition',key,'complete')
            parts=groups([p['l'] for p in row['P']],row['p'])
            if c in tests:
                check_anchor(c,'partgen ownership',parts,tests[c])
            if c in AXIS and row['op']!=AXIS[c]:
                fail(c,'axis',row['op'],AXIS[c])
            if row['op'] in ARITY and len(row['Q'])<ARITY[row['op']]:     # an unnamed group shows its own pieces
                fail(c,'arity',len(row['Q']),ARITY[row['op']])
            if list(dict.fromkeys(row['p']))!=list(range(len(parts))):
                fail(c,'first stroke',list(dict.fromkeys(row['p'])),'ascending')
    table={line.split('\t')[0] for line in (Path(__file__).resolve().parent/'parts.tsv').read_text('utf-8').splitlines() if line[0]!='#'}
    if table-seen or seen!={r[0] for r in index} or len(seen)!=len(index) or (tests.keys()|AXIS.keys())-seen:
        raise ValueError('Incomplete explorer')
    print(len(layer),'library records,',len(seen),'explorer records')
    print(dict(failures))
    return int(bool(failures))


if __name__=='__main__':
    raise SystemExit(main())
