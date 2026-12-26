from acc import *
import acc, appseg
# 1) data fix only: 只 -> zhi3 when written 只
fix=[e.id for e in ents.values() if e.trad=='只' and e.canon=='zhi3'][0]
def dfix(t): return [(a,l,fix if t[a:a+l]=='只' else i) for a,l,i in decode(t)]
evaluate(dfix,'只 fixed')
# 2) jieba spans, same entry choice
import jieba; jieba.dt.tmp_dir='.'; jieba.setLogLevel(60)
def jb(t):
    out=[];p=0
    for w in jieba.lcut(t):
        if ishan(w[0]):
            h=hits(w)
            if h: out.append((p,len(w),min(h,key=hkey)[0]))
            else: out.append((p,len(w),-1))
        p+=len(w)
    return out
evaluate(jb,'jieba spans + our primary entry (no pinyin for words not in the dictionary)')
n=sum(1 for g in gold for a,l,i in g[3]); k=sum(1 for g in gold for a,l,i in g[3] if i is not None); print('gold words',n,'with an entry',k)
# entry accuracy where the span matches and the gold word has an entry
for nm,fn in (('today',decode),('只 fixed',dfix)):
    m=ok=am=aok=0
    for g in gold:
        G={(a,l):i for a,l,i in g[3] if i is not None}
        for a,l,i in fn(g[0]):
            if (a,l) in G:
                e=ents[G[a,l]]; same_=e.canon.lower()==(ents[i].canon.lower() if i>=0 else ''); m+=1; ok+=same_
                if len(common(g[0][a:a+l]))>1: am+=1; aok+=(G[a,l]==i)
    print(nm,'matching spans',m,'reading of entry',f'{ok/m:.2%}','| spans with several entries',am,'exact entry id',f'{aok/am:.2%}')
