# /// script
# requires-python = ">=3.12"
# dependencies = ["pyyaml", "opencc-python-reimplemented>=0.1.7"]
# ///
"""Checks example sentences against the built dataset and writes them as JSON.
usage: uv run pipeline/examples/check.py [--ids] [--out FILE] [--reviewed WORD ...] [--next N]
--ids gives every `id: NEW` its random, permanent id.
--reviewed records that the user has reviewed these words, as they are now, in reviewed.json.
--next lists the next N words of the level that have no sentences yet, with their exact meanings."""
import datetime, json, re, secrets, sqlite3, sys
from pathlib import Path

here = Path(__file__).resolve().parent
sys.path.append(str(here / "vendor"))  # the libraries, in the standalone package only
import yaml  # noqa: E402
from opencc import OpenCC  # noqa: E402

sys.path.insert(0, str(here.parent))
from szdict import enc  # noqa: E402

src = here / "hsk1.yaml"
if "--ids" in sys.argv:
    text, used = src.read_text(), set(re.findall(r"id: ([a-z0-9]{6})$", src.read_text(), re.M))
    def new(_):
        while (i := "".join(secrets.choice("abcdefghijklmnopqrstuvwxyz0123456789") for _ in range(6))) in used or i.isdigit(): pass
        used.add(i)
        return f"id: {i}"
    src.write_text(re.sub(r"id: NEW$", new, text, flags=re.M))

# what the user has reviewed: the date of each word, and each sentence exactly as it was then. A sentence that was
# changed or added later no longer matches, so it shows up as not reviewed by itself.
rev_file = here / "reviewed.json"
reviewed = json.loads(rev_file.read_text()) if rev_file.exists() else {"words": {}, "sentences": {}}
seen = lambda s: [s["zh"], s["py"], s["en"]]

db = sqlite3.connect(f"file:{here.parent}/out/mandarin.db?mode=ro", uri=True)
zdict, s2t = enc.body_dict(db), OpenCC("s2tw")
# levels come from the HSK syllabus only: a word, and where the syllabus says so, a part of speech of it
official = {}
for simp, lv, pos, extra in db.execute("SELECT simp, level, pos, extra_levels FROM hsk_row"):
    for l, ps in [(lv, json.loads(pos))] + [(x["l"], x["pos"]) for x in json.loads(extra)]:
        for p in ps or [None]: official.setdefault(simp, {}).setdefault(p, l)
level = {w: min(d.values()) for w, d in official.items()}
# short forms of listed words, not listed themselves
SHORT = {"没": "没有", "点儿": "一点儿"}
HAN = re.compile(r"[\u3400-\u9fff]")
# one line on a phone: 16 characters with punctuation, at the 20 sp of the app's examples on a 360 dp screen
LINE = 16
# a dialogue is two turns, each in quotation marks, and nothing else
DIALOGUE = re.compile(r"“[^“”]+[。？！]”“[^“”]+[。？！]”")
errors, warnings, ids, out = [], [], set(), []

def readings(word):
    return {r.replace(" ", "") for (r,) in db.execute("SELECT reading_canonical FROM entry WHERE simp=?", (word,))}

for w in yaml.safe_load(src.read_text()):
    word, err = w["word"], lambda m: errors.append(f"{w['word']}: {m}")
    rows = db.execute("SELECT id, trad, simp, reading_canonical FROM entry WHERE simp=? AND reading_canonical=?", (word, w["reading"])).fetchall()
    senses = next((x for r in rows if (x := (enc.read_body(db, r[0], zdict) or {}).get("senses"))), [])
    labels = [s.get("tags", []) for s in senses]
    senses = [s["t"] for s in senses]
    if [g["cedict"] for g in w["meanings"]] != senses: err(f"meanings are not exactly those of CC-CEDICT, in order: {senses}")
    w["level"], w["reviewed"] = level[word], reviewed["words"].get(word)
    for g, tags in zip(w["meanings"], labels): g["labels"] = tags
    for g in w["meanings"]:
        if not g["sentences"]: err(f"no sentence for: {g['cedict']}")
        if (o := g.get("syllabus")) and official[word].get(o["pos"]) != o["level"]: err(f"the syllabus does not say {o}")
        # the sentence should be readable at the level of the word, or of this use of it where the syllabus lists one
        target = o["level"] if o else w["level"]
        for s in g["sentences"]:
            toks = [t for t in s["zh"].split() if HAN.search(t)]
            pys, plain = s["py"].split(), s["zh"].replace(" ", "")
            if s["id"] in ids or s["id"] == "NEW": err(f"bad id {s['id']}")
            ids.add(s["id"])
            if word not in toks: err(f"headword is not a word of: {plain}")
            if len(toks) != len(pys): err(f"{len(toks)} words but {len(pys)} readings: {plain}"); continue
            hard = {}
            for t, p in zip(toks, pys):
                if t in s.get("names", []): continue
                lv = s.get("extra", {}).get(t, {}).get("pos")
                lv = official.get(t, {}).get(lv) if lv else level.get(SHORT.get(t, t))
                if lv is None or lv > target: hard[t] = lv
                known = readings(t)
                if known and p not in known: err(f"{t} read {p}, dictionary has {sorted(known)}: {plain}")
                if not known: warnings.append(f"{word}: {t} ({p}) has no entry to check against: {plain}")
            if len(hard) > s.get("max_hard", 2): err(f"too many hard words {hard}: {plain}")
            for t in hard.keys() - s.get("extra", {}).keys(): err(f"hard word not listed: {t} (HSK {hard[t]}), target {target}: {plain}")
            for t in s.get("extra", {}).keys() - hard.keys(): warnings.append(f"{word}: {t} (HSK {level.get(t)}) is listed but not hard at HSK {target}")
            if len(plain) > LINE: err(f"{len(plain)} characters, over one line: {plain}")
            if re.search(r"[—–\n]|[A-Za-z甲乙]：", plain): err(f"dash, line break or speaker label: {plain}")
            if "”“" in plain and not DIALOGUE.fullmatch(plain): err(f"not in the dialogue form: {plain}")
            if ("”“" in plain) != bool(re.fullmatch(r'"[^"]+" "[^"]+"', s["en"])): err(f"Chinese and English are not both dialogues: {plain}")
            if s.get("note", "").count(". ") > 2: warnings.append(f"{word}: note over three sentences: {plain}")
            for t, x in s.get("extra", {}).items(): x["level"] = hard.get(t)
            s |= {"simp": plain, "trad": s.get("trad") or s2t.convert(plain), "words": list(zip(toks, pys)), "reviewed": reviewed["sentences"].get(s["id"]) == seen(s)}
    w["keys"] = [f"{t} {s} {r}" for _, t, s, r in rows]
    out.append(w)

for m in warnings: print("note ", m)
for m in errors: print("ERROR", m)
n = sum(len(g["sentences"]) for w in out for g in w["meanings"])
print(f"{len(out)} words, {sum(len(w['meanings']) for w in out)} CC-CEDICT meanings, {n} sentences, {len(errors)} errors")
new = [s["id"] for w in out if not w["reviewed"] for g in w["meanings"] for s in g["sentences"]]
late = [s["id"] for w in out if w["reviewed"] for g in w["meanings"] for s in g["sentences"] if not s["reviewed"]]
print(f"{len(reviewed['words'])} words reviewed by the user; sentences to review: {len(new)} in new words, {len(late)} changed or added later in reviewed words")
if "--reviewed" in sys.argv:
    if errors: sys.exit("not recorded: fix the errors first")
    names = [a for a in sys.argv[sys.argv.index("--reviewed") + 1:] if not a.startswith("--")]
    if missing := set(names) - {w["word"] for w in out}: sys.exit(f"not in {src.name}: {missing}")
    for w in out:
        if w["word"] in names:
            reviewed["words"][w["word"]] = datetime.date.today().isoformat()
            reviewed["sentences"] |= {s["id"]: seen(s) for g in w["meanings"] for s in g["sentences"]}
    rev_file.write_text(json.dumps(reviewed, ensure_ascii=False, indent=1) + "\n")
    print("recorded as reviewed:", *names)
if "--next" in sys.argv:
    done, left = {w["word"] for w in out}, int(sys.argv[sys.argv.index("--next") + 1])
    for simp, ids_, pos in db.execute("SELECT simp, json_insert(also_entry_ids, '$[#]', entry_id), pos FROM hsk_row WHERE level=1 ORDER BY ord"):
        if simp in done: continue
        if not left: break
        left -= 1
        for i in reversed(json.loads(ids_)):
            r = db.execute("SELECT trad, reading_canonical FROM entry WHERE id=?", (i,)).fetchone()
            print(f"\n{simp} {r[0]} {r[1]} {pos}")
            for s in (enc.read_body(db, i, zdict) or {}).get("senses", []): print("  -", s["t"], *(f"[{x}]" for x in s.get("tags", [])))
if "--out" in sys.argv:
    Path(sys.argv[sys.argv.index("--out") + 1]).write_text(json.dumps(out, ensure_ascii=False, indent=1))
sys.exit(bool(errors))
