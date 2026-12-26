from appseg import *
from collections import Counter
import re
def variants(form): # entries of the written form as typed
    return [ents[i] for i in {i for i,_ in head.get(form,())} if not unih(ents[i])]
def rep(name,t):
    segs=decode(t); chars=sum(l for _,l,_ in segs); c=Counter(); by=Counter(); hist=Counter()
    for a,l,i in segs:
        f=t[a:a+l]; v=variants(f); c['tok']+=1
        if i<0: c['unk']+=l
        if l==1: c['single']+=1
        rd={e.canon.lower() for e in v}; rc={e.canon.lower() for e in v if not proper(e)}
        if len(v)>1: c['ment']+=1;c['ment_ch']+=l
        if len(rd)>1: c['mrd']+=1;c['mrd_ch']+=l
        if len(rc)>1: c['mrc']+=1;c['mrc_ch']+=l;by[f]+=1
    n=c['tok']
    print(f"{name}: chars {chars} segs {n}; single-char segs {c['single']/n:.1%}; unknown chars {c['unk']/chars:.2%}; segs >1 entry {c['ment']/n:.1%} (chars {c['ment_ch']/chars:.1%}); >1 reading {c['mrd']/n:.1%} ({c['mrd_ch']/chars:.1%}); >1 common reading {c['mrc']/n:.1%} ({c['mrc_ch']/chars:.1%})")
    print('  top:',' '.join(f'{f}{k}' for f,k in by.most_common(40)), '| top40 cover', f"{sum(k for _,k in by.most_common(40))/max(1,sum(by.values())):.0%}")
B=R+'app/composeApp/src/commonMain/composeResources/files/books/'
for b in ('hulanhezhuan','luohuasheng','yijianxiaoshi'):
    rep(b,open(B+b+'.md').read().split('---',2)[2])
S=ro(R+'pipeline/out/packs/sentences.db')
rep('tatoeba','\n'.join(r[0] for r in S.execute('select zh from sentence')))
