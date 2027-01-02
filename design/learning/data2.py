"""Extra real data for the second round: characters and grammar titles per HSK level, and parts of speech.
usage: python3 data2.py <folder of hsk-syllabus-vocabulary-parser>"""
import csv, json, re, sys, pathlib
src = pathlib.Path(sys.argv[1]); here = pathlib.Path(__file__).parent
words = json.loads((here / "data.json").read_text())["words"]
key = lambda l: "7" if str(l).startswith("7") else str(l)
chars, gram = {}, {}
for r in csv.DictReader(open(src / "hsk_char_list.tsv"), delimiter="\t"):
    chars.setdefault(key(r["recognition_level"]), []).append(r["char"])
for l in json.load(open(src / "hsk_grammar_lessons.json"))["lessons"]:
    t = re.sub(r"\{\{word\|([^|}]*)[^}]*\}\}", r"\1", l["title"])
    if l["hsk_levels"]: gram.setdefault(key(min(l["hsk_levels"])), []).append(t)
pos = {}
for r in csv.DictReader(open(src / "hsk_word_list.tsv"), delimiter="\t"):
    w = next((r[k] for k in ("word", "simplified", "headword") if k in r), "")
    p = next((r[k] for k in ("parts_of_speech", "pos", "part_of_speech") if k in r), "")
    if w in words and w not in pos: pos[w] = p
out = dict(charN={k: len(v) for k, v in chars.items()}, chars={k: v[:84] for k, v in chars.items()}, gramN={k: len(v) for k, v in gram.items()}, gram={k: [t for t in v if "{{" not in t and len(t) < 60][:12] for k, v in gram.items()}, pos=pos)
(here / "data2.json").write_text(json.dumps(out, ensure_ascii=False))
print(out["charN"], out["gramN"], list(pos.items())[:12]); print(out["gram"]["2"])

# example sentences with the reading of every character, for the tone colours (needs pypinyin: uv run --with pypinyin)
try:
    from pypinyin import lazy_pinyin, Style
    data = json.loads((here / "data.json").read_text()); ex = {}
    for w, l in data["examples"].items():
        rows = []
        for zh, en in [x for x in l if re.fullmatch(r"[\u4e00-\u9fff，。？！、]+", x[0].replace("?", "？").replace("!", "！"))][:3]:
            zh = zh.replace("?", "？").replace("!", "！"); ps = lazy_pinyin(zh, style=Style.TONE3, neutral_tone_with_five=True, v_to_u=True, errors=lambda s: list(s)); i = zh.find(w)
            # the dictionary's own readings win (neutral tones), then a few words by hand
            for t, k in [*((t, x["k"]) for t, x in words.items() if len(t) > 1), ("关系", "guan1 xi5"), ("麻烦", "ma2 fan5"), ("便得", "bian4 de5"), ("豫地", "yu4 de5"), ("一家", "yi4 jia1"), ("窗户", "chuang1 hu5")]:
                j = zh.find(t)
                if j >= 0: ps[j:j + len(t)] = k.split(" ")
            rows.append(dict(w=[[c, p if re.search(r"\d$", p) else ""] for c, p in zip(zh, ps, strict=True)], en=en, hl=[i, i + len(w)]))
        ex[w] = rows
    out["ex"] = ex; (here / "data2.json").write_text(json.dumps(out, ensure_ascii=False)); print({w: [" ".join(c + p for c, p in r["w"]) for r in v] for w, v in ex.items()})
except ImportError: print("no pypinyin: example sentences left out")
