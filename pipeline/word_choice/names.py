from appseg import *
show=lambda t:' '.join(t[a:a+l]+('' if i>=0 else '?') for a,l,i in decode(t))
for t in ['單雄信看着仇英','仇和平是单老师的朋友','王小波的小说很有意思','李建国和张小丽结婚了','哈利波特拿起魔杖','达西先生看着伊丽莎白','曾国藩給弟弟寫信','林黛玉和贾宝玉在大观园','任盈盈看着令狐冲','赵树理写了小二黑结婚','高兴地对李高兴说']: print(show(t))
txt=open(R+'app/composeApp/src/commonMain/composeResources/files/books/hulanhezhuan.md').read()
import re
i=txt.find('馮歪嘴子'); 
for q in ('馮歪嘴子','有二伯','王大姐','團圓媳婦'):
    for m in list(re.finditer(q,txt))[:2]: print(q,'>',show(txt[max(0,m.start()-12):m.end()+12].replace('\n','')))
# proper entries available
p=[e for e in ents.values() if proper(e)]; print('proper entries',len(p),'surname-like single',sum(len(e.simp)==1 for e in p))
sur=[e for e in p if len(e.simp)==1]; from collections import Counter
diff=[]
for e in sur:
    o={x.canon.lower() for x in ents.values() if 0} 
byf={}
for e in ents.values():
    if not unih(e) and len(e.simp)==1: byf.setdefault(e.trad,[]).append(e)
d=[f for f,v in byf.items() if {e.canon.lower() for e in v if proper(e)} and not {e.canon.lower() for e in v if proper(e)}<={sorted([e for e in v if not proper(e)] or v,key=rrank)[0].canon.lower()}]
print('characters whose proper reading differs from the primary one',len(d),''.join(d[:80]))
S=ro(R+'pipeline/out/packs/sentences.db')
y=ro(R+'pipeline/out/cantonese.db')
fm={}
for t,c,fl in y.execute('select trad,reading_canonical,flags from entry'):
    if not fl>>2&1: fm.setdefault(t,set()).add(c.lower())
print('cantonese forms',len(fm),'>1 reading',sum(len(v)>1 for v in fm.values()),'single',sum(len(v)>1 and len(k)==1 for k,v in fm.items()))
