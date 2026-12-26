from appseg import *
from collections import Counter,defaultdict
body={}
forms=defaultdict(list)
for e in ents.values():
    if not unih(e): forms[e.simp].append(e)
han=lambda s:all(ishan(c) for c in s)
forms={f:v for f,v in forms.items() if han(f)}
print('hanzi simplified forms',len(forms),'entries',sum(map(len,forms.values())))
def readings(v): return {e.canon.lower() for e in v}
m=[f for f,v in forms.items() if len(v)>1]
mr=[f for f in m if len(readings(forms[f]))>1]
nt=lambda s:''.join(c for c in s if not c.isdigit())
print('forms >1 entry',len(m),' >1 reading',len(mr),' single-char',sum(len(f)==1 for f in mr),' multi',sum(len(f)>1 for f in mr))
print('same reading, several entries',len(m)-len(mr))
nonprop=[f for f in mr if len(readings([e for e in forms[f] if not proper(e)]))>1]
print('>1 reading without proper nouns',len(nonprop), 'single',sum(len(f)==1 for f in nonprop))
fr=lambda f:min(e.fr for e in forms[f])
for lim in (1000,3000,5000,10000,20000):
    print('rank<=',lim,'forms',sum(fr(f)<=lim for f in forms),'>1 entry',sum(fr(f)<=lim for f in m),'>1 reading',sum(fr(f)<=lim for f in mr),'>1 common reading',sum(fr(f)<=lim for f in nonprop))
multi=sorted([f for f in nonprop if len(f)>1],key=fr)[:60]
print('multi:',' '.join(f+':'+'/'.join(sorted(readings(forms[f]))) for f in multi))
