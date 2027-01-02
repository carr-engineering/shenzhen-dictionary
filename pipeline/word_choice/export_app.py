"""Sentences with today's cut and the answers of scorer_c.py, to check the app's port of the network (WordChoiceTest).
The table of written forms that the app reads is made by the data set build (szdict/word_choice.py).

python3 export_app.py <vectors.json> [number of sentences]"""
from scorer_c import *
def vectors(net,texts):
    o=[]
    for t in texts:
        scr=script(t); sg=decode(t); W_=[(a,l,c) for a,l,i in sg if i>=0 for c in [cand(t[a:a+l],scr)] if c]; P=[]
        for (a,l,c),z in zip(W_,net(t,sg,W_) if W_ else []):
            z=np.array(z)/1.9; p=np.exp(z-z.max()); p/=p.sum(); P.append([a,l,[pick(x[2],t[a:a+l],scr) for x in c],[round(float(v),5) for v in p]])
        o.append({'text':t,'cut':[list(x) for x in sg],'words':P,'entries':[x[2] for x in decode_c(t,net)[0]]})
    return o
if __name__=='__main__':
    m=str(Path(__file__).resolve().parent/'model/c.bin')
    L=[json.loads(l)['text'] for f in ('test.jsonl','test_paste.jsonl') for l in open(Path(m).parents[1]/'labels'/f,encoding='utf8')]; k=int(sys.argv[2]) if len(sys.argv)>2 else len(L); L=L[::max(1,len(L)//k)][:k]
    json.dump(vectors(Net(m),L),open(sys.argv[1],'w',encoding='utf8'),ensure_ascii=False,separators=(',',':')); print(len(L),'sentences')
