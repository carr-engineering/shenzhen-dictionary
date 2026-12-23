"""The words of a lesson's example sentences (contract/SCHEMA.md "packs/grammar.db", PIPE-083).

A sentence comes with its Pinyin, written in words: `Tā cónglái dōu zhèyàng` for 他从来都这样. The Pinyin is
aligned with the characters, one syllable each, and says where a word starts and ends and which reading it
has; with both, a word names one dictionary entry. A few sources write every syllable apart
(`Nǐ men shì zěn me`): there the most likely dictionary words with that reading are taken.
"""
from __future__ import annotations

import math
import re
import unicodedata
from collections import defaultdict
from functools import lru_cache

_TONES = {"\u0304": 1, "\u0301": 2, "\u030c": 3, "\u0306": 3, "\u0300": 4}
NEUTRAL = 5
# 一 and 不 change their tone with the next syllable; dictionaries write the base tone, sentences either.
_SANDHI = {"一", "不"}
_ANY_TONE_COST = 5
# A capital says "name" (王 Wáng, wáng), but the first word of a sentence always has one. There a common
# surname before a title or another capital is a name; any other word is the ordinary one.
_SURNAMES = set("王李张刘陈杨赵黄周吴徐孙胡朱高林何郭马罗梁宋郑谢韩唐冯于董萧程曹袁邓许傅沈曾彭吕苏卢蒋蔡贾丁魏薛叶阎余潘杜戴夏钟汪田任姜范方石姚谭廖邹熊金陆郝孔白崔康毛邱秦江史顾侯邵孟龙万段雷钱汤尹黎易常武乔贺赖龚文")
_TITLES = ("先生", "女士", "小姐", "太太", "老师", "医生", "大夫", "经理", "教授", "老板", "师傅", "律师", "主任", "校长",
           "阿姨", "叔叔", "总", "同学", "警官", "护士", "秘书", "导演", "博士", "工", "奶奶", "爷爷", "哥", "姐")


def is_hanzi(ch: str) -> bool:
    return "\u4e00" <= ch <= "\u9fff" or "\u3400" <= ch <= "\u4dbf" or ch == "〇" or ord(ch) >= 0x20000


def plain_syllable(marked: str) -> tuple[str, int]:
    """`Cóng` → (`cong`, 2); no mark is the neutral tone."""
    tone, out = NEUTRAL, []
    for ch in unicodedata.normalize("NFD", marked.lower()):
        if ch in _TONES:
            tone = _TONES[ch]
        elif ch == "\u0308" and out and out[-1] == "u":
            out[-1] = "ü"
        elif not unicodedata.combining(ch):
            out.append(ch)
    return "".join(out), tone


def _syllables(cased: str) -> list[tuple[str, int]]:
    out = []
    for tok in cased.split():
        m = re.fullmatch(r"(\D+)([1-5])", tok)
        out.append((m.group(1).lower().replace("u:", "ü"), int(m.group(2))) if m else (tok.lower(), 0))
    return out


class Sentences:
    """Finds the words of sentences among `entries`: (traditional, simplified, cased reading, natural key).
    `counts`: how often a word occurs, for sentences whose Pinyin does not show the words."""

    def __init__(self, entries, inventory: frozenset[str], counts: dict[str, int]):
        total = sum(counts.values()) or 1
        self.cost = {w: math.log(total / n) for w, n in counts.items() if n > 0}
        self.rare = math.log(total) + 2
        self.by_form = defaultdict(list)
        self.char_syllables = defaultdict(set)
        self.inventory = inventory
        for trad, simp, cased, key in entries:
            syllables = _syllables(cased)
            if len(syllables) != len(simp) or not any(map(is_hanzi, simp)):
                continue
            self.by_form[simp].append((trad, syllables, cased, key))
            for ch, (base, _) in zip(simp, syllables):
                self.char_syllables[ch].add(base)
        self.longest = max(map(len, self.by_form), default=1)

    # -------------------------------------------------------------------- the Pinyin of each character

    def align(self, text: str, pinyin: str) -> list[tuple[str, int, int, bool] | None] | None:
        """Per character (syllable, tone, group, capital), None for other characters; a group is a run of
        Pinyin without a space. None when the Pinyin does not fit the characters."""
        letters: list[str] = []
        group: list[int] = []
        n = 0
        for part in re.split(r"[^\w\u0300-\u036f'’\-]+", unicodedata.normalize("NFC", pinyin)):
            part = re.sub(r"['’\-_]", "", part)
            if part:
                letters += part
                group += [n] * len(part)
                n += 1
        total = len(letters)

        @lru_cache(maxsize=None)
        def best(i: int, at: int):
            if i == len(text):
                return (0, ()) if at == total else None
            ch = text[i]
            options = []

            def take(length: int, cost: int, value) -> None:
                rest = best(i + 1, at + length)
                if rest is not None:
                    options.append((cost + rest[0], (value,) + rest[1]))

            if is_hanzi(ch):
                for length in range(1, 7):
                    if at + length > total or group[at + length - 1] != group[at]:
                        break
                    raw = "".join(letters[at:at + length])
                    base, tone = plain_syllable(raw)
                    if base in self.char_syllables[ch] or base == "r" and ch == "儿":
                        take(length, 0, (base, tone, group[at], raw[0].isupper()))
                    elif base in self.inventory:
                        take(length, 3, (base, tone, group[at], raw[0].isupper()))
            else:
                if at < total and letters[at].lower() == ch.lower():
                    take(1, 0, None)
                take(0, 1 if ch.isalnum() else 0, None)      # `B：` before what B says
                if ch.isdigit():      # `24` read as èrshí-sì: any number of syllables
                    for length in range(1, 7):
                        if at + length > total or group[at + length - 1] != group[at]:
                            break
                        if plain_syllable("".join(letters[at:at + length]))[0] in self.inventory:
                            rest = best(i, at + length)
                            if rest is not None:
                                options.append((rest[0] + 1, rest[1]))
            return min(options, key=lambda o: o[0], default=None)

        found = best(0, 0)
        return list(found[1]) if found else None

    # -------------------------------------------------------------------- the entry of a word

    def entry(self, simp: str, trad: str, reading, name: bool | None = None) -> str | None:
        """The key of the entry written and read like this. A neutral tone on either side fits any tone;
        a word with one entry only is found whatever its tones. `name`: whether it is one, by default
        what its capital says."""
        name = reading[0][3] if name is None else name
        scored = []
        for e_trad, syllables, cased, key in self.by_form.get(simp, ()):
            cost = 0
            for ch, (base, tone), (want, want_tone, _g, _c) in zip(simp, syllables, reading):
                if base != want and not (want == "r" and base in ("er", "r")):
                    cost = None
                    break
                if tone != want_tone and ch not in _SANDHI:
                    cost += 1 if NEUTRAL in (tone, want_tone) else _ANY_TONE_COST
            if cost is not None:
                scored.append((e_trad != trad, cost, cased[0].isupper() != name, key))
        if not scored:
            return None
        if len(scored) > 1:
            scored = [s for s in scored if s[1] < _ANY_TONE_COST] or scored
            scored.sort()
        return scored[0][-1]

    # -------------------------------------------------------------------- the words of a sentence

    def words(self, simp: str, trad: str, pinyin: str) -> list[tuple[int, int, str | None]] | None:
        """(start, length, key) of every word, key None for one without an entry."""
        if len(simp) != len(trad):
            return None
        read = self.align(simp, pinyin)
        if read is None:
            return None
        groups: list[list[int]] = []
        for i, r in enumerate(read):
            if r is None:
                continue
            if groups and groups[-1][-1] == i - 1 and read[i - 1][2] == r[2]:
                groups[-1].append(i)
            else:
                groups.append([i])
        spans = [(g[0], len(g)) for g in groups]
        if len(spans) > 1 and all(n == 1 for _, n in spans):
            spans = self._join(simp, trad, read, spans)
        out, first = [], True
        for (at, n), (last_at, last_n) in zip(spans, [(0, 0), *spans]):
            name = None
            if last_n > 1 and last_at + last_n == at and read[last_at][3]:
                name = False      # 北京 Dàxué, 南京 Lù: the common word inside a longer name
            if first or re.search(r"[。？！：“…?!:]", simp[max(0, at - 2):at]):
                after = simp[at + n:]
                name = simp[at:at + n] in _SURNAMES and (
                    after.startswith(_TITLES) or bool(after) and (read[at + n] or (0, 0, 0, False))[3])
            first = False
            out.append((at, n, self.entry(simp[at:at + n], trad[at:at + n], read[at:at + n], name)))
        return out

    def _join(self, simp, trad, read, spans):
        """Single syllables → the likeliest words that the dictionary has with this reading."""
        out, i = [], 0
        runs = []
        for at, _ in spans:
            if runs and runs[-1][-1] == at - 1:
                runs[-1].append(at)
            else:
                runs.append([at])
        for run in runs:
            start, end = run[0], run[-1] + 1
            best = {end: (0.0, ())}
            for i in range(end - 1, start - 1, -1):
                options = []
                for j in range(i + 1, min(end, i + self.longest) + 1):
                    if j - i == 1 or self.entry(simp[i:j], trad[i:j], read[i:j]):
                        cost, rest = best[j]
                        options.append((cost + self.cost.get(simp[i:j], self.rare), ((i, j - i),) + rest))
                best[i] = min(options, key=lambda o: o[0])
            out += best[start][1]
        return out
