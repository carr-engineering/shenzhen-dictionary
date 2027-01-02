"""Real data for the third round: Cantonese readings and recordings, traditional characters, every grammar lesson.
usage: python3 data3.py <more.json of the first round> <folder>   -> data3.json here, more3.json and clipsyue.json in the folder"""
import base64, json, re, sqlite3, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
here = Path(__file__).resolve().parent; ROOT = here.parents[1]; OUT = ROOT / "pipeline/out"; more = json.loads(Path(sys.argv[1]).read_text()); dest = Path(sys.argv[2])
ro = lambda p: sqlite3.connect(f"file:{p}?mode=ro", uri=True)
yue, man, gr, sen = ro(OUT / "cantonese.db"), ro(OUT / "mandarin.db"), ro(OUT / "packs/grammar.db"), ro(OUT / "packs/sentences-yue.db")
dec = ro(OUT / "packs/decomposition.db")
D, D2 = (json.loads((here / f).read_text()) for f in ("data.json", "data2.json"))
Y = {}
for t, s, k, hsk, rank in yue.execute("select trad, simp, reading_canonical, hsk, freq_rank from entry where char_count<=6 order by (hsk='' or hsk='[]'), freq_rank"):
    if re.fullmatch(r"([a-z]+[1-6] ?)+", k):
        for w in (t, s): Y.setdefault(w, k)
PAIR, TR = {}, {}
rows = man.execute("select trad, simp, hsk, freq_rank from entry where char_count<=6").fetchall()
for t, s, _, rank in rows:
    if len(s) > 1 and len(t) == len(s):
        for x, y in zip(s, t): PAIR.setdefault(x, {}); PAIR[x][y] = PAIR[x].get(y, 0) + 1 / (rank + 200)
CM = {c: max(v, key=v.get) for c, v in PAIR.items()}   # the traditional form a character has in the most used words
for t, s, hsk, rank in sorted(rows, key=lambda r: (sum(CM.get(x, x) != y for x, y in zip(r[1], r[0])), r[3])): TR.setdefault(s, t)
HAND = {"行": "hang4", "长": "coeng4", "得": "dak1", "了": "liu5", "的": "dik1", "大夫": "daai6 fu1", "还": "waan4", "中": "zung1", "好": "hou2", "分": "fan1", "为": "wai6", "重": "cung5", "近": "gan6", "重要": "zung6 jiu3"}
Y.update(HAND)
def read(text):
    """Readings by the longest words of the Cantonese dictionary."""
    out, i = [], 0
    while i < len(text):
        for n in range(min(6, len(text) - i), 0, -1):
            w = text[i:i + n]
            if w in Y and len(Y[w].split()) == n: out += list(zip(w, Y[w].split())); i += n; break
        else: out.append((text[i], "")); i += 1
    return out
words = {w: " ".join(r for _, r in read(x["t"])) for w, x in D["words"].items()}
print("no Cantonese:", [w for w, k in words.items() if not k or len(k.split()) != len(w)])
S5 = ["我在等火车", "请给我菜单", "这方便得多了", "我的行李丢了", "到机场有多远"]
small = {c: Y.get(TR.get(c, c)) or Y.get(c) for c in {c for s in S5 for c in s}}
shown = {w for i in range(1, 8) for w in D["hsk"][str(i)]["w"][:26]} | {c for l in D2["chars"].values() for c in l} | {c for s in S5 for c in s}
trad = {w: TR[w] for w in shown if TR.get(w, w) != w}
# every grammar lesson of the app, by its lowest level; 8 = outside HSK
gram = {i: [] for i in range(1, 9)}
ORD = {l: o for l, o in gr.execute("select pl.lesson, min(p.level * 1000 + p.ord) from point_lesson pl join point p on p.id = pl.point group by pl.lesson")}
for title, levels, _ in sorted(gr.execute("select title, levels, id from lesson"), key=lambda r: (ORD.get(r[2], 99999), re.sub(r"[^a-z ]", "", r[0].lower()))):
    parts, lv = json.loads(title), json.loads(levels); gram[min(lv) if lv else 8].append(["".join(p.get("t") or p["w"] for p in parts), "".join(p.get("t") or p["h"] for p in parts)])
for l in gram.values():   # straight quotes of the source become curly ones
    for x in l: x[:] = [re.sub(r'"([^"]*)"', "\u201c\\1\u201d", y) for y in x]
# radicals: Cantonese reading and traditional form of every character
LATER = set("纟讠钅饣见贝车长门韦页风飞马鱼鸟麦黾齐齿龙龟")
for r in more["radicals"]:
    r["y"] = Y.get(r["b"]) or Y.get(TR.get(r["b"], r["b"])) or ""
    if (r.get("f") or "") in LATER: r["ft"] = 1
    for c in r["c"]: del c[5:]; t = TR.get(c[0], c[0]); c += [Y.get(t) or Y.get(c[0]) or "", *([t, (dec.execute("select strokes from decomp where ch=?", (t,)).fetchone() or [c[2]])[0] or c[2]] if t != c[0] else [])]
ex = {}
for w in D2["ex"]:
    t = D["words"][w]["t"]; rows = []
    for zh, alt, en in sen.execute("select zh, zh_alt, en from sentence where zh like ? and length(zh)<16 and en<>'' order by length(zh) limit 12", (f"%{t}%",)):
        if not re.fullmatch(r"[\u4e00-\u9fff，。？！、]+", zh) or len(zh) != len(alt or zh): continue
        rs = read(zh); i = zh.find(t)
        if any(not k and re.match(r"[\u4e00-\u9fff]", c) for c, k in rs): continue
        rows.append(dict(w=[[a, k, c] for (c, k), a in zip(rs, alt or zh)], en=en, hl=[i, i + len(t)]))
        if len(rows) == 3: break
    ex[w] = rows
print({w: len(v) for w, v in ex.items()}); print([" ".join(c + k for c, k, _ in [(x[2], x[1], 0) for x in r["w"]]) + " | " + r["en"] for v in list(ex.values())[:8] for r in v[:1]])
(here / "data3.json").write_text(json.dumps(dict(yue={**words, **small}, trad=trad, gramN={k: len(v) for k, v in gram.items()}), ensure_ascii=False))
(dest / "more3.json").write_text(json.dumps({**more, "gram": gram, "exY": ex}, ensure_ascii=False, separators=(",", ":")))
need = sorted({s for k in [*words.values(), *(x for x in small.values() if x), *(r["y"] for r in more["radicals"]), *(c[5] for r in more["radicals"] for c in r["c"] if c[3] and c[3] < 5), *(x[1] for v in ex.values() for r in v for x in r["w"])] for s in k.split()})
A = OUT / "packs/audio/yue-syl"; have = [s for s in need if (A / f"{s}.ogg").exists()]; print(len(need), "syllables,", len(need) - len(have), "without a recording", [s for s in need if s not in have][:10])
enc = lambda s: (s, base64.b64encode(subprocess.run(["ffmpeg", "-v", "error", "-i", A / f"{s}.ogg", "-ac", "1", "-ar", "16000", "-b:a", "16k", "-write_xing", "0", "-f", "mp3", "-"], capture_output=True, check=True).stdout).decode())
with ThreadPoolExecutor(6) as p: (dest / "clipsyue.json").write_text(json.dumps(dict(p.map(enc, have))))
print({k: len(v) for k, v in gram.items()}, trad.__repr__()[:200], {f.name: f.stat().st_size for f in (here / "data3.json", dest / "more3.json", dest / "clipsyue.json")})
print({w: words[w] for w in "方便 朋友 谢谢 电脑 时间 喜欢 缘分 机场 行李 男孩 女孩 大夫 买单 中间 熟悉 附近 你好 您好 自己 知道".split() if w in words})
