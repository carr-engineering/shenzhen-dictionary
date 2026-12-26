from acc import *
c=Counter();n=0
for b in ('hulanhezhuan','luohuasheng','yijianxiaoshi'):
    txt=open(R+f'app/composeApp/src/commonMain/composeResources/files/books/{b}.md').read().split('---',2)[2]
    for s,l,i in decode(txt):
        n+=1
        if i<0: continue
        f=txt[s:s+l]; e=ents[i]
        if e.trad!=f and any(x.trad==f for x in common(f)): c[f,e.trad,e.canon,'/'.join(sorted({x.canon for x in common(f) if x.trad==f}))]+=1
print(n,sum(c.values())); print(c.most_common(25))
