"""Port of today's app segmentation (lattice, bigram, k=1) and entry choice, read-only."""
import sqlite3, math, os, sys
from pathlib import Path
R=str(Path(__file__).resolve().parents[2])+'/'
def ro(p): return sqlite3.connect(f'file:{p}?mode=ro',uri=True)
# SZ_DATA: a folder with the released data set (ci/build-inputs.lock), where pipeline/out was not built
DATA=os.environ.get('SZ_DATA',R+'pipeline/out').rstrip('/')+'/'
D=ro(DATA+'mandarin.db'); L=ro(DATA+'mandarin-lm.db')
MAXW=12; UNK=-20.0; PEN=1.0; BEAM=40.0
class E: __slots__=('id','trad','simp','canon','flags','fr','ulp','disp')
ents={}
for r in D.execute('select id,trad,simp,reading_canonical,flags,freq_rank,ulp,reading_display from entry'):
    e=E(); e.id,e.trad,e.simp,e.canon,e.flags,e.fr,e.ulp,e.disp=r; ents[e.id]=e
proper=lambda e:e.flags&1
seg=lambda e:(e.flags>>1)&1
unih=lambda e:(e.flags>>2)&1
rrank=lambda e:(e.flags>>4)&15
head={}
for k,i,kind in D.execute('select key,entry_id,kind from headword'):
    head.setdefault(k,[]).append((i,kind))
cb={(k,c):v for k,c,v in L.execute('select kind,code,value from lm_codebook where kind<3')}
lme={i:(w,cb[0,u]) for i,w,u in L.execute('select entry_id,lm_word,lm_unigram from lm_entry')}
_b={}
def varint(b,p):
    s=v=0
    while True:
        x=b[p];p+=1;v|=(x&127)<<s;s+=7
        if x<128:return v,p
def bigram(w):
    if w in _b:return _b[w]
    r=L.execute('select block from bigram where left=?',(w,)).fetchone()
    if not r: _b[w]=None;return None
    b=r[0];bo=cb[2,b[0]];n,p=varint(b,1);ids=[];c=0
    for _ in range(n):
        d,p=varint(b,p);c+=d;ids.append(c)
    _b[w]=(bo,{i:cb[1,b[p+k]] for k,i in enumerate(ids)});return _b[w]
def hkey(ek):
    i,kind=ek;e=ents[i]
    return (0 if seg(e) else 1,0 if kind==0 else 1,unih(e),rrank(e),proper(e),e.fr,e.id)
ishan=lambda c:'\u3400'<=c<='\u9fff' or c=='〇' or ord(c)>=0x20000 or '\uf900'<=c<='\ufaff'
def runs(t):
    i=0
    while i<len(t):
        if not ishan(t[i]): i+=1;continue
        j=i
        while j<len(t) and ishan(t[j]): j+=1
        yield i,j
        i=j
def hits(w):
    h=head.get(w)
    if not h:return None
    if len(w)>1 and not any(seg(ents[i]) for i,_ in h):return None
    return h
def decode(t):
    """[(start,len,entry_id or -1)]"""
    out=[]
    for a,b in runs(t):
        n=b-a; st=[None]*(n+1); st[0]={-1:(0.0,None,None)}
        for p in range(n):
            if not st[p]:continue
            edges=[]
            for l in range(1,min(MAXW,n-p)+1):
                h=hits(t[a+p:a+p+l])
                if h is None:
                    if l==1: edges.append((l,-1,UNK,False))
                    continue
                ws=[]
                for i,_ in h:
                    if l>1 and not seg(ents[i]):continue
                    m=lme.get(i)
                    if not m or m[0]<0 or m[0] in [x[0] for x in ws] or len(ws)>=2:continue
                    ws.append(m)
                if ws: edges+=[(l,w,u,True) for w,u in ws]
                else: edges.append((l,-1,UNK*l,True))
            best=max(v[0] for v in st[p].values())
            for lw,v in st[p].items():
                if v[0]<best-BEAM:continue
                bl=bigram(lw) if lw>=0 else None
                for l,w,u,m in edges:
                    lp=u
                    if bl and w>=0: lp=bl[1].get(w); lp=bl[0]+u if lp is None else lp
                    s=v[0]+lp-PEN; d=st[p+l]
                    if d is None:d=st[p+l]={}
                    k=w if w>=0 else -2-p*100-l
                    if k not in d or s>d[k][0]: d[k]=(s,(p,l,w,m),(p,lw))
        # backtrace
        k=max(st[n],key=lambda x:(st[n][x][0],-x)); p=n; path=[]
        while p>0:
            s,e,(pp,pk)=st[p][k]; path.append(e); p,k=pp,pk
        for p,l,w,m in reversed(path):
            if not m: out.append((a+p,l,-1));continue
            h=hits(t[a+p:a+p+l]); c=[x for x in h if w>=0 and lme.get(x[0],(None,))[0]==w] or h
            out.append((a+p,l,min(c,key=hkey)[0]))
    return out
def syl(e): return e.canon.lower().split()
if __name__=='__main__':
    for t in ['我们研究生命科学','我要去图书馆还书','他长得很长','他慢慢地走在地上','我得去银行','單先生還沒來','他還了書','天剛一曚亮']:
        print(t,[(t[a:a+l],ents[i].canon if i>=0 else '?') for a,l,i in decode(t)])
