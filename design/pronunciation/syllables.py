"""The characters shown for every syllable and tone: the most common ones, from the app's own dictionary.
usage: python3 design/pronunciation/syllables.py   -> syllables.json"""
import json, sys
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "site"))
import generate as g

ds = g.Dataset(ROOT / "pipeline/out", g.MODES["zh"])
clips = sorted(p.stem for p in (ROOT / "pipeline/out/packs/audio/cmn-syl").glob("*.ogg"))
norm = lambda s: s.lower().replace("u:", "v").replace("ü", "v")
by = {}
for e in ds.entries.values():
    if len(e.simp) == 1 and g.is_han(e.simp) and e.gloss:
        by.setdefault(norm(e.canonical), []).append(e)
main = {}                                   # a character's own reading: its HSK one, else its first
for forms in ds.by_form["hans"].items():
    if len(forms[0]) == 1: main[forms[0]] = norm(forms[1][0].canonical)
bad = ("surname", "variant of", "old variant", "used in", "see ", "abbr", "Japanese", "archaic", "(old)", "(literary)", "(dialect)", "(bound form)")
plain = lambda e: all("\u4e00" <= c <= "\u9fff" for c in e.simp + e.trad)      # not a rare extension character
def order(e):
    return (not plain(e), main.get(e.simp) != norm(e.canonical), not e.hsk, e.gloss.startswith(bad), e.freq)
out, none = {}, []
for c in clips:
    seen, rows = set(), []
    for e in sorted(by.get(c, []), key=order):
        if e.simp in seen: continue
        if rows and not (plain(e) and (e.hsk or e.freq < 20000)): continue      # a second one only if it is common
        seen.add(e.simp); rows.append([e.simp, e.trad, g.short(g.first_sense(e.gloss), 28), e.id])
        if len(rows) == 2: break
    if not rows: none.append(c)
    out[c] = rows
(Path(__file__).parent / "syllables.json").write_text("{\n" + ",\n".join(f' "{k}": {json.dumps(v, ensure_ascii=False)}' for k, v in out.items()) + "\n}\n")
print(len(out), "syllables,", len(none), "without a character:", " ".join(none))
for c in "ma1 ma2 ma3 ma4 ma5 qi1 qi2 qi3 qi4 chi1 chi2 chi3 chi4 lv4 xi1 xi3 shi4 shi2 er4".split(): print(c, out.get(c))
