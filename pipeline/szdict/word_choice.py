"""The word-choice model in the language-model companion (DATA-157, TXT-027): a small network that picks among the
entries of a written form from its sentence. The model (`word_choice/model/c.bin`) knows entries by name (`得 dei3`);
this module works out, for the dataset at hand, which written forms have a choice and which entries each answer
stands for. How the model was made: `pipeline/word_choice/`.

`table.forms`: written form -> choices, today's choice first: [row in the model, flags, entry to show in Simplified text,
entry to show otherwise, [every entry of the choice]]; flags 1 = today's choice, 2 = written like a Traditional text.
"""
from __future__ import annotations

import hashlib
import json
import sqlite3
import struct
from dataclasses import dataclass
from pathlib import Path

MODEL = Path(__file__).resolve().parents[1] / "word_choice" / "model" / "c.bin"
TEMPERATURE = 1.3  # fitted on held-out rows with corrected labels: between 1.15 (ordinary sentences) and 1.5 (hard ones)
DDL = "CREATE TABLE word_choice(name TEXT PRIMARY KEY, data BLOB NOT NULL) WITHOUT ROWID"

# The lists below belong to the model: they are what its training rows were made with (word_choice/labels/options.py).
# Other readings of these forms practically never occur in running text.
TRIVIAL = frozenset((
    "的 了 瞭 吗 嗎 这 這 把 个 個 箇 吧 呢 会 會 大 上 六 猫 貓 草 泥 雨 子 头 頭 边 邊 打 可 么 麼 麽 听 聽 "
    "写 寫 若 无 無 呀 啊 啦 哪 要 说 說 比 远 遠 女 洗 色 句 见 見 南 红 紅 绿 綠 万 萬 车 車 离 離 鸟 鳥 汤 "
    "湯 过 過 起来 起來 出来 出來 过来 過來 过去 過去 女人 媳妇 媳婦 告诉 告訴 不是 工夫 精神 板 作 提 通 同 摸 压 壓 "
    "胖 追 刷 拉 伯 洞 乘 给 給 跑 与 與 那 几 幾 甚 并 並 不了 读 讀 故事 自然 实在 實在 对 對 我 你 他 她 它 们 "
    "們 一 不 有 人 来 來 去 在 是 就 和 没 沒 说 別 别 于 於 王 向 十 阿 合 克 法 语 語 侯 褚 照 望 食 考 朱 "
    "端 志 升 沙 侧 側 厂 广 属 屬 花 岁 化 华 華 番 年 才 出 回 那里 哪里 苏 局 杯 托 勒 俊 圣 佛 球 娜 沈 陆 "
    "陸 耶 冯 馮 哈 游 骑 騎 磕 匹 期 底 帖 歪 暗 蓼 乙 炮 逼 腿 末 幢 尾 菲 档 药 呆 枪 趟 什 剌 俞 町 衣 贾 "
    "賈 页 頁 盖 蓋 覃 足 居 念 脚 腳 肖 雀 琴 缯 峇 佩 铣 罪 旗 垛 雕 渠 奄 叩 蠢 炔 拾 弟 裨 贲 帘 勤 麻 耙 "
    "操 尺 致 唯 术 腊 臘 仿佛 雇佣 妻 度 查 令 石 约 約 夫 任 省 區 区 儿 兒 親 亲 樂 乐 監 监 論 论 橫 横 娘 "
).split())
SOME = frozenset("了没和要给度任")               # ... except these, which the model was taught
# These written forms keep apart words that sound the same but mean different things.
SAME_SOUND = frozenset((
    "后 里 面 台 发 周 制 余 云 谷 表 钟 征 复 松 冬 舍 干 系 扎 划 胡 叶 丰 咸 曲 卷 折 蒙 获 注 准 范 姜 尽 "
    "喂 斗 冲 团 御 欲 采 占 布 郁 杆 并 几 只 当 纤 签 辟 吁 下面 下麵 "
).split())
# The neutral tone is ignored, except where it separates two words.
NEUTRAL_PAIRS = frozenset((
    "东西 東西 妻子 孙子 孫子 大意 人家 地方 多少 兄弟 地道 对头 對頭 不是 买卖 買賣 大爷 大爺 下水 实在 實在 自然 精神 "
    "是非 "
).split())
# Archaic entries that would only confuse the question.
DROP = frozenset({("秖", "zhi1"), ("瞭", "liao4")})
# One word under two entries: counted as the same choice.
SAME = {"捲 juan3": "卷 juan3", "餵 wei4": "喂 wei4", "採 cai3": "采 cai3"}
ALIAS = {"著": "着", "裏": "里", "裡": "里", "隻": "只", "祇": "只", "衹": "只"}


@dataclass(slots=True)
class Entry:
    id: int
    trad: str
    simp: str
    canon: str
    flags: int
    rank: int
    body: dict

    proper = property(lambda e: e.flags & 1)
    segmentable = property(lambda e: e.flags >> 1 & 1)
    unihan = property(lambda e: e.flags >> 2 & 1)
    reading_rank = property(lambda e: e.flags >> 4 & 15)


def _neutral_same(a: tuple, b: tuple) -> bool:
    return len(a) == len(b) and all(x == y or (x[:-1] == y[:-1] and "5" in (x[-1], y[-1])) for x, y in zip(a, b))


class Choices:
    def __init__(self, entries: list[Entry], headwords: list[tuple[str, int, int]]):
        self.entries = {e.id: e for e in entries}
        self.head: dict[str, list[tuple[int, int]]] = {}
        for key, i, kind in headwords:
            self.head.setdefault(key, []).append((i, kind))
        simple: dict[str, str] = {}
        for e in sorted(entries, key=lambda e: (e.unihan, e.proper, e.reading_rank, e.rank)):
            if len(e.trad) == 1 == len(e.simp):
                simple.setdefault(e.trad, e.simp)
        simple.update(ALIAS)
        self.simple = simple
        known = lambda c: [self.entries[i] for i, _ in self.head.get(c, ()) if not self.entries[i].unihan]
        self.trad_only = {t for t, s in simple.items() if t != s and not any(e.simp == t for e in known(t))}
        self.simp_only = {e.simp for e in entries if len(e.simp) == 1 and e.simp != e.trad
                          and not any(x.trad == e.simp for x in known(e.simp))}

    def _simplified(self, text: str) -> str:
        return "".join(self.simple.get(c, c) for c in text)

    def _app_key(self, i: int, kind: int) -> tuple:
        """The app's order of the entries of one written form (Segmenter.headComparator)."""
        e = self.entries[i]
        return (not e.segmentable, kind != 0, e.unihan, e.reading_rank, e.proper, e.rank, e.id)

    def _target(self, e: Entry) -> Entry:
        r = e.body.get("redirect") or {}
        return self.entries.get(r.get("target"), e) if r.get("kind") == "variant" else e

    @staticmethod
    def _gloss(e: Entry) -> str:
        """What the entry says it means; blank for a mere 'see X'. 'Dialectal equivalent of 怎么' (咋) is a meaning,
        though the dataset keeps it as a pointer without senses."""
        senses = [s["t"] for s in e.body.get("senses") or []]
        r = e.body.get("redirect") or {}
        return "; ".join(senses) or (r.get("text", "") if r.get("kind") == "same" else "")

    def _options(self, form: str) -> list[list]:
        es = [self.entries[i] for i in sorted({i for i, _ in self.head.get(form, ())})]
        es = [e for e in es if not e.unihan and (len(form) == 1 or e.segmentable)]
        es.sort(key=lambda e: (e.proper, e.reading_rank, e.rank, e.id))
        groups: list[list] = []     # [reading, target's Traditional form, entry ids]
        for e in es:
            t = self._target(e)
            gloss = self._gloss(t)
            if (t.trad, t.canon) in DROP or not gloss:
                continue
            r = tuple(e.canon.lower().split())
            if e.proper:            # a surname read like the common word
                same = next((g for g in groups if _neutral_same(r, g[0])), None)
                if same:
                    same[2].append(e.id)
                    continue
            for g in groups:
                same_word = g[1] == t.trad or t.id in g[2] or form not in SAME_SOUND or gloss.startswith(("variant of", "(variant of"))
                if same_word and (r == g[0] or (form not in NEUTRAL_PAIRS and form not in "得地着著了" and _neutral_same(r, g[0]))):
                    g[2].append(e.id)
                    break
            else:
                groups.append([r, t.trad, [e.id]])
        return groups

    def _name(self, i: int) -> str:
        t = self._target(self.entries[i])
        k = f"{t.trad} {t.canon}"
        return SAME.get(k, k)

    def _shown(self, ids: list[int], form: str, simplified: bool) -> int:
        """The entry shown for a choice: the one written like a Traditional text, then the app's order."""
        def key(i: int) -> tuple:
            e = self.entries[i]
            return (not simplified and e.trad != form, *self._app_key(i, 0 if form in (e.simp, e.trad) else 1))
        return min(ids, key=key)

    def of(self, form: str) -> list[tuple[str, int, int, int, list[int]]]:
        """[(name, flags, entry in Simplified text, entry otherwise, entries)]; empty where there is nothing to choose."""
        hits = self.head.get(form, ())
        if not hits or len(form) > 1 and not any(self.entries[i].segmentable for i, _ in hits):
            return []
        if form in TRIVIAL and self._simplified(form) not in SOME:
            return []
        app = min(hits, key=lambda h: self._app_key(*h))[0]
        groups = [(min(self._target(self.entries[i]).id for i in g[2]), g[2]) for g in self._options(form)]
        if len(groups) < 2:
            return []
        groups.sort(key=lambda g: app not in g[1])
        return [(self._name(first), (1 if n == 0 else 0) | (2 if any(self.entries[i].trad == form for i in ids) else 0),
                 self._shown(ids, form, True), self._shown(ids, form, False), sorted(ids)) for n, (first, ids) in enumerate(groups)]


def table(entries: list[Entry], headwords: list[tuple[str, int, int]], model: Path = MODEL) -> tuple[dict, dict]:
    """(the table, what it says about itself)."""
    raw = model.read_bytes()
    size, = struct.unpack("<I", raw[4:8])
    header = json.loads(raw[8:8 + size])
    rows = {k: i for i, k in enumerate(header["keys"])}
    chars = set(header["chars"])
    c = Choices(entries, headwords)
    forms, unknown = {}, []
    for form in sorted(c.head):
        found = c.of(form) if form else []
        # An answer the model has no row for (-1) is never chosen; with fewer than two known ones nothing is asked.
        unknown += [f"{form}: {name}" for name, *_ in found if name not in rows]
        if sum(name in rows for name, *_ in found) > 1:
            forms[form] = [[rows.get(name, -1), *rest] for name, *rest in found]
    alias = "".join(t + s for t, s in sorted(c.simple.items()) if t != s and (s in chars or t in chars))
    out = {"format": 1, "model_sha256": hashlib.sha256(raw).hexdigest(), "temperature": TEMPERATURE, "alias": alias,
           "trad": "".join(sorted(c.trad_only)), "simp": "".join(sorted(c.simp_only)), "forms": forms}
    return out, {"forms": len(forms), "choices": sum(map(len, forms.values())), "unknown_to_the_model": unknown}


def add_to(path: Path, entries: list[Entry], headwords: list[tuple[str, int, int]]) -> dict:
    """Writes the model and its table into the companion at [path]."""
    t, info = table(entries, headwords)
    con = sqlite3.connect(path)
    con.execute("DROP TABLE IF EXISTS word_choice")
    con.execute(DDL)
    con.executemany("INSERT INTO word_choice VALUES(?,?)", [
        ("forms", json.dumps(t, ensure_ascii=False, separators=(",", ":")).encode()), ("model", MODEL.read_bytes())])
    con.commit()
    con.execute("VACUUM")
    con.close()
    return info


def from_dataset(ds) -> tuple[list[Entry], list[tuple[str, int, int]]]:
    from .core import entry_body, flags_of, headword_rows
    return ([Entry(e["id"], e["trad"], e["simp"], e["canonical"], flags_of(e), e["freq_rank"], entry_body(e)) for e in ds.entries],
            headword_rows(ds))


def from_file(path: Path) -> tuple[list[Entry], list[tuple[str, int, int]]]:
    from .enc import iter_bodies
    con = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    try:
        bodies = dict(iter_bodies(con))
        return ([Entry(*r, bodies[r[0]]) for r in con.execute("SELECT id, trad, simp, reading_canonical, flags, freq_rank FROM entry")],
                con.execute("SELECT key, entry_id, kind FROM headword").fetchall())
    finally:
        con.close()
