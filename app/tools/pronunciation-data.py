#!/usr/bin/env python3
"""Packs design/pronunciation into the one file the app reads: composeApp/src/commonMain/composeResources/files/pronunciation.json.

usage: ALL_WORDS=1 node design/pronunciation/curves.mjs     (once: makes curves-all.json, the native pitch of every recorded word)
       node design/pronunciation/pack-mouth.mjs | uv run --no-project --with opencc-python-reimplemented app/tools/pronunciation-data.py

The mouth positions come from mouth.mjs on standard input. Characters and words were made by syllables.py and words.py;
the corrections below are those a look at every row asked for."""
import json, re, sys
from collections import Counter
from pathlib import Path
import opencc

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "design/pronunciation"
OUT = ROOT / "app/composeApp/src/commonMain/composeResources/files/pronunciation.json"
load = lambda n: json.loads((SRC / n).read_text())
to_tw = opencc.OpenCC("s2tw").convert

# The traditional form a reader expects, and its meaning, where the dictionary's first entry is a rare variant.
FORMS = {
    "坝": ("壩", "dam"), "逼": ("逼", None), "布": ("布", "cloth"), "铲": ("鏟", "to shovel"), "期": ("期", None), "考": ("考", "to test"), "雇": ("雇", None),
    "局": ("局", "office, bureau"), "慨": ("慨", None), "迫": ("迫", "to force"), "球": ("球", "ball"), "襁": ("襁", "cloth to carry a baby"), "照": ("照", None),
    "榨": ("榨", None), "闸": ("閘", "gate, brake"), "药": ("藥", "medicine"), "馈": ("饋", "to give a present"), "拟": ("擬", "to plan, to draft"), "蠢": ("蠢", None),
    "蒙": ("蒙", "to cover"), "纂": ("纂", None), "麻": ("麻", "hemp; numb"), "苏": ("蘇", "to revive"), "当": ("當", "to be, to act as"), "叁": ("參", None),
    "灶": ("灶", None), "哗": ("嘩", None), "朴": ("朴", "a surname"), "后": ("後", "behind, after"), "云": ("雲", "cloud"), "里": ("裡", "inside"), "丑": ("醜", "ugly"),
    "干": ("乾", "dry"), "台": ("臺", "platform, stage"), "愿": ("願", "to wish"), "系": ("系", "department; system"), "准": ("準", "accurate; to allow"), "于": ("於", "in, at"),
    "佣": ("佣", None), "钟": ("鐘", "clock, bell"),
}
# Better examples than the ones the ranking found, and characters nobody needs to meet here: rude ones and parts of characters.
EXAMPLES = {"me5": [["么", "麼", "as in 什么"]], "fa4": [["发", "髮", "hair"]], "shui2": [["谁", "誰", "who"]], "mei2": [["没", "沒", "not have"], ["煤", "煤", "coal"]]}
LEFT_OUT = set("屄肏屌婊冂疒犭氵艹丿")
common = lambda s: all("\u4e00" <= c <= "\u9fff" or c == "〇" for c in s)


def characters():
    out = {}
    for key, rows in load("syllables.json").items():
        kept = []
        for simp, trad, meaning, _ in rows:
            if simp in LEFT_OUT or not (common(simp) and common(trad)):
                continue
            form = FORMS.get(simp)
            if form and not (simp == "台" and key == "tai1"):
                trad, meaning = form[0], form[1] or meaning
            kept.append([simp, trad, meaning])
        out[key] = EXAMPLES.get(key, kept)
    return out


def words():
    out = {}
    for key, rows in load("words.json").items():
        out[key] = [[s, to_tw(s) if s != t else t, p, i, m, int(rec), h] for s, t, p, i, m, rec, h in rows if common(s) and common(t) and "r5" not in p]  # 儿 is part of the syllable before it
    return out


def texts():
    en, zh = load("sounds.json"), load("sounds.zh.json")
    mixups = {k: v for keys, v in zh["mixups"].items() for k in keys.split()}
    for part in ("initials", "finals", "tones", "tone_tips"):
        assert en[part].keys() == zh[part].keys(), (part, en[part].keys() ^ zh[part].keys())
    assert en["mixups"].keys() == mixups.keys(), en["mixups"].keys() ^ mixups.keys()
    assert {k for k, v in en["finals"].items() if "trap" in v} == zh["traps"].keys()
    english = {
        "like": {k: v["like"] for part in ("initials", "finals") for k, v in en[part].items()},
        "how": {k: v["how"] for part in ("initials", "finals") for k, v in en[part].items()},
        "trap": {k: v["trap"] for k, v in en["finals"].items() if "trap" in v},
        "writtenU": en["written_u"],
        "tones": [[v["name"], v["how"], v["like"]] for v in en["tones"].values()],
        "toneTips": en["tone_tips"], "mixups": en["mixups"],
    }
    hans = {
        "like": {}, "how": {**zh["initials"], **zh["finals"]}, "trap": zh["traps"], "writtenU": zh["written_u"],
        "tones": [[n, h, ""] for n, h in zh["tones"].values()], "toneTips": zh["tone_tips"], "mixups": mixups,
    }
    convert = lambda v: to_tw(v) if isinstance(v, str) else [convert(x) for x in v] if isinstance(v, list) else {k: convert(x) for k, x in v.items()}
    return {"en": english, "zh-Hans": hans, "zh-Hant": convert(hans)}


def speech():
    rules = load("speech.json")
    return {**{k: rules[k] for k in ("either", "doubled", "ordinal")}, "light": sorted({x for w in rules["light"] for x in (w, to_tw(w))}), "full": full()}


# Little words that are always light.
ALWAYS_LIGHT = set("的了着著吗嗎呢吧们們么麼子得地")


def full():
    """The tone a syllable has when it is not light, for every character that CC-CEDICT writes with a neutral tone in some word:
    the you3 of 朋友 peng2 you5. Such a word may be said either way."""
    light, tones = set(), {}
    for row in (ROOT / "refs/cedict_ts.u8").read_text().splitlines():
        m = re.match(r"(\S+) (\S+) \[([^\]]+)\]", row)
        if not m or row.startswith("#"):
            continue
        syllables = m[3].lower().replace("u:", "v").split()
        for form in {m[1], m[2]}:
            if len(form) != len(syllables):
                continue
            for c, s in zip(form, syllables):
                if re.fullmatch(r"[a-z]+5", s) and len(form) > 1 and c not in ALWAYS_LIGHT:
                    light.add(c + s[:-1])
                elif re.fullmatch(r"[a-z]+[1-4]", s):
                    tones.setdefault(c + s[:-1], Counter())[int(s[-1])] += 1
    return {k: tones[k].most_common(1)[0][0] for k in sorted(light) if k in tones}


# A level of the pitch, 0.4 to 5.6, as one character.
LEVELS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
packed = lambda levels: "".join(LEVELS[max(0, min(63, round((v - .4) / 5.2 * 63)))] for v in levels)


def line(runs, a=-1e9, b=1e9):
    """The pitch between two times as (from, to, 16 levels). Holes, where the voice creaks, are drawn through."""
    p = [(r[0] + i * 20, v) for r in runs for i, v in enumerate(r[1:]) if a <= r[0] + i * 20 <= b]
    if len(p) < 2:
        return None
    first, last, out, k = p[0][0], p[-1][0], [], 1
    for i in range(16):
        t = first + (last - first) * i / 15
        while k < len(p) - 1 and p[k][0] < t:
            k += 1
        (u, x), (v, y) = p[k - 1], p[k]
        out.append(x + (y - x) * (t - u) / (v - u))
    return first, last, out


def sound(key, v):
    """False where the pitch was lost on the way: a 4th tone that does not fall, a 2nd that does not rise, a 3rd that stays high. The
    same test as `sound` in pack-curves.mjs; for a syllable said alone only, since in a word a tone may stay flatter."""
    tone = key[-1]
    return v[0] - v[-1] > 1.2 if tone == "4" else max(v) - min(v) > .8 and v[-1] > v[4] if tone == "2" else min(v) < 2.5 if tone == "3" else True


def curves(clips):
    """`qi1`: "from,to,levels". A word: "from,to,levels" of each syllable, where from and to are the syllable's own; levels may be empty."""
    one = load("curves.json")
    all_words = load("curves-all.json") if (ROOT / "design/pronunciation/curves-all.json").exists() else one
    syllables = {k: line(r) for k, r in one["syllables"].items() if k in clips}
    syllables = {k: (v[0], v[1], packed(v[2]) if sound(k, v[2]) else "") for k, v in syllables.items() if v}
    print(sum(not v[2] for v in syllables.values()), "recordings without a line of their own")
    words = {}
    for key, w in all_words["words"].items():
        words[key] = ";".join(f"{a},{b},{packed((line(w['runs'], a, b) or ('', '', ''))[2])}" for a, b in w["at"])
    typical = all_words["typical"]
    return {
        "syllables": {k: ",".join(map(str, v)) for k, v in syllables.items()},
        "tones": {k: packed(v) for k, v in one["typical"].items() if " " not in k},
        "bands": {k: [packed(x) for x in v] for k, v in one["spread"].items() if " " not in k},
        "pairs": {k: [packed(x) for x in v] for k, v in typical.items() if " " in k and all(v)},
        "words": words,
    }


mouth = json.load(sys.stdin)
# r5 and q5 are pieces of a syllable, gue2 is none.
clips = {k: [v[0], v[1], -1 if v[2] is None else v[2], v[3]] for k, v in load("timings.json").items() if k not in ("q5", "r5", "gue2")}
chars = characters()
data = {**mouth, "clips": clips, "characters": {k: v for k, v in chars.items() if v and k in clips}, "words": {k: v for k, v in words().items() if v and k in clips}, "texts": texts(), "speech": speech(), "curves": curves(clips),
        "sentences": [[t, to_tw(t), en] for t, en in load("sentences.json")["sentences"]]}
OUT.parent.mkdir(parents=True, exist_ok=True)
OUT.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")) + "\n")
print(OUT.stat().st_size, "bytes;", len(clips), "clips,", len(data["characters"]), "with a character,", len(data["words"]), "with a word,", len(data["curves"]["words"]), "words with a pitch")
