from acc import *
import re,subprocess
# argument: a folder with chop/run-norm.sh, which prints what NeuTTS makes of each line of a file (neutts_normalise)
N=sys.argv[1].rstrip('/')+'/'
g2=[g for g in gold if not re.search(r'[A-Za-z0-9%{}]',g[0])]
open(N+'chop/gold.txt','w').write('\n'.join(g[0] for g in g2)+'\n')
o=subprocess.run(['bash',N+'chop/run-norm.sh','chop/gold.txt','0'],capture_output=True,text=True).stdout.splitlines()
rd=[l.split('->',1)[1] for l in o if l.lstrip().startswith('->')]
assert len(rd)==len(g2),(len(rd),len(g2))
def run(only=None):
    n=0;ev=Counter();ea=Counter();both=0;skipped=0;ov=oa=0;fixed=broken=0
    for g,r in zip(g2,rd):
        sy=re.findall(r"[a-z]+[1-5]?",r); hz=[j for j,c in enumerate(g[0]) if ishan(c)]
        if len(sy)!=len(hz): skipped+=1; continue
        V=dict(zip(hz,sy)); A={}
        for a,l,i in decode(g[0]):
            if i<0: continue
            s=syl(ents[i])
            if len(s)==l:
                for k in range(l): A[a+k]=s[k]
        for j in hz:
            t=g[2][j]
            if t is None or j not in A: continue
            n+=1; v=V[j]; v=v if v[-1].isdigit() else v+'5'; v=v.replace('v','u:')
            x=same(v,t,g[0][j]) or same(V[j],t,g[0][j]); y=same(A[j],t,g[0][j])
            ov+=x;oa+=y; fixed+=(y and not x); broken+=(x and not y)
            if not x: ev[g[0][j],v,t[0]+str(t[1])]+=1
            if not y: ea[g[0][j],A[j],t[0]+str(t[1])]+=1
    print(f'characters {n}, sentences skipped {skipped}; voice wrong {n-ov} ({1-ov/n:.2%}), app wrong {n-oa} ({1-oa/n:.2%}); app right where voice wrong {fixed}, voice right where app wrong {broken}')
    print('voice:',ev.most_common(22)); print('app:',ea.most_common(12))
run()
