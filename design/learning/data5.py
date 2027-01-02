"""Every radical with every character filed under it in the dictionary.  usage: python3 data5.py <folder for rads.json>
rads.json: {number: [[character, its other form, strokes beside the radical, the same for the other form, Mandarin, Cantonese, meaning, 1 if both forms are filed here or 2 if this is a traditional form whose simplified one is elsewhere], ...]}, the most used first."""
import json, re, sqlite3, sys, unicodedata
from pathlib import Path
here = Path(__file__).resolve().parent; O = here.parents[1] / "pipeline/out"; ro = lambda p: sqlite3.connect(f"file:{p}?mode=ro", uri=True)
sys.path.insert(0, str(here.parents[1] / "pipeline")); from szdict import enc
db, dec = ro(O / "mandarin.db"), ro(O / "packs/decomposition.db"); Z = enc.body_dict(db)
# how much each character is used, and with which reading: from all the words it stands in
use, sound, old, syl = {}, {}, {}, lambda k: k.lower().split(" ")
for t, s, k, f in db.execute("select trad,simp,reading_canonical,freq_rank from entry where char_count between 1 and 4 and freq_rank is not null"):
    w, ks = 1 / (f + 100), syl(k)
    for c in t: old[c] = old.get(c, 0) + w
    for text, part in ((s, 1), (t, 1 if t == s else .02)):
        for c, y in zip(text, ks if len(ks) == len(text) else [""] * len(text)):
            use[c] = use.get(c, 0) + w * part
            if y and len(text) > 1: sound.setdefault(c, {}); sound[c][y] = sound[c].get(y, 0) + w
best = {}
for id, t, s, k, f, h in db.execute("select id,trad,simp,reading_canonical,freq_rank,hsk from entry where char_count=1"):
    senses = (enc.read_body(db, id, Z) or {}).get("senses", []); d = next((x["t"] for x in senses if "surname" not in (x.get("tags") or []) and not re.match(r"(old |archaic |erhua )?variant|used in|see ", x["t"])), senses[0]["t"] if senses else "")
    lv = min((x["l"] for x in json.loads(h or "[]") if not x.get("x")), default=0)
    for c, o in {(s, t), (t, s)}:
        part = sound.get(c, {}); share = part.get(k.lower(), 0) / sum(part.values()) if part else 0
        rank = (0 if lv else 1, lv if share > .1 else 9, bool(senses) and ("surname" in (senses[0].get("tags") or []) or senses[0]["t"][:1].isupper() or "variant" in senses[0]["t"]) or not senses, -round(share, 2), -old.get(t, 0), f if f is not None else 1e9)
        if c not in best or rank < best[c][0]: best[c] = (rank, k, d, lv, -use.get(c, 0), o)
strokes = dict(dec.execute("select ch, strokes from decomp")); ids = {c: (i or "") + (p or "") for c, i, p in dec.execute("select ch, ids, parts from decomp")}
SIMP = {r[0] for r in db.execute("select simp from entry where char_count=1")}
Y = {}   # the reading of the most used word, those of HSK first
for t, s, k in ro(O / "cantonese.db").execute("select trad, simp, reading_canonical from entry where char_count=1 order by (hsk='' or hsk='[]'), freq_rank"):
    for w in (t, s): Y.setdefault(w, k)
Y.update({"行": "hang4", "长": "coeng4", "長": "coeng4", "得": "dak1", "了": "liu5", "的": "dik1", "还": "waan4", "還": "waan4", "中": "zung1", "好": "hou2", "分": "fan1", "为": "wai6", "為": "wai6", "重": "cung5", "近": "gan6", "说": "syut3", "說": "syut3", "请": "cing2", "請": "cing2", "话": "waa6", "話": "waa6", "派": "paai3"})
alias = {}
for f, n in dec.execute("select form, number from radical_alias"): alias.setdefault(n, []).append(f)
LONG = {140: {"艹": 3, "⺾": 3}, 162: {"辶": 3}, 163: {"阝": 2}, 170: {"阝": 2}}
def more(c, n):
    """Strokes beside the radical, in the form the radical has in this character."""
    b = unicodedata.normalize("NFKC", chr(0x2F00 + n - 1)); forms = {f: LONG.get(n, {}).get(f) or strokes.get(f) for f in [b, *alias.get(n, [])]}
    if c in forms: return 0
    hit = [s for f, s in forms.items() if s and f in ids.get(c, "")]
    return max(0, strokes[c] - (hit[0] if hit else strokes.get(b) or 0))
def plain(d):
    """The first meaning without its notes; the note itself when there is nothing else."""
    for g in re.sub(r"\s*\([^)]*\)", "", d).split(";"):
        g = g.strip(" ,;")
        if g: break
    else: g = re.sub(r"^\(|\)$", "", d.split("; ")[0].strip())
    if g.count("(") != g.count(")"): g = re.sub(r"\s*\([^)]*$", "", g) or g.strip("( ")
    return g if len(g) < 34 else g[:32].rsplit(" ", 1)[0].rstrip(",") + "…"
EN = {"话": "speech; words", "派": "to send; group", "字": "character", "点": "dot; o’clock", "号": "number; day", "考": "to test"}
out, chars_of, skipped = {}, {}, 0
for n, chars in dec.execute("select number, chars from radical_index order by number"):
    have = [c for c in chars if c in best and strokes.get(c)]; skipped += len(chars) - len(have); S = set(have); rows = []; chars_of[n] = len(have)
    for c in have:
        _, k, d, lv, f, o = best[c]; simp = c in SIMP
        if not simp and o != c and o in S and best[o][5] == c: continue   # stands in the row of its simplified form
        o = "" if o == c else o; both = 1 if o and o in S and simp else 2 if o and not simp else 0; d = EN.get(c) or plain(d) or (f"another form of {o}" if o else "")
        rows.append(((d.startswith(("another form", "variant", "old var")) or not d, f), [c, o, more(c, n), more(o, n) if both == 1 else 0, "" if "xx" in k else k.lower(), (Y.get(o) if both == 1 else None) or Y.get(c) or "", d, both]))
    rows.sort(key=lambda r: r[0]); out[n] = [r[1] for r in rows]
shown = {x for r in out.values() for w in r for x in w[:2]}; lost = [c for n, cs in dec.execute("select number, chars from radical_index") for c in cs if c in best and strokes.get(c) and c not in shown]
dest = Path(sys.argv[1]) / "rads.json"; dest.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":"))); (here / "data6.json").write_text(json.dumps(chars_of))
print(len(out), "radicals", sum(chars_of.values()), "characters in", sum(map(len, out.values())), "rows; without an entry:", skipped, "; lost:", lost[:10], dest.stat().st_size, "bytes; most rows", max((len(r), n) for n, r in out.items()), "fewest", sorted((len(r), n) for n, r in out.items())[:5])
for n, c in ((85, "泉河没"), (149, "说誾警"), (140, "草花"), (162, "这迎"), (9, "你人今")): print(n, [x for x in out[n] if x[0] in c])
