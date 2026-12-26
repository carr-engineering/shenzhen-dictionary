import sys,json; sys.dont_write_bytecode=True
from appseg import *
sys.path.insert(0,R+'pipeline/packs')
from grammar_words import Sentences,is_hanzi
from collections import Counter
inv=frozenset(r[0] for r in D.execute('select value from syllable'))
cap=lambda e:' '.join(s[:1].upper()+s[1:] for s in e.canon.split()) if proper(e) else e.canon
S=Sentences([(e.trad,e.simp,cap(e),e.id) for e in ents.values() if not unih(e)],inv,
  {e.simp:max(1,int(math.exp(e.ulp/100)*8e7)) for e in ents.values() if e.ulp})
gold=[];seen=set();bad=0
for ln in open(R+'pipeline/sources-pinned/grammar/lessons.jsonl'):
    for x in json.loads(ln)['examples']:
        h,t,p=x.get('zh-Hans'),x.get('zh-Hant'),x.get('pinyin')
        if not h or not p or h in seen: continue
        seen.add(h)
        t=t if t and len(t)==len(h) else h
        a=S.align(h,p); w=S.words(h,t,p) if a else None
        if not w: bad+=1; continue
        gold.append((h,t,a,w,json.loads(ln)["lesson_id"]))
if __name__=='__main__': print('sentences',len(gold),'not aligned',bad,'chars',sum(sum(x is not None for x in g[2]) for g in gold))
