"""Exhaustive assignment within a bounded search. Never accept a truncated search."""

import argparse
import json
from pathlib import Path
from collections import Counter
from itertools import combinations

from crosscheck import number
from generate import digest,save_json
from pen import style
from references import Inputs,HERE,benchmark,build
from skeleton import names
from spatial_check import relation
from trace_order import TraceCheck,stroke_tags,groupings
from trajectory import grouped,draw
from viewer import load
from template_check import confirmed


class BudgetExceeded(Exception):
    pass


def schedules(domains,relations,limit=3000):
    """Find bijections using forward checking on the remaining index sets."""
    n=len(domains)
    chosen=[None]*n
    def search(remaining):
        nonlocal limit
        limit-=1
        if limit<0:raise BudgetExceeded
        if not remaining:
            yield chosen.copy()
            return
        i=min(remaining,key=lambda j:len(remaining[j]))
        for x in sorted(remaining[i]):
            chosen[i]=x
            next_domains={}
            for j,options in remaining.items():
                if j==i:continue
                use=options-{x}
                if (i,j) in relations:
                    use=use & relations[i,j][x]
                if not use:break
                next_domains[j]=use
            else:
                yield from search(next_domains)
        chosen[i]=None
    yield from search(dict(enumerate(domains)))


def valid_orders(code,features,structure,tags,lines):
    # Prune invalid partial assignments before running the full checker.
    # Only integer permutations and source identifiers leave this step.
    domains=[{j for j,t in enumerate(tags) if f in t or (f=='横' and '提' in t)} for f in features]
    if not all(domains):return
    centers=[]
    for m in lines:
        xs,ys=zip(*m)
        centers.append(((min(xs)+max(xs))/2,-(min(ys)+max(ys))/2))
    restrictions={}
    for i,j in combinations(range(len(code)),2):
        if code[i]!=code[j]:continue
        rule=relation(structure[i],structure[j])
        if not rule:continue
        axis,diff=rule
        for a,b,sign in [(i,j,1),(j,i,-1)]:
            allowed={}
            for x in domains[a]:
                allowed[x]={y for y in domains[b] if (centers[y][axis]-centers[x][axis])*(1 if sign*diff>0 else -1)>=5}
            restrictions[a,b]=allowed
    yield from schedules(domains,restrictions)


def options(inputs,c,code):
    seen=set()
    for key in names(c):
        try:segments=inputs.shapes.read(key)
        except ValueError:continue
        if segments in seen:continue
        seen.add(segments)
        for groups,extra in groupings(inputs.shapes,key,grouped(segments),len(code)):
            try:raw=style(draw(segments,groups),groups)
            except ValueError:continue
            plan={'key':key,'code':code,'groups':list(map(len,groups)),'search':1,**extra}
            yield groups,raw,plan


def place(raw,order):
    rec=dict(raw)
    for k in ('strokes','medians','strokeComponents'):
        rec[k]=[raw[k][j] for j in order]
    return rec


def replay(inputs,c,decision):
    """Apply a documented correction without running the comparison model."""
    code=decision['code']
    order=decision['order']
    if sorted(order)!=list(range(len(code))) or code not in inputs.refs[c]:return
    for groups,raw,spec in options(inputs,c,code):
        if any(decision.get(k)!=v for k,v in spec.items()) or spec.get('segments')!=decision.get('segments'):continue
        result=place(raw,order)
        for i,j in enumerate(order):
            tags=stroke_tags(groups[j],result['medians'][i])
            if code[i] not in {number(f) for f in tags}:break
        else:yield result,dict(spec,order=order)


def solve(check,c):
    try:
        features=check.comp.expand(c,'G')
        structure=check.rel.structure(c,'G')
    except (KeyError,ValueError,IndexError,RecursionError):return
    inputs=check.inputs
    code=''.join(map(number,features))
    if code not in inputs.refs.get(c,()) or (inputs.wu.get(c) and code not in inputs.wu[c]):return
    for groups,raw,spec in options(inputs,c,code):
        lines=raw['medians']
        tags=[stroke_tags(g,m) for g,m in zip(groups,lines)]
        good=[]
        for i,order in enumerate(valid_orders(code,features,structure,tags,lines)):
            if i>=64:raise BudgetExceeded
            record=place(raw,order)
            plan=dict(spec,order=order)
            test=check.verify(c,record,plan)
            if test and not test['unknown']:good.append((record,plan,test))
            if len(good)>1:raise BudgetExceeded
        yield from good


def run(inputs,folder,benchmark_only):
    check=TraceCheck(inputs)
    stats=Counter()
    index={}
    data={}
    old=json.loads((folder/'trace-index.json').read_text())
    live=load(HERE/'released.json.gz')['records']
    pool=inputs.base if benchmark_only else inputs.gaps-live.keys()
    for c in sorted(pool):
        if not benchmark_only and old.get(c,{}).get('status','').startswith('complete'):continue
        prefix='heldout' if benchmark.test_set(c) else 'other'
        if not benchmark_only:prefix='dictionary'
        stats[prefix+'-tested']+=1
        try:choices=list(solve(check,c))
        except BudgetExceeded:
            stats[prefix+'-abstain']+=1
            continue
        if not choices:continue
        rec,plan,test=choices[0]
        if any(not confirmed(rec['medians'],r['medians']) for r,_,_ in choices[1:]):
            stats[prefix+'-different']+=1
            continue
        stats[prefix+'-selected']+=1
        if benchmark_only:
            gold=inputs.base[c]['medians']
            if len(gold)!=len(plan['code']):stats[prefix+'-count']+=1
            elif benchmark.align(rec['medians'],gold)[0]==list(range(len(gold))):stats[prefix+'-aligned']+=1
            else:stats[prefix+'-order']+=1
        else:
            index[c]={'plan':plan,'evidence':test,'sha256':digest(rec),'status':'complete-searched'}
            data[c]=rec
    print(stats,flush=True)
    if benchmark_only:
        (folder/'search-test.json').write_text(json.dumps(stats,sort_keys=True,indent=2)+'\n')
    else:
        out=folder/'search'
        out.mkdir(exist_ok=True)
        save_json(out/'traces.json.gz',data)
        (out/'trace-index.json').write_text(json.dumps(index,ensure_ascii=False))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder',type=Path,default=build.ROOT/'pipeline/out/stroke-coverage')
    parser.add_argument('--sources',type=Path,default=build.ROOT/'work/coverage')
    parser.add_argument('--animator',type=Path,default=build.ANIMATOR)
    parser.add_argument('--benchmark',action='store_true')
    args=parser.parse_args()
    run(Inputs(args.animator,args.sources),args.folder,args.benchmark)
