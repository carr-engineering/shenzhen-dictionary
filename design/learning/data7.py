"""The words of the conversations, as the dictionary has them, for the card that opens when one is tapped.  usage: python3 data7.py   -> data7.json"""
import json, re, sqlite3, sys
from pathlib import Path
here = Path(__file__).resolve().parent; O = here.parents[1] / "pipeline/out"; ro = lambda p: sqlite3.connect(f"file:{p}?mode=ro", uri=True)
sys.path.insert(0, str(here.parents[1] / "pipeline")); from szdict import enc
db = ro(O / "mandarin.db"); Z = enc.body_dict(db); have = json.loads((here / "data.json").read_text())["words"]; yue = {}
for t, s, k in ro(O / "cantonese.db").execute("select trad,simp,reading_canonical from entry where char_count<=6 order by (hsk='' or hsk='[]'), freq_rank"): yue.setdefault(s, k)
out, lost = {}, []
HAND = {"点": ["o’clock", "dot; point"], "号": ["day of the month; number"], "考": ["to take an exam; to test"], "事儿": ["matter; thing to do"], "没有": ["to not have; there is not", "haven’t"], "谢": ["a family name", "to thank"], "字": ["character; letter"], "球": ["ball"], "准备": ["to prepare"], "半": ["half"]}
for w, k in sorted({(w[0], w[1]) for c in json.loads((here / "data5.json").read_text()) for l in c["lines"] for w in l["w"] if w[1]}):
    if w in have or w in out: continue
    rows = db.execute("select id,trad,simp,reading_canonical,hsk,freq_rank from entry where simp=?", (w,)).fetchall()
    if not rows: lost.append(w); continue
    same = lambda a: re.sub(r"[^a-zü]", "", a.lower()); rows.sort(key=lambda r: (same(r[3]) != same(k), r[3] != k, not r[4] or r[4] == "[]", r[5] if r[5] is not None else 1e9)); r = rows[0]
    d = [s["t"] for s in (enc.read_body(db, r[0], Z) or {}).get("senses", []) if "surname" not in (s.get("tags") or [])][:4]; h = min((x["l"] for x in json.loads(r[4] or "[]") if not x.get("x")), default=0)
    out[w] = {"s": w, "t": r[1], "k": r[3], "d": HAND.get(w, d), "h": h, "y": yue.get(w, "")}
for w, k, d in (('三个', 'san1 ge5', 'three (of something)'), ('两个', 'liang3 ge5', 'two (of something)'), ('五个', 'wu3 ge5', 'five (of something)'), ('六个', 'liu4 ge5', 'six (of something)'), ('不常', 'bu4 chang2', 'not often'), ('哪一天', 'na3 yi1 tian1', 'which day'), ('哪国', 'na3 guo2', 'which country'), ('小美', 'xiao3 mei3', 'Xiaomei, a name')): out[w] = {'s': w, 't': {'三个': '三個', '两个': '兩個', '五个': '五個', '六个': '六個', '哪国': '哪國'}.get(w, w), 'k': k, 'd': [d], 'h': 0, 'y': yue.get(w, '')}
(here / "data7.json").write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":"))); print(len(out), "words; not in the dictionary as one word:", lost)
