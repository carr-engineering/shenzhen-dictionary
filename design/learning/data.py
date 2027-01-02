"""Real content for the learning design page: words, radicals, HSK levels, stroke centre lines.
usage: python3 data.py > data.json"""
import json, re, sqlite3, sys, unicodedata
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "pipeline")); sys.path.insert(0, str(ROOT / "pipeline/packs"))
from szdict import enc
from radical_names import RADICAL_NAMES
OUT = ROOT / "pipeline/out"
ro = lambda p: sqlite3.connect(f"file:{p}?mode=ro", uri=True)
db, dec, sen = ro(OUT / "mandarin.db"), ro(OUT / "packs/decomposition.db"), ro(OUT / "packs/sentences.db")
Z = enc.body_dict(db)
MARKS = {"a": "āáǎàa", "e": "ēéěèe", "i": "īíǐìi", "o": "ōóǒòo", "u": "ūúǔùu", "ü": "ǖǘǚǜü"}
def mark(syl):
    m = re.fullmatch(r"([a-zü:]+?)(\d)", syl.lower().replace("u:", "ü").replace("v", "ü"))
    if not m: return syl
    s, t = m[1], int(m[2])
    at = next((s.index(v) for v in "ae" if v in s), None)
    if at is None: at = s.index("o") if "ou" in s else max((i for i, c in enumerate(s) if c in MARKS), default=None)
    return s if at is None else s[:at] + MARKS[s[at]][t - 1] + s[at + 1:]
ROWS = {}
for r in db.execute("select id,trad,simp,reading_canonical,freq_rank,hsk from entry where char_count<=4"):
    ROWS.setdefault(r[2], []).append(r)
    if r[1] != r[2]: ROWS.setdefault(r[1], []).append(r)
def word(w, reading=None):
    rows = ROWS.get(w, [])
    rows = [r for r in rows if not reading or r[3] == reading]
    if not rows: print("missing", w, reading, file=sys.stderr); return None
    def rank(r):
        senses = (enc.read_body(db, r[0], Z) or {}).get("senses", [])
        name = not senses or "surname" in (senses[0].get("tags") or []) or senses[0]["t"][:1].isupper() or "variant" in senses[0]["t"]
        return (0 if r[5] else 1, name, r[4])
    r = min(rows, key=rank); body = enc.read_body(db, r[0], Z)
    defs = [s["t"] for s in body["senses"] if "surname" not in (s.get("tags") or [])][:4]
    level = min((h["l"] for h in json.loads(r[5] or "[]") if not h.get("x")), default=0)
    k = r[3].replace("u:", "v").lower()
    return {"s": r[2], "t": r[1], "k": k, "p": [mark(x) for x in r[3].split()], "d": defs, "h": level}
GROUPS = {
 "nh": "你好 女孩 男孩 您好 内行 农户".split(),
 "review": "大人 中心 生气 方便 安静".split(),
 "fresh": "缘分 犹豫 靠谱".split(),
 "mine": "缘分 犹豫 靠谱 大人 中心 生气 方便 安静 习惯 附近 热闹 舒服".split(),
 "travel": "火车 地铁 机场 护照 酒店 行李".split(),
 "food": "菜单 米饭 辣 买单 服务员 筷子".split(),
 "popular": "谢谢 电脑 时间 喜欢".split(),
 "options": "大家 大夫 工人 中间 点心 小心 天气 空气 生日 方面 方向 不便 安全 干净 平静 运气 福气 份 犹如 预习 可靠 谱子 依靠 火车 朋友".split(),
 "talk": "老师 自己 知道 四十 十四 这些 中文 总是 出租车 吃饭 早饭 上海 三十 电视 学习 起床 明天 名字 水果 可以 哪里 今天 高兴 朋友 牛奶 漂亮 女儿 绿色 去年 多少 车站 北京 请问 地址 深圳 南山 师傅 右边 停车 这里 谢谢".split(),
 "one": "水 火 车 天 气 大 太 犬 人 入 木 本 山 女 好 心 林 休 请 情 清 晴 买 卖 汤 糖 山 三 四 是 十 星 新 船 床 睡 税 河 湖 海 洗".split(),
}
words = {}
for g in GROUPS.values():
    for w in g:
        if w not in words:
            x = word(w)
            if x: words[w] = x
hsk = {}
for level in range(1, 8):
    rows = db.execute("select simp, entry_id from hsk_row where level=? order by ord", (level,)).fetchall()
    hsk[level] = {"n": len(rows), "w": [r[0] for r in rows[:: max(1, len(rows) // 90)]][:90]}
    if level <= 3:
        lst, seen = [], set()
        for simp, eid in rows:
            r = db.execute("select simp,trad,reading_canonical from entry where id=?", (eid,)).fetchone()
            first = r[2][0]
            if sum(1 for x in lst if x[1] == first) < 3 and simp not in seen:
                seen.add(simp); lst.append((simp, first)); words.setdefault(simp, word(r[0], r[2]))
        hsk[level]["cards"] = [x[0] for x in lst][:34]
# ---- radicals ----
level_of = dict(db.execute("select ch, level from hsk_char"))
for w in ("女孩", "男孩"): words[w]["h"] = 2
def info(ch):
    r = dec.execute("select strokes, parts from decomp where ch=?", (ch,)).fetchone()
    return r or (None, None)
alias = {}
for form, n in dec.execute("select form, number from radical_alias"): alias.setdefault(n, []).append(form)
SHOW = {9: "亻", 18: "刂", 61: "忄", 64: "扌", 85: "氵", 86: "灬", 94: "犭", 96: "王", 113: "礻", 120: "纟", 130: "月", 140: "艹", 145: "衤", 149: "讠", 162: "辶", 163: "阝", 167: "钅", 170: "阝", 184: "饣", 118: "⺮", 109: "", 147: "见", 154: "贝", 159: "车", 168: "长", 169: "门", 178: "韦", 181: "页", 182: "风", 183: "飞", 187: "马", 195: "鱼", 196: "鸟", 199: "麦", 205: "黾", 210: "齐", 211: "齿", 212: "龙", 213: "龟", 122: "罒", 87: "爫", 26: "㔾", 42: "", 93: "牜", 104: "", 157: "⻊"}
reading_of = {}
for simp, k in db.execute("select simp, reading_canonical from entry where char_count=1 order by freq_rank"): reading_of.setdefault(simp, []).append(k)
def pinyin(ch):
    w = word(ch) if ch in ROWS else None
    return w and w["k"]
NAME = {"丶": "zhu3", "丨": "gun3", "丿": "pie3", "亅": "jue2", "亠": "tou2", "冂": "jiong1", "冖": "mi4", "冫": "bing1", "凵": "kan3", "勹": "bao1", "匚": "fang1", "匸": "xi4", "卩": "jie2", "厶": "si1", "囗": "wei2", "夂": "zhi3", "夊": "sui1", "宀": "mian2", "尢": "wang1", "屮": "che4", "巛": "chuan1", "幺": "yao1", "广": "guang3", "廴": "yin3", "廾": "gong3", "弋": "yi4", "彐": "ji4", "彡": "shan1", "彳": "chi4", "攴": "pu1", "无": "wu2", "殳": "shu1", "爻": "yao2", "爿": "pan2", "疋": "pi3", "疒": "chuang2", "癶": "bo1", "禸": "rou2", "网": "wang3", "聿": "yu4", "艸": "cao3", "虍": "hu1", "襾": "ya4", "豸": "zhi4", "辵": "chuo4", "釆": "bian4", "隶": "li4", "隹": "zhui1", "髟": "biao1", "鬥": "dou4", "鬯": "chang4", "鬲": "li4", "黹": "zhi3", "黽": "min3", "龠": "yue4", "癶": "bo1", "毋": "wu2", "石": "shi2", "舌": "she2", "血": "xue4", "子": "zi3", "行": "xing2", "糸": "si1", "艮": "gen4", "玄": "xuan2"}
radicals = []
SIMP = dict(db.execute("select trad, simp from entry where char_count=1 and trad<>simp"))
for n, chars in dec.execute("select number, chars from radical_index order by number"):
    base = chr(0x2F00 + n - 1); base = unicodedata.normalize("NFKC", base)
    form = SHOW.get(n, "")
    k = NAME.get(base) or pinyin(base) or pinyin(SIMP.get(base, base))
    rs = info(form or base)[0] or info(base)[0]
    common = []
    for ch in chars:
        if ch in level_of:
            total = info(ch)[0]; w = word(ch)
            if not total: continue
            common.append((ch, w["k"] if w else "", total, level_of[ch], (w["d"][0] if w and w["d"] else "")[:26]))
    forms = [f for f in alias.get(n, []) if len(f) == 1 and 0x4E00 <= ord(f) < 0xA000 and f not in (base, form)][:2]
    lit = db.execute  # full count: characters that have an entry of their own
    allc = [c for c in chars if c in reading_of]
    radicals.append({"n": n, "b": base, "f": form, "k": k, "p": mark(k) if k else "", "m": RADICAL_NAMES[n - 1], "st": info(base)[0] or rs, "fs": info(form)[0] if form else None, "o": forms, "c": common, "all": len(allc)})
# ---- stroke centre lines ----
want = set("".join(GROUPS["review"] + GROUPS["fresh"] + GROUPS["options"] + GROUPS["one"] + ["服务员买单米饭地铁汗河江汽"]))
strokes = {}
import gzip
SOURCE = json.load(gzip.open(ROOT.parent / "shenzhen_hanzi_animator_kmp/strokes/fixtures/source-data.json.gz"))
for ch in sorted(want):
    if ch in SOURCE: strokes[ch] = SOURCE[ch]["medians"]
print("no strokes:", want - set(strokes), file=sys.stderr)
print("no pinyin radicals:", [r["b"] for r in radicals if not r["k"]], file=sys.stderr)
examples = {}
for w in GROUPS["review"] + GROUPS["fresh"] + ["习惯", "附近", "舒服", "火车", "天气"] + GROUPS["travel"] + GROUPS["food"] + ["你好"]:
    rows = [r for r in sen.execute("select zh,en from sentence where zh like ? order by length(zh)", (f"%{w}%",)).fetchall() if 6 <= len(r[0]) <= 14][:6]
    examples[w] = rows
json.dump({"words": words, "groups": GROUPS, "hsk": hsk, "radicals": radicals, "strokes": strokes, "examples": examples}, sys.stdout, ensure_ascii=False, separators=(",", ":"))
