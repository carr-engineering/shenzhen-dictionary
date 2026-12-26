from acc import *
# gold reading distribution of single-char segments with several common readings, and today's hits per reading
dist=defaultdict(Counter);hit=defaultdict(Counter);ex=defaultdict(list)
for h,t,a,w,lid in gold:
    for s,l,i in decode(h):
        f=h[s:s+l]
        if i<0 or a[s] is None: continue
        if len({e.canon.lower() for e in common(f) if not proper(e)})<2: continue
        if any(a[s+k] is None for k in range(l)): continue
        g=' '.join(a[s+k][0]+str(a[s+k][1]) for k in range(l)); dist[f][g]+=1
        p=syl(ents[i]); good=all(same(p[k],a[s+k],h[s+k]) for k in range(l)) if len(p)==l else False
        hit[f][g]+=good
        if not good: ex[f].append((h,g,' '.join(p)))
def base(g): return ''.join(c for c in g)
tot=sum(sum(c.values()) for c in dist.values()); 
print('ambiguous mentions',tot)
real=Counter()
for f,c in sorted(dist.items(),key=lambda x:-sum(x[1].values())):
    # minority mentions
    if len(c)>1: print(f,' '.join(f'{g}:{hit[f][g]}/{k}' for g,k in c.most_common()),end=' ; ')
print()
minor=0;minhit=0
for f,c in dist.items():
    top=c.most_common(1)[0][0]
    for g,k in c.items():
        if g!=top and not same(g.split()[0],(top.split()[0][:-1],int(top.split()[0][-1])),f[0]): minor+=k;minhit+=hit[f][g]
print('minority-reading mentions',minor,'today right',minhit)
for f in '还长得地行教只那': print(f,ex[f][:3])
# characters not in ambiguous segs with 只 etc.
import itertools
c=Counter()
for h,t,a,w,lid in gold:
    for j,ch in enumerate(h):
        if ch in '还长得地行重教' and a[j]: c[ch,a[j][0]+str(a[j][1])]+=1
print(c)
