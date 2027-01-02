"""A short word to practise every syllable and tone in: two characters, common, with a recording where there is one.
The scorer needs a word: alone, it calls 46% of a native speaker's 3rd tones wrong; in two-character words it called 1 of 80 tones unclear and none wrong.
usage: python3 design/pronunciation/words.py   -> words.json"""
import json, sys
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "site"))
import generate as g
ds = g.Dataset(ROOT / "pipeline/out", g.MODES["zh"])
norm = lambda s: s.lower().replace("u:", "v").replace("ü", "v")
rec = {p.stem for p in (ROOT / "pipeline/out/packs/audio/cmn-word").glob("*.ogg")}
clips = json.load(open(Path(__file__).parent / "syllables.json"))
by = {}
for e in ds.entries.values():
    s = norm(e.canonical).split()
    if len(s) != 2 or len(e.simp) != 2 or not e.gloss or e.canonical[:1].isupper() or any(c.isupper() for c in e.canonical): continue
    level = min((int(x) for x in str(e.hsk).replace("[", "").replace("]", "").replace(",", " ").split() if x.isdigit()), default=9) if e.hsk else 9
    for i, x in enumerate(s):
        if s == [x, x] and i: continue
        sandhi = s == [s[0], s[1]] and s[0][-1] == "3" and s[1][-1] == "3" and i == 0      # 你好: the first one is said as a 2nd tone
        by.setdefault(x, []).append(((sandhi, "_".join(s) not in rec, level, i, e.freq), [e.simp, e.trad, " ".join(s), i, g.short(g.first_sense(e.gloss), 28), "_".join(s) in rec, level]))
out = {c: [w for k, w in sorted(by.get(c, []), key=lambda t: t[0]) if not k[0]][:2] for c in clips if clips[c]}
(Path(__file__).parent / "words.json").write_text("{\n" + ",\n".join(f' "{k}": {json.dumps(v, ensure_ascii=False)}' for k, v in out.items()) + "\n}\n")
print(len(out), "syllables;", sum(bool(v) for v in out.values()), "with a word;", sum(bool(v) and v[0][5] for v in out.values()), "with a recorded one")
for c in "qi1 qi2 qi3 qi4 chi1 ma1 ma2 ma3 ma4 xi1 lv4 nv3 shi4 zhang1".split(): print(c, out.get(c))
