#!/usr/bin/env python3
"""Fourth round: similar words that count as an answer, and common words that no HSK level has.

usage: python3 data4.py   (reads refs/cedict_ts.u8 and pipeline/out/mandarin.db, writes data4.json here)

A word counts as right when the dictionary names the same thing first for both ("same"): the first gloss is equal, notes in
brackets included, so that "hot (spicy)" is not "hot". A word that shares any other gloss gets another try ("near"). The dictionary's own links between entries
are mostly spellings and abbreviations, so they are not enough for this.
"""
import collections, json, re, sqlite3
from pathlib import Path
HERE = Path(__file__).parent; ROOT = HERE.parent.parent
D = json.loads((HERE / "data.json").read_text())
db = sqlite3.connect(f"file:{ROOT}/pipeline/out/mandarin.db?mode=ro", uri=True)
hsk = dict(db.execute("select simp, min(level) from hsk_row group by simp")); rank = dict(db.execute("select simp, min(freq_rank) from entry where freq_rank > 0 group by simp"))
HAN = re.compile(r"[\u3400-\u9fff]")
def gloss(q): return re.sub(r"\s+", " ", q).strip().lower()
entries = []; senses = collections.defaultdict(list)
for line in (ROOT / "refs/cedict_ts.u8").open(encoding="utf8"):
    m = re.match(r"(\S+) (\S+) \[+(.*?)\]+ /(.*)/", line.strip())
    if not m or m[3][:1].isupper(): continue
    ds = [[g for g in map(gloss, d.split(";")) if g and not HAN.search(g) and not g.startswith(("cl:", "variant", "see ", "abbr"))] for d in m[4].split("/")]
    ds = [d for d in ds if d]
    if ds: entries.append((m[1], m[2], m[3], ds, [d for d in m[4].split("/") if not HAN.search(d)])); senses[m[2]].append(len(entries) - 1)
by_first = collections.defaultdict(set); by_any = collections.defaultdict(set)
for i, e in enumerate(entries):
    by_first[e[3][0][0]].add(i)
    for d in e[3]:
        for g in d: by_any[g].add(i)
def common(i): s = entries[i][1]; return len(s) > 1 and rank.get(s, 10**9) < 45000
def same(i): return {j for j in by_first[entries[i][3][0][0]] if entries[j][1] != entries[i][1] and common(j)}
def near(i): return {j: g for d in entries[i][3] for g in d for j in by_any[g] if entries[j][1] != entries[i][1] and common(j)}
words = [w for w in dict.fromkeys(D["groups"]["review"] + D["groups"]["fresh"] + D["groups"]["mine"] + D["groups"]["travel"] + D["groups"]["food"])]
def pick(w): k = D["words"][w]["k"].lower(); return next((i for i in senses[w] if entries[i][2].lower().replace("u:", "ü") == k), senses[w][0] if senses[w] else None)
sim, extra = {}, {}  # extra: what each of them means, to name it when it was the wrong word
for w in words:
    i = pick(w)
    if i is None: continue
    s = same(i); n = {j: g for j, g in near(i).items() if j not in s}
    sim[w] = {"same": sorted({entries[j][1] for j in s}, key=lambda x: rank[x])[:8], "near": {entries[j][1]: g for j, g in sorted(n.items(), key=lambda x: rank[entries[x[0]][1]])[:12]}}
    for j in [*s, *n]:
        if entries[j][1] in sim[w]["same"] or entries[j][1] in sim[w]["near"]: extra.setdefault(entries[j][1], (entries[j][4] or entries[j][3][0])[0])
H = [i for w in hsk for i in senses[w][:1]]
stats = {"hsk": len(H), "same": sum(bool(same(i)) for i in H), "near": sum(bool(near(i)) for i in H)}
top = [s for s, in db.execute("select simp from entry where freq_rank > 0 and char_count > 1 group by simp order by min(freq_rank)") if s not in hsk and senses[s]][:60]
(HERE / "data4.json").write_text(json.dumps({"sim": sim, "gloss": extra, "stats": stats, "common": [[s, entries[senses[s][0]][4][0]] for s in top if entries[senses[s][0]][4]]}, ensure_ascii=False, indent=0))
print(stats)
for w, v in sim.items(): print(w, D["words"][w]["d"][0], "| same:", v["same"], "| near:", list(v["near"].items())[:7])
print("common outside HSK:", top)
