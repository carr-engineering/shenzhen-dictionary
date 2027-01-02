"""Conversations of the design: text from "Chinese Dialogues" by Wen-Hua Teng, COERLL, University of Texas at Austin (CC BY),
with small changes: names of the three speakers, interjections, one remark left out, two conversations shortened.
usage: python3 talk.py  -> data5.json (text) and lines.tsv for the voices"""
import json, re, sqlite3, sys
from pathlib import Path
here = Path(__file__).resolve().parent; ROOT = here.parents[1]
db = sqlite3.connect(f"file:{ROOT}/pipeline/out/mandarin.db?mode=ro", uri=True)
MARKS = {"a": "āáǎàa", "e": "ēéěèe", "i": "īíǐìi", "o": "ōóǒòo", "u": "ūúǔùu", "ü": "ǖǘǚǜü"}
def mark(syl):
    m = re.fullmatch(r"([a-zü:]+?)(\d)", syl.lower().replace("u:", "ü").replace("v", "ü")); s, t = m[1], int(m[2])
    at = next((s.index(v) for v in "ae" if v in s), None)
    if at is None: at = s.index("o") if "ou" in s else max(i for i, c in enumerate(s) if c in MARKS)
    return s[:at] + MARKS[s[at]][t - 1] + s[at + 1:]
SAY = {"哪": "na3", "哪个": "na3 ge5", "哪国": "na3 guo2", "哪儿": "na3 r5", "那": "na4", "那天": "na4 tian1", "都": "dou1", "的": "de5", "了": "le5", "得": "de5", "吗": "ma5", "呢": "ne5", "啊": "a5", "是": "shi4", "有": "you3", "几": "ji3", "点": "dian3", "见": "jian4", "看": "kan4", "好": "hao3", "没有": "mei2 you3", "没": "mei2",
  "不": "bu4", "不谢": "bu4 xie4", "不常": "bu4 chang2", "两个": "liang3 ge5", "一个": "yi1 ge5", "三个": "san1 ge5", "六个": "liu4 ge5", "五个": "wu3 ge5", "几个": "ji3 ge5", "这个": "zhe4 ge5", "这几天": "zhe4 ji3 tian1", "在": "zai4", "家": "jia1", "人": "ren2", "事": "shi4", "事儿": "shi4 r5", "大": "da4", "太": "tai4", "字": "zi4", "很": "hen3", "高": "gao1", "谢": "xie4", "姓": "xing4", "小美": "xiao3 mei3", "德州": "de2 zhou1", "考": "kao3", "睡": "shui4", "才": "cai2", "到": "dao4", "就": "jiu4", "爱": "ai4", "去": "qu4", "常": "chang2", "请": "qing3", "学": "xue2", "也": "ye3", "还是": "hai2 shi5", "一刻": "yi1 ke4", "半": "ban4", "号": "hao4", "十六": "shi2 liu4", "十三": "shi2 san1", "吃": "chi1", "做": "zuo4", "对": "dui4", "一": "yi1", "二": "er4", "三": "san1", "四": "si4", "五": "wu3", "六": "liu4", "七": "qi1", "九": "jiu3", "十": "shi2", "这": "zhe4", "他": "ta1", "她": "ta1", "他们": "ta1 men5", "家人": "jia1 ren2", "爸妈": "ba4 ma1", "常常": "chang2 chang2", "有的时候": "you3 de5 shi2 hou5", "哪一天": "na3 yi1 tian1", "女朋友": "nv3 peng2 you5", "男朋友": "nan2 peng2 you5", "对不对": "dui4 bu5 dui4", "要": "yao4", "听": "ting1", "打": "da3"}
def reading(w):
    if w in SAY: return SAY[w]
    r = db.execute("select reading_canonical from entry where simp=? and hsk is not null and hsk<>'[]' order by freq_rank limit 1", (w,)).fetchone() or db.execute("select reading_canonical from entry where simp=? order by freq_rank limit 1", (w,)).fetchone()
    if not r: sys.exit("no reading: " + w)
    return r[0].lower().replace("u:", "v")
# who says it | words with spaces | English | for your lines: character=what it sounded like the first time
TALKS = [
 ("m1", "mei", 42, "Dinner tomorrow", """P|你好 ！ 是 我 ， 小美 。|Hello! It’s me, Xiaomei.
Y|啊 ， 小美 ， 是 你 ！|Ah, Xiaomei, it’s you!|是=si4
P|你 明天 晚上 有 没有 事 ？|Do you have anything on tomorrow evening?
Y|没有 。 我 这几天 都 不 忙 。|No. I’m not busy these days.|忙=mang4
P|那 我 请 你 吃 晚饭 ， 怎么样 ？|Then I’ll treat you to dinner. How’s that?
Y|太 好 了 ！ 明天 几 点 ？ 在 哪儿 ？|Wonderful! What time tomorrow? And where?|哪=na4
P|晚上 七 点 ， 在 我 家 。|Seven in the evening, at my house.
Y|好 ！ 明天 晚上 七 点 见 。|OK! See you at seven tomorrow evening."""),
 ("m2", "mei", 50, "A film on Saturday", """P|你 喜欢 看 外国 电影 还是 中国 电影 ？|Do you like foreign films or Chinese films?
Y|我 都 喜欢 ， 可是 我 很 忙 ， 所以 不常 看 电影 。|I like both, but I’m busy, so I don’t often see films.|常=chang4
P|这个 周末 有 一个 外国 电影 ， 这个 电影 很 好看 ， 我们 去 看 ， 怎么样 ？ 我 请客 。|There’s a foreign film this weekend. It’s good. Shall we go and see it? My treat.
Y|是 吗 ？ 谢谢 。 星期六 还是 星期天 ？ 是 哪国 电影 ？|Really? Thank you. Saturday or Sunday? What country is it from?|国=guo4
P|星期六 晚上 。 是 一个 日本 电影 。|Saturday evening. It’s a Japanese film.
Y|太 好 了 ！ 我 也 很 爱 看 日本 电影 。 我们 几 点 见 ？|Great! I love Japanese films too. What time shall we meet?|爱=ai1
P|六 点 半 ， 怎么样 ？ 我 去 你 家 。|How about half past six? I’ll come to your house.
Y|好 。 星期六 见 。|OK. See you on Saturday."""),
 ("m3", "mei", 44, "Your birthday", """P|你 的 生日 是 哪一天 ？|When is your birthday?
Y|七月 十六 号 。|The 16th of July.|七=chi1
P|今天 是 七月 十三 号 ， 那 你 的 生日 是 这个 星期四 。 我 请 你 吃 晚饭 ， 怎么样 ？|Today is the 13th of July, so your birthday is this Thursday. Shall I take you out to dinner?
Y|谢谢 ！ 可是 那天 晚上 我 很 忙 ， 因为 我 星期五 有 一个 大 考试 。|Thank you! But I’ll be busy that evening, because I have a big exam on Friday.|考=kao4
P|我 星期五 晚上 也 没有 事儿 ， 我 星期五 晚上 请 你 ， 怎么样 ？|I’m free on Friday evening too. How about Friday evening?
Y|谢谢 ， 你 人 太 好 了 ！|Thank you, you’re so kind!
P|不谢 ！ 我们 几 点 见 ？|You’re welcome! What time shall we meet?
Y|七 点 一刻 怎么样 ？|How about a quarter past seven?|刻=ke1
P|好 。 星期五 晚上 七 点 一刻 见 。|OK. See you on Friday at a quarter past seven."""),
 ("w1", "wei", 41, "What do you study?", """P|你 是 哪个 大学 的 学生 ？|Which university do you go to?
Y|我 是 德州 大学 的 学生 。|I go to the University of Texas.|学=xue4
P|是 吗 ？ 我 也 是 德州 大学 的 学生 。 你 学 什么 ？|Really? So do I. What do you study?
Y|我 学 中文 。 你 呢 ？|I study Chinese. How about you?|中=zong1
P|我 也 学 中文 。 你 的 中文 老师 姓 什么 ？|I study Chinese too. What’s your Chinese teacher’s last name?
Y|我们 有 两个 老师 ， 一个 姓 高 ， 一个 姓 谢 。|We have two teachers. One is called Gao, one is called Xie.|师=si1
P|他们 都 是 中国人 吗 ？|Are they both Chinese?
Y|高 老师 是 美国人 ， 他 的 中文 很 不 好 。|Teacher Gao is American. His Chinese is very poor."""),
 ("w2", "wei", 65, "Three characters", """P|这 三个 字 ， 你 认识 几个 ？|How many of these three characters do you know?
Y|我 认识 一个 。|I know one.|认=ren1
P|是 吗 ？ 你 认识 哪个 ？|Really? Which one?
Y|我 认识 这个 。|I know this one.
P|这 两个 呢 ？|What about these two?
Y|我 都 不 认识 。|I don’t know either of them.|都=dou4
P|这 是 什么 字 ？|What character is this?
Y|是 “ 大 ” 字 。|It’s the character “big”.
P|不 对 ！ 这 是 “ 太 ” 字 。 这 三个 字 ， 你 都 不 认识 。|Wrong! It’s the character “too”. You don’t know any of the three."""),
 ("w3", "wei", 61, "Two exams", """P|你 这个 星期 有 几个 考试 ？|How many exams do you have this week?
Y|有 两个 。 我 昨天 考 了 一个 ， 今天 考 了 一个 。|Two. I took one yesterday and one today.|昨=zuo4
P|是 吗 ？ 你 考 得 怎么样 ？|Really? How did you do?
Y|中文 考试 ， 我 考 得 很 好 ， 可是 英文 考试 ， 我 考 得 很 不 好 。|I did well in the Chinese exam, but badly in the English one.|文=wen4
P|你 没有 准备 吗 ？|Didn’t you prepare?
Y|我 准备 了 。 可是 我 昨天 晚上 睡 得 不 好 ， 所以 今天 十 点 才 到 学校 。|I did. But I slept badly last night, so I only got to school at ten today.|睡=sui4
P|考试 几 点 开始 ？|What time did the exam start?
Y|九 点 半 就 开始 了 。|It started at half past nine."""),
 ("h1", "hao", 36, "A family photo", """P|这 是 什么 ？|What is this?
Y|这 是 我 家人 的 照片 。|It’s a photo of my family.|照=zao4
P|一 、 二 、 三 、 四 、 五 、 六 ， 你 家 有 六个 人 吗 ？|One, two, three, four, five, six. Are there six people in your family?
Y|我 家 有 五个 人 。 这个 是 我 姐姐 的 男朋友 。|There are five. This one is my older sister’s boyfriend.|男=nan4
P|你 姐姐 的 男朋友 很 高 ， 他 是 哪国 人 ？|Your sister’s boyfriend is tall. Where is he from?
Y|他 是 英国人 。|He’s from England."""),
 ("h2", "hao", 38, "What your parents do", """P|你 爸妈 做 什么 工作 ？|What do your parents do?
Y|我 爸爸 是 医生 ， 我 妈妈 没有 工作 。|My father is a doctor. My mother doesn’t have a job.|医=yi4
P|是 吗 ？ 我 爸爸 也 是 医生 。|Really? My father is a doctor too.
Y|你 妈妈 有 工作 吗 ？|Does your mother have a job?|工=gong4
P|有 。 她 是 北京 大学 的 英文 老师 。|Yes. She teaches English at Peking University."""),
 ("h3", "hao", 51, "Your weekends", """P|你 周末 常常 做 什么 ？|What do you usually do at weekends?
Y|我 有的时候 工作 ， 有的时候 看 书 。|Sometimes I work, sometimes I read.|书=su1
P|你 周末 也 工作 吗 ？ 你 不 看 电视 吗 ？|You work at weekends too? Don’t you watch TV?
Y|我 家 没有 电视 。 你 呢 ？ 你 周末 喜欢 做 什么 ？|There’s no TV at my house. And you? What do you like to do at weekends?|没=mei4
P|我 喜欢 做 饭 ， 所以 周末 我 常 请 朋友 去 我 女朋友 家 吃 饭 。|I like cooking, so at weekends I often invite friends to my girlfriend’s house to eat.
Y|你 为什么 请 朋友 去 你 女朋友 家 ？|Why do you invite them to your girlfriend’s house?|女=nu3
P|因为 她 家 很 大 。 我 做 饭 ， 他们 打 球 、 跳舞 、 听 音乐 。|Because her house is big. I cook, and they play ball, dance and listen to music.
Y|你 的 朋友 都 很 喜欢 你 ， 对不对 ？|Your friends all like you a lot, don’t they?"""),
]
ini = lambda s: re.match(r"zh|ch|sh|[b-z]?", s)[0]
han = lambda c: "\u4e00" <= c <= "\u9fff"
src = json.load(open(sys.argv[1])); TR = {}
for d in src.values():
    a, b = "".join(t for _, t in d.get("s", [])), "".join(t for _, t in d.get("t", []))
    a, b = [c for c in a if han(c)], [c for c in b if han(c)]
    if len(a) == len(b):
        for x, y in zip(a, b):
            if x != y: TR.setdefault(x, {}).setdefault(y, 0); TR[x][y] += 1
TR = {k: max(v, key=v.get) for k, v in TR.items()}
TR.update({"号": "號", "见": "見", "说": "說", "师": "師", "么": "麼", "为": "為", "国": "國", "书": "書", "乐": "樂", "没": "沒", "几": "幾", "个": "個"}); [TR.pop(x, None) for x in "他也这里吃去日才家很好的了"] ; TR["这"] = "這"
LEVEL = {w: l for l, w in db.execute("select level, simp from hsk_row order by level desc")}
out, tsv = [], []
for id, who, n, title, text in TALKS:
    lines, lv = [], []
    for i, l in enumerate(text.split("\n")):
        side, zh, en, *bad = l.split("|"); words, at = [], 0
        for w in zh.split():
            if han(w[0]): words.append([w, reading(w)]); lv.append(LEVEL.get(w, 0) or max((LEVEL.get(c, 1) for c in w)))
            elif words and w != "“": words[-1] = words[-1][:2] + [(words[-1][2] if len(words[-1]) > 2 else "") + w]
            else: words.append([w, ""])
        x = {"y": side == "Y", "w": words, "en": en}; chars = [(c, s) for w in words if w[1] for c, s in zip(w[0].replace("儿", "") if w[1].endswith("r5") else w[0], w[1].split())]
        flat = "".join(w[0] + (w[2] if len(w) > 2 else "") for w in words); tr = "".join(TR.get(c, c) for c in flat)
        if tr != flat: x["t"] = tr
        mix = lambda sub: "".join("".join(c + (f"{{{sub[k, j]}}}" if (k, j) in sub else "") for j, c in enumerate(w[0])) + (w[2] if len(w) > 2 else "") if w[1] and not w[1].endswith("r5") else w[0] + (w[2] if len(w) > 2 else "") for k, w in enumerate(words))
        if bad:
            c, wrong = bad[0].split("="); k, j = next((k, w[0].index(c)) for k, w in enumerate(words) if c in w[0]); right = words[k][1].split()[j]
            x["bad"] = [k, j, wrong, "tone" if wrong[:-1] == right[:-1] else "vowel" if ini(wrong) == ini(right) else "consonant"]
        you, other = "you", {"mei": "wei", "wei": "mei", "hao": "mei"}[who]
        if side == "P": tsv.append((f"{id}-{i}", who, mix({})))
        else:
            tsv.append((f"{id}-{i}", other, mix({}))); tsv.append((f"{id}-{i}-2", you, mix({})))
            if bad: tsv.append((f"{id}-{i}-1", you, mix({(k, j): wrong})))
        lines.append(x)
    lv.sort(); out.append({"id": id, "who": who, "n": n, "title": title, "h": lv[int(len(lv) * .9)], "lines": lines})
json.dump(out, open(here / "data5.json", "w"), ensure_ascii=False, separators=(",", ":"))
open(sys.argv[2], "w").write("\n".join("\t".join(x) for x in tsv) + "\n")
for o in out:
    print(o["id"], o["title"], "HSK", o["h"])
    for l in o["lines"]: print("  ", "Y" if l["y"] else "P", " ".join(w[0] + "(" + " ".join(mark(s) for s in w[1].split() if s != "r5") + ("r" if w[1].endswith("r5") else "") + ")" if w[1] else w[0] for w in l["w"]), "|", l.get("t", "="), l.get("bad", ""))
print(len(tsv), "clips")
