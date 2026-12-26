from gold import *
import random
from collections import defaultdict
def norm(s): 
    b,t=(s[:-1],int(s[-1])) if s[-1].isdigit() else (s,0)
    b=b.replace('u:','ü'); return ('er' if b=='r' else b),t
def same(p,g,ch,strict=False):
    b,t=norm(p); gb='er' if g[0]=='r' else g[0]
    if b!=gb:return False
    if t==g[1] or ch in '一不':return True
    return (not strict) and 5 in (t,g[1])
def common(form): return [ents[i] for i in {i for i,_ in head.get(form,())} if not unih(ents[i])]
def evaluate(seg_fn,name,ti=0):
    n=ok=oks=0;an=aok=0;err=Counter();gs=ps=hit=0;crossed=0
    for g in gold:
        t=g[ti]; out=seg_fn(t)
        pred={}
        amb=set()
        for a,l,i in out:
            if i<0: continue
            sy=syl(ents[i])
            if len(sy)!=l: continue
            for k in range(l): pred[a+k]=sy[k]
            if len({e.canon.lower() for e in common(t[a:a+l]) if not proper(e)})>1: amb|=set(range(a,a+l))
        for j,r in enumerate(g[2]):
            if r is None or not ishan(t[j]):continue
            n+=1; s=j in pred and same(pred[j],r,t[j]); ok+=s
            oks+=j in pred and same(pred[j],r,t[j],True)
            if j in amb: an+=1;aok+=s
            if not s: err[t[j],pred.get(j),r[0]+str(r[1])]+=1
        G={(a,l) for a,l,_ in g[3]};P={(a,l) for a,l,_ in out if g[2][a] is not None}
        gs+=len(G);ps+=len(P);hit+=len(G&P)
        ends=set()
        gb={x for a,l in G for x in range(a+1,a+l)}  # inside gold words
        for a,l in P:
            if (a in gb) or (a+l in gb and a+l not in {x for x,_ in G}):
                if not any(ga<=a and a+l<=ga+gl for ga,gl in G): crossed+=1
    print(f'{name}: chars {n} reading ok {ok/n:.2%} (strict neutral tone {oks/n:.2%}); on ambiguous segs {aok/an:.2%} of {an} ({an/n:.1%} of chars); errors {n-ok}; seg P {hit/ps:.1%} R {hit/gs:.1%}; segments crossing a pinyin word edge {crossed} of {ps}')
    return err
if __name__=='__main__':
    err=evaluate(decode,'today simp'); print(' '.join(f'{c}:{p}->{r}x{k}' for (c,p,r),k in err.most_common(45))); print('top10 share',sum(k for _,k in err.most_common(10))/sum(err.values()))
    evaluate(decode,'today trad',1)
