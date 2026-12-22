"""Interface language of szdict.com's static pages (GLB-115): English, Simplified and Traditional Chinese.

Only the interface is translated; dictionary content keeps its own language (GLB-100). A page is
rendered in one language, chosen by `?hl=` (no parameter: English); every translatable piece is
marked with the key of its label (`data-t`, `data-ta`) and the page carries the labels it used in all
three languages, so the switch in its header changes the text in place, without a reload (site.js).

    with ui.language("zh-Hans"):
        html = t("home.popular")            # <span data-t="home.popular">常用词</span>
        text = tx("brand")                  # 深圳词典 (plain text, for titles and attributes)

Wording follows the app's own tables where it has the string (app/…/i18n/AppStrings.kt and
TraditionalStrings.kt): 深圳词典, 每日一词, 常用词, 例句, 笔顺, 组成部件, 含此部件的字 …
"""
from __future__ import annotations

from contextlib import contextmanager
import contextvars
from html import escape
import json

LANGS = ("en", "zh-Hans", "zh-Hant")
DEFAULT = "en"
LANG_NAMES = {"en": "English", "zh-Hans": "简体中文", "zh-Hant": "繁體中文"}


def parse_hl(value: str | None) -> str | None:
    """The language a `hl` value names (case and `_` tolerated), or None."""
    if not value:
        return None
    v = value.strip().replace("_", "-").lower()
    return {"en": "en", "zh-hans": "zh-Hans", "zh-hant": "zh-Hant"}.get(v)


def hl_query(lang: str) -> str:
    """The query string that selects a language: empty for English (the default)."""
    return "" if lang == DEFAULT else f"?hl={lang}"


# key: (English, Simplified Chinese, Traditional Chinese). {name} marks an argument.
LABELS: dict[str, tuple[str, str, str]] = {
    # Frame
    "brand": ("Shenzhen Dictionary", "深圳词典", "深圳詞典"),
    "lang.switch": ("Language", "语言", "語言"),
    "close": ("Close", "关闭", "關閉"),
    "banner.label": ("Get the app", "获取应用", "取得應用程式"),
    "banner.appstore": ("Free on the App Store · works offline", "App Store 免费下载 · 可离线使用", "App Store 免費下載 · 可離線使用"),
    "banner.play": ("Free on Google Play · works offline", "Google Play 免费下载 · 可离线使用", "Google Play 免費下載 · 可離線使用"),
    "banner.get": ("Get", "获取", "取得"),
    "banner.install": ("Install", "安装", "安裝"),
    "app.title": ("Get the full dictionary", "获取完整词典", "取得完整詞典"),
    "app.text": ("The app works offline, adds voice input, stroke practice and an HSK home-screen widget, "
                 "and opens these pages straight in the app.",
                 "应用可离线使用，并提供语音输入、笔顺练习和 HSK 桌面小组件，还能直接在应用中打开这些页面。",
                 "應用程式可離線使用，並提供語音輸入、筆順練習和 HSK 桌面小工具，還能直接在應用程式中開啟這些頁面。"),
    "footer.sources": ("Shenzhen Dictionary {year} · Entries from {cedict} and {canto}, English–Chinese entries from "
                       "{ecdict}, example sentences from {tatoeba}, character parts and strokes from {mmah}.",
                       "深圳词典 {year} · 词条来自 {cedict} 和 {canto}，英汉词条来自 {ecdict}，例句来自 {tatoeba}，"
                       "汉字部件和笔画来自 {mmah}。",
                       "深圳詞典 {year} · 詞條來自 {cedict} 和 {canto}，英漢詞條來自 {ecdict}，例句來自 {tatoeba}，"
                       "漢字部件和筆畫來自 {mmah}。"),
    "footer.credits": ("See the full list of {link}.", "查看全部{link}。", "查看全部{link}。"),
    "footer.credits_link": ("data sources and libraries", "数据来源和开源软件", "資料來源和開源軟體"),
    "app.web": ("Web app", "网页版", "網頁版"),
    # Features
    "features.title": ("More than a dictionary", "不只是词典", "不只是詞典"),
    "feature.reading.title": ("Reading", "阅读", "閱讀"),
    "feature.reading.text": ("Paste a news article, a message or a page of a textbook. Every word gets its pinyin above it, "
                             "and one tap shows what it means — no copying words into a search box one by one.",
                             "粘贴一篇新闻、一条消息或一页课本。每个词上方都标出拼音，点一下就能看到释义，无需把词语逐个复制到搜索框。",
                             "貼上一篇新聞、一則訊息或一頁課本。每個詞上方都標出拼音，點一下就能看到釋義，無需把詞語逐個複製到搜尋框。"),
    "feature.reading.cta": ("Try Reading", "试试阅读", "試試閱讀"),
    "feature.ocr.title": ("OCR — look up text in photos", "OCR — 拍照查词", "OCR — 拍照查詞"),
    "feature.ocr.text": ("Point the camera at a menu, a sign or a page, or pick a screenshot. The Chinese text is read on "
                         "your device and every word becomes tappable, with its reading and meaning.",
                         "用相机对准菜单、标牌或书页，或选择一张截图。中文文字在你的设备上识别，每个词都可点按，显示读音和释义。",
                         "用相機對準菜單、標牌或書頁，或選擇一張截圖。中文文字在你的裝置上辨識，每個詞都可點按，顯示讀音和釋義。"),
    "feature.ocr.cta": ("Try OCR", "试试 OCR", "試試 OCR"),
    "feature.hsk.title": ("HSK 3.0 (2026) word lists", "HSK 3.0（2026）词汇表", "HSK 3.0（2026）詞彙表"),
    "feature.hsk.text": ("All 11,000 words and 3,000 characters of the HSK 3.0 syllabus (2026 update), level by level from 1 "
                         "to 7–9, each with its part of speech, meanings and example sentences. Add the home-screen widget to "
                         "learn one a day.",
                         "HSK 3.0 大纲（2026 年版）全部 11,000 个词语和 3,000 个汉字，从 1 级到 7–9 级逐级列出，"
                         "附词性、释义和例句。添加桌面小组件，每天学一个。",
                         "HSK 3.0 大綱（2026 年版）全部 11,000 個詞語和 3,000 個漢字，從 1 級到 7–9 級逐級列出，"
                         "附詞性、釋義和例句。新增桌面小工具，每天學一個。"),
    "feature.hsk.cta": ("Browse HSK lists", "浏览 HSK 词汇表", "瀏覽 HSK 詞彙表"),
    "feature.hand.title": ("Handwriting and voice", "手写和语音", "手寫和語音"),
    "feature.hand.text": ("Can’t type a character? Draw it with your finger, or say the word out loud — the app recognises "
                          "both offline and finds the entry.",
                          "打不出某个字？用手指写出来，或者直接说出来——应用离线识别两者并找到词条。",
                          "打不出某個字？用手指寫出來，或者直接說出來——應用程式離線辨識兩者並找到詞條。"),
    "feature.hand.cta": ("Search the dictionary", "搜索词典", "搜尋詞典"),
    # Search box
    "search.placeholder.zh": ("English · Pinyin · 汉字", "英文 · 拼音 · 汉字", "英文 · 拼音 · 漢字"),
    "search.placeholder.yue": ("English · Jyutping · 漢字", "英文 · 粤拼 · 漢字", "英文 · 粵拼 · 漢字"),
    "search.label.zh": ("Search the Mandarin dictionary", "搜索普通话词典", "搜尋普通話詞典"),
    "search.label.yue": ("Search the Cantonese dictionary", "搜索粤语词典", "搜尋粵語詞典"),
    # Home
    "mode.zh": ("Mandarin", "普通话", "普通話"),
    "mode.yue": ("Cantonese", "粤语", "粵語"),
    "mode.label": ("Dictionary", "词典", "詞典"),
    "home.h1": ("Chinese–English dictionary for Mandarin and Cantonese", "普通话和粤语汉英词典", "普通話和粵語漢英詞典"),
    "home.lede": ("Over 290,000 entries with tone-coloured readings, example sentences, character parts and stroke order. "
                  "Free, and it works offline.",
                  "超过 29 万个词条，附声调配色读音、例句、汉字部件和笔顺。免费，可离线使用。",
                  "超過 29 萬個詞條，附聲調配色讀音、例句、漢字部件和筆順。免費，可離線使用。"),
    "home.hint.zh": ("Type English, Pinyin (nihao, nh, ni3hao3 or nǐ hǎo), Hanzi, or paste a sentence.",
                     "输入英文、拼音（nihao、nh、ni3hao3 或 nǐ hǎo）、汉字，或粘贴句子。",
                     "輸入英文、拼音（nihao、nh、ni3hao3 或 nǐ hǎo）、漢字，或貼上句子。"),
    "home.hint.yue": ("Type English, Jyutping (nei5 hou2 or neihou), Hanzi, or paste a sentence.",
                      "输入英文、粤拼（nei5 hou2 或 neihou）、汉字，或粘贴句子。",
                      "輸入英文、粵拼（nei5 hou2 或 neihou）、漢字，或貼上句子。"),
    "home.wotd": ("Word of the Day", "每日一词", "每日一詞"),
    "home.popular": ("Popular words", "常用词", "常用詞"),
    "home.hsk": ("HSK 3.0 (2026) word lists", "HSK 3.0（2026）词汇表", "HSK 3.0（2026）詞彙表"),
    "home.hsk.more": ("Words and characters of every level", "各等级的词语和汉字", "各等級的詞語和漢字"),
    "n.words": ("{n} words", "{n} 个词语", "{n} 個詞語"),
    "home.title.zh": ("Shenzhen Dictionary — Mandarin Chinese–English dictionary", "深圳词典 — 普通话汉英词典",
                      "深圳詞典 — 普通話漢英詞典"),
    "home.title.yue": ("Shenzhen Dictionary — Cantonese–English dictionary", "深圳词典 — 粤语汉英词典", "深圳詞典 — 粵語漢英詞典"),
    "home.description": ("Free Chinese–English dictionary for Mandarin and Cantonese: pinyin and jyutping, example sentences, "
                         "stroke order, HSK 3.0 lists, OCR and a reading tool. Works offline.",
                         "免费的普通话和粤语汉英词典：拼音和粤拼、例句、笔顺、HSK 3.0 词汇表、拍照识字和阅读工具，可离线使用。",
                         "免費的普通話和粵語漢英詞典：拼音和粵拼、例句、筆順、HSK 3.0 詞彙表、拍照識字和閱讀工具，可離線使用。"),
    # Word page (Chinese)
    "word.audio": ("Play the pronunciation", "播放发音", "播放發音"),
    "word.measure": ("Measure word", "量词", "量詞"),
    "word.also": ("Also read:", "其他读音：", "其他讀音："),
    "word.shared": ("{n} entries are written {head} in {script} and read {reading}: {others} in {other}.",
                    "{script}写作 {head}、读作 {reading} 的词条有 {n} 个：{other}分别写作 {others}。",
                    "{script}寫作 {head}、讀作 {reading} 的詞條有 {n} 個：{other}分別寫作 {others}。"),
    "script.hans": ("Simplified", "简体", "簡體"),
    "script.hant": ("Traditional", "繁体", "繁體"),
    "script.switch": ("Characters", "字形", "字形"),
    "pick.lede": ("{n} words are written {head} in {script} {mode}. Choose one:",
                  "{mode}中有 {n} 个词语写作{head}（{script}）。请选择：", "{mode}中有 {n} 個詞語寫作{head}（{script}）。請選擇："),
    "pick.title": ("{head} – {readings} | Shenzhen Dictionary", "{head} – {readings} | 深圳词典", "{head} – {readings} | 深圳詞典"),
    "pick.description.zh": ("{head}: {n} Mandarin words ({readings}), with meanings, examples and stroke order.",
                            "{head}：{n} 个普通话词语（{readings}），附释义、例句和笔顺。",
                            "{head}：{n} 個普通話詞語（{readings}），附釋義、例句和筆順。"),
    "pick.description.yue": ("{head}: {n} Cantonese words ({readings}), with meanings, examples and stroke order.",
                             "{head}：{n} 个粤语词语（{readings}），附释义、例句和笔顺。",
                             "{head}：{n} 個粵語詞語（{readings}），附釋義、例句和筆順。"),
    "group.cantonese": ("Cantonese", "粤语", "粵語"),
    "group.mandarin": ("Also in Mandarin", "普通话中也用", "普通話中也用"),
    "word.examples": ("Examples", "例句", "例句"),
    "word.more.one": ("+ 1 more example", "还有 1 个例句", "還有 1 個例句"),
    "word.more": ("+ {n} more examples", "还有 {n} 个例句", "還有 {n} 個例句"),
    "word.fewer": ("− Fewer examples", "收起", "收起"),
    "word.parts": ("Parts", "部件", "部件"),
    "word.strokes": ("Stroke order", "笔顺", "筆順"),
    "word.sheet": ("Print a practice sheet", "打印练习纸", "列印練習紙"),
    "word.strokes.play": ("Play the stroke order of {ch}", "播放{ch}的笔顺", "播放{ch}的筆順"),
    "n.strokes": ("{n} strokes", "{n} 画", "{n} 畫"),
    "word.within": ("Within 「{head}」", "「{head}」中的词语", "「{head}」中的詞語"),
    "word.starting": ("Starting with 「{head}」", "以「{head}」开头", "以「{head}」開頭"),
    "word.containing": ("Containing 「{head}」", "包含「{head}」", "包含「{head}」"),
    "parts.made_of": ("Made of", "组成部件", "組成部件"),
    "parts.appears_in": ("Appears in", "含此部件的字", "含此部件的字"),
    "parts.none_appears": ("Not a part of any other character", "未用作其他字的部件", "未用作其他字的部件"),
    "parts.indivisible": ("No smaller parts: {ch} is indivisible.", "{ch}不可再拆分。", "{ch}不可再拆分。"),
    "parts.no_char": ("Component without a character of its own", "没有单独编码的部件", "沒有單獨編碼的部件"),
    "parts.radical": ("radical", "部首", "部首"),
    "parts.radical_of": ("Radical of {ch}, not one of the parts listed", "「{ch}」的部首，不在所列部件中",
                         "「{ch}」的部首，不在所列部件中"),
    "parts.radical_fact": ("radical {r}", "部首 {r}", "部首 {r}"),
    "struct.⿰": ("left to right", "左右结构", "左右結構"),
    "struct.⿱": ("top to bottom", "上下结构", "上下結構"),
    "struct.⿲": ("left, middle, right", "左中右结构", "左中右結構"),
    "struct.⿳": ("top, middle, bottom", "上中下结构", "上中下結構"),
    "struct.⿴": ("surrounding", "全包围结构", "全包圍結構"),
    "struct.⿵": ("surrounding from above", "上三包围结构", "上三包圍結構"),
    "struct.⿶": ("surrounding from below", "下三包围结构", "下三包圍結構"),
    "struct.⿷": ("surrounding from the left", "左三包围结构", "左三包圍結構"),
    "struct.⿸": ("surrounding from the upper left", "左上包围结构", "左上包圍結構"),
    "struct.⿹": ("surrounding from the upper right", "右上包围结构", "右上包圍結構"),
    "struct.⿺": ("surrounding from the lower left", "左下包围结构", "左下包圍結構"),
    "struct.⿻": ("overlaid", "镶嵌结构", "鑲嵌結構"),
    "pos.left": ("left", "左", "左"), "pos.right": ("right", "右", "右"), "pos.top": ("top", "上", "上"),
    "pos.bottom": ("bottom", "下", "下"), "pos.middle": ("middle", "中", "中"), "pos.outer": ("outer", "外", "外"),
    "pos.inner": ("inner", "内", "內"),
    "word.title.zh": ("{head} {reading} — {gloss} | Mandarin dictionary", "{head} {reading} — {gloss} | 深圳词典 · 普通话",
                      "{head} {reading} — {gloss} | 深圳詞典 · 普通話"),
    "word.title.yue": ("{head} {reading} — {gloss} | Cantonese dictionary", "{head} {reading} — {gloss} | 深圳词典 · 粤语",
                       "{head} {reading} — {gloss} | 深圳詞典 · 粵語"),
    # HSK parts of speech (hsk_pos_label's English labels)
    "hskpos.Noun": ("Noun", "名词", "名詞"), "hskpos.Verb": ("Verb", "动词", "動詞"),
    "hskpos.Adjective": ("Adjective", "形容词", "形容詞"), "hskpos.Adverb": ("Adverb", "副词", "副詞"),
    "hskpos.Measure word": ("Measure word", "量词", "量詞"), "hskpos.Quantifier": ("Quantifier", "数量词", "數量詞"),
    "hskpos.Numeral": ("Numeral", "数词", "數詞"), "hskpos.Conjunction": ("Conjunction", "连词", "連詞"),
    "hskpos.Pronoun": ("Pronoun", "代词", "代詞"), "hskpos.Preposition": ("Preposition", "介词", "介詞"),
    "hskpos.Particle": ("Particle", "助词", "助詞"), "hskpos.Interjection": ("Interjection", "叹词", "嘆詞"),
    "hskpos.Prefix": ("Prefix", "前缀", "前綴"), "hskpos.Suffix": ("Suffix", "后缀", "後綴"),
    "hskpos.Onomatopoeia": ("Onomatopoeia", "拟声词", "擬聲詞"), "hskpos.Other": ("Other", "其他", "其他"),
    "hskpos.All": ("All", "全部", "全部"),
    # Reading and OCR pages
    "reading.h1": ("Read Chinese text, word by word", "逐词阅读中文", "逐詞閱讀中文"),
    "reading.lede": ("Paste any Chinese text — a news article, a WeChat message, a page of your textbook. Reading splits it into "
                     "words, writes the pinyin above each one, and shows the meaning of any word you tap.",
                     "粘贴任意中文——新闻、微信消息、一页课本。阅读功能把文字分成词语，在每个词上方标出拼音，点按任意词即可查看释义。",
                     "貼上任意中文——新聞、微信訊息、一頁課本。閱讀功能把文字分成詞語，在每個詞上方標出拼音，點按任意詞即可查看釋義。"),
    "reading.tool": ("Read a text", "阅读文本", "閱讀文本"),
    "reading.placeholder": ("Paste or type Chinese text here", "在此粘贴或输入中文", "在此貼上或輸入中文"),
    "reading.input": ("Chinese text to read", "要阅读的中文", "要閱讀的中文"),
    "reading.button": ("Read", "阅读", "閱讀"),
    "reading.offline": ("Works offline once the dictionary is downloaded.", "下载词典后可离线使用。", "下載詞典後可離線使用。"),
    "demo.title": ("What it looks like", "效果预览", "效果預覽"),
    "reading.what": ("What Reading does", "阅读功能", "閱讀功能"),
    "reading.b1": ("<b>Splits text into words</b>, using word frequencies, so 电脑 is one word and not 电 + 脑.",
                   "<b>按词频分词</b>，所以“电脑”是一个词，而不是“电”+“脑”。",
                   "<b>按詞頻分詞</b>，所以「電腦」是一個詞，而不是「電」+「腦」。"),
    "reading.b2": ("<b>Pinyin above every word</b>, coloured by tone, or hidden when you want to test yourself.",
                   "<b>每个词上方标注拼音</b>，按声调配色；想自测时也可以隐藏。",
                   "<b>每個詞上方標註拼音</b>，按聲調配色；想自測時也可以隱藏。"),
    "reading.b3": ("<b>Tap any word</b> for its meanings, examples and HSK level, without leaving the text.",
                   "<b>点按任意词</b>，不离开文本即可查看释义、例句和 HSK 等级。",
                   "<b>點按任意詞</b>，不離開文本即可查看釋義、例句和 HSK 等級。"),
    "reading.b4": ("<b>Simplified or Traditional</b>, Mandarin or Cantonese (jyutping).",
                   "<b>简体或繁体</b>，普通话或粤语（粤拼）。", "<b>簡體或繁體</b>，普通話或粵語（粵拼）。"),
    "reading.b5": ("<b>Private</b>: the text never leaves your device.", "<b>保护隐私</b>：文本不会离开你的设备。",
                   "<b>保護隱私</b>：文本不會離開你的裝置。"),
    "reading.title": ("Reading — read Chinese text with pinyin and instant meanings | Shenzhen Dictionary",
                      "阅读 — 带拼音和即时释义的中文阅读 | 深圳词典", "閱讀 — 帶拼音和即時釋義的中文閱讀 | 深圳詞典"),
    "reading.description": ("Paste Chinese text and read it word by word: pinyin above every word, tone colours, "
                            "and the meaning of any word with one tap. Free and offline.",
                            "粘贴中文，逐词阅读：每个词上方标注拼音和声调颜色，点一下即可查看释义。免费，可离线使用。",
                            "貼上中文，逐詞閱讀：每個詞上方標註拼音和聲調顏色，點一下即可查看釋義。免費，可離線使用。"),
    "ocr.h1": ("Look up Chinese text in photos", "拍照查中文", "拍照查中文"),
    "ocr.lede": ("Point your camera at a menu, a street sign or a page, or pick a screenshot. OCR finds the Chinese text, "
                 "and every word in it becomes tappable, with its reading and meaning.",
                 "用相机对准菜单、路牌或书页，或选择一张截图。OCR 找出其中的中文，每个词都可点按，显示读音和释义。",
                 "用相機對準菜單、路牌或書頁，或選擇一張截圖。OCR 找出其中的中文，每個詞都可點按，顯示讀音和釋義。"),
    "ocr.camera": ("Use camera", "使用相机", "使用相機"),
    "ocr.photo": ("Choose a photo", "选择照片", "選擇照片"),
    "ocr.what": ("What OCR does", "OCR 功能", "OCR 功能"),
    "ocr.b1": ("<b>Camera or photo</b>: live camera, a photo from your gallery, or a screenshot.",
               "<b>相机或照片</b>：实时相机、相册中的照片或截图。", "<b>相機或照片</b>：即時相機、相簿中的照片或截圖。"),
    "ocr.b2": ("<b>Printed and screen text</b>, horizontal and vertical, Simplified and Traditional.",
               "<b>印刷和屏幕文字</b>，横排和竖排，简体和繁体。", "<b>印刷和螢幕文字</b>，橫排和直排，簡體和繁體。"),
    "ocr.b3": ("<b>Every word tappable</b>, with pinyin or jyutping, meanings and examples.",
               "<b>每个词都可点按</b>，显示拼音或粤拼、释义和例句。", "<b>每個詞都可點按</b>，顯示拼音或粵拼、釋義和例句。"),
    "ocr.b4": ("<b>Runs on your device</b>: images are never uploaded.", "<b>在设备上运行</b>：图片绝不会上传。",
               "<b>在裝置上執行</b>：圖片絕不會上傳。"),
    "ocr.title": ("OCR — look up Chinese text in photos and screenshots | Shenzhen Dictionary",
                  "OCR — 拍照和截图查中文 | 深圳词典", "OCR — 拍照和截圖查中文 | 深圳詞典"),
    "ocr.description": ("Translate Chinese text in photos, menus, signs and screenshots: point your camera and tap any word "
                        "for its pinyin and meaning. Runs on your device.",
                        "翻译照片、菜单、标牌和截图中的中文：用相机对准，点按任意词查看拼音和释义。在你的设备上运行。",
                        "翻譯照片、菜單、標牌和截圖中的中文：用相機對準，點按任意詞查看拼音和釋義。在你的裝置上執行。"),
    # HSK
    "hsk.h1": ("HSK 3.0 (2026)", "HSK 3.0（2026）", "HSK 3.0（2026）"),
    "hsk.lede": ("All {words} words and {chars} characters of the HSK 3.0 syllabus (2026 update), from level 1 to the "
                 "advanced band 7–9. Pick a level to see its words and characters, or search them all below.",
                 "HSK 3.0 大纲（2026 年版）的全部 {words} 个词语和 {chars} 个汉字，从 1 级到高等 7–9 级。"
                 "选择一个等级查看其词语和汉字，或在下方搜索全部词语。",
                 "HSK 3.0 大綱（2026 年版）的全部 {words} 個詞語和 {chars} 個漢字，從 1 級到高等 7–9 級。"
                 "選擇一個等級查看其詞語和漢字，或在下方搜尋全部詞語。"),
    "hsk.words_through": ("{n} words up to {level}", "截至 {level} 共 {n} 个词语", "截至 {level} 共 {n} 個詞語"),
    "hsk.all": ("All HSK words", "全部 HSK 词语", "全部 HSK 詞語"),
    "hsk.search_all": ("Search: 汉字, pinyin or English", "搜索：汉字、拼音或英文", "搜尋：漢字、拼音或英文"),
    "hsk.sort": ("Sort", "排序", "排序"),
    "hsk.sort.label": ("Sort the words", "词语排序", "詞語排序"),
    "hsk.sort.level": ("HSK level, 1 → 9", "HSK 等级，1 → 9", "HSK 等級，1 → 9"),
    "hsk.sort.level-desc": ("HSK level, 9 → 1", "HSK 等级，9 → 1", "HSK 等級，9 → 1"),
    "hsk.sort.pinyin": ("Pinyin, A → Z", "拼音，A → Z", "拼音，A → Z"),
    "hsk.sort.pinyin-desc": ("Pinyin, Z → A", "拼音，Z → A", "拼音，Z → A"),
    "hsk.count": ("{shown} of {total} words, from HSK 1 up", "{shown} / {total} 个词语，从 HSK 1 起", "{shown} / {total} 個詞語，從 HSK 1 起"),
    "hsk.more": ("Show {n} more", "再显示 {n} 个", "再顯示 {n} 個"),
    "hsk.words_b": ("<b>{n}</b> words", "<b>{n}</b> 个词语", "<b>{n}</b> 個詞語"),
    "hsk.chars_b": ("<b>{n}</b> characters", "<b>{n}</b> 个汉字", "<b>{n}</b> 個漢字"),
    "hsk.characters": ("Characters", "汉字", "漢字"),
    "hsk.words": ("words", "词语", "詞語"),
    "hsk.characters_l": ("characters", "汉字", "漢字"),
    "hsk.up_to": ("words up to {level}", "截至 {level} 的词语", "截至 {level} 的詞語"),
    "hsk.levels": ("HSK levels", "HSK 等级", "HSK 等級"),
    "hsk.level_words": ("{level} words", "{level} 词语", "{level} 詞語"),
    "hsk.level_chars": ("{level} characters", "{level} 汉字", "{level} 漢字"),
    "hsk.level_grammar": ("{level} grammar", "{level} 语法", "{level} 語法"),
    "hsk.grammar": ("Grammar", "语法", "語法"),
    "hsk.grammar_l": ("grammar points", "语法点", "語法點"),
    "hsk.grammar_b": ("<b>{n}</b> grammar points", "<b>{n}</b> 个语法点", "<b>{n}</b> 個語法點"),
    "hsk.filter": ("Filter {level}", "筛选 {level}", "篩選 {level}"),
    "hsk.pos": ("Part of speech", "词性", "詞性"),
    "band.Elementary": ("Elementary · HSK 3.0 (2026)", "初等 · HSK 3.0（2026）", "初等 · HSK 3.0（2026）"),
    "band.Intermediate": ("Intermediate · HSK 3.0 (2026)", "中等 · HSK 3.0（2026）", "中等 · HSK 3.0（2026）"),
    "band.Advanced": ("Advanced · HSK 3.0 (2026)", "高等 · HSK 3.0（2026）", "高等 · HSK 3.0（2026）"),
    "hsk.play": ("Play {word}", "播放 {word}", "播放 {word}"),
    "hsk.title": ("HSK 3.0 vocabulary and character lists, levels 1 to 9 | Shenzhen Dictionary",
                  "HSK 3.0 词汇和汉字表（1–9 级）| 深圳词典", "HSK 3.0 詞彙和漢字表（1–9 級）| 深圳詞典"),
    "hsk.description": ("All {words} HSK 3.0 words and {chars} characters by level, with pinyin, part of speech, "
                        "meanings, example sentences and stroke order.",
                        "按等级列出全部 {words} 个 HSK 3.0 词语和 {chars} 个汉字，附拼音、词性、释义、例句和笔顺。",
                        "按等級列出全部 {words} 個 HSK 3.0 詞語和 {chars} 個漢字，附拼音、詞性、釋義、例句和筆順。"),
    "hsk.level_title": ("{level} vocabulary list: {words} words and {chars} characters | Shenzhen Dictionary",
                        "{level} 词汇表：{words} 个词语和 {chars} 个汉字 | 深圳词典",
                        "{level} 詞彙表：{words} 個詞語和 {chars} 個漢字 | 深圳詞典"),
    "hsk.level_description": ("All {words} words and {chars} characters of {level} (HSK 3.0, 2026 update) with pinyin, "
                              "part of speech, meanings and audio.",
                              "{level}（HSK 3.0，2026 年版）全部 {words} 个词语和 {chars} 个汉字，附拼音、词性、释义和发音。",
                              "{level}（HSK 3.0，2026 年版）全部 {words} 個詞語和 {chars} 個漢字，附拼音、詞性、釋義和發音。"),
    # Grammar lessons (GLB-117) and the grammar section of a word page
    "word.grammar": ("Grammar", "语法", "語法"),
    "lesson.more_lessons": ("{n} more lessons", "还有 {n} 课", "還有 {n} 課"),
    "lesson.more_patterns": ("{n} more patterns", "还有 {n} 个句型", "還有 {n} 個句型"),
    "lesson.more_points": ("{n} more points", "还有 {n} 个语法点", "還有 {n} 個語法點"),
    "lesson.patterns": ("Patterns", "句型", "句型"),
    "lesson.explanation": ("Explanation", "讲解", "講解"),
    "lesson.examples": ("Examples", "例句", "例句"),
    "lesson.incorrect": ("Incorrect", "错误", "錯誤"),
    "lesson.points": ("HSK points this lesson teaches", "本课讲解的 HSK 语法点", "本課講解的 HSK 語法點"),
    "lesson.related": ("Related lessons", "相关课程", "相關課程"),
    "lesson.source": ("Source", "来源", "來源"),
    "lesson.play": ("Play the sentence", "播放句子", "播放句子"),
    "lesson.script": ("Chinese characters", "汉字字体", "漢字字體"),
    "lesson.title": ("{title} | Chinese grammar | Shenzhen Dictionary", "{title} | 汉语语法 | 深圳词典",
                     "{title} | 漢語語法 | 深圳詞典"),
    # 404
    "404.h1": ("No page at this address", "此地址没有页面", "此網址沒有頁面"),
    "404.lede": ("The word may be written differently, or have changed in a newer edition of the dictionary. "
                 "Search for it instead.",
                 "这个词可能有其他写法，或在新版词典中有所变动。请改用搜索。",
                 "這個詞可能有其他寫法，或在新版詞典中有所變動。請改用搜尋。"),
    "404.title": ("Not found | Shenzhen Dictionary", "未找到 | 深圳词典", "找不到 | 深圳詞典"),
    # Credits
    "credits.h1": ("Data sources and libraries", "数据来源与开源软件", "資料來源與開源軟體"),
    "credits.data": ("Data sources", "数据来源", "資料來源"),
    "credits.models": ("Recognition models and engines", "识别模型与引擎", "辨識模型與引擎"),
    "credits.libraries": ("Libraries", "开源软件", "開源軟體"),
    "credits.library": ("Library", "软件", "軟體"),
    "credits.version": ("Version", "版本", "版本"),
    "credits.role": ("Role", "用途", "用途"),
    "credits.licence": ("Licence", "许可", "授權"),
    "credits.title": ("Data sources and libraries | Shenzhen Dictionary", "数据来源与开源软件 | 深圳词典",
                      "資料來源與開源軟體 | 深圳詞典"),
    "credits.description": ("The dictionaries, word lists, example sentences, stroke data, recognition models and libraries "
                            "behind Shenzhen Dictionary, with their licences.",
                            "深圳词典使用的词典、词表、例句、笔画数据、识别模型和开源软件及其许可。",
                            "深圳詞典使用的詞典、詞表、例句、筆畫資料、辨識模型和開源軟體及其授權。"),
    # English word page
    "en.audio": ("Play the pronunciation of {word}", "播放 {word} 的发音", "播放 {word} 的發音"),
    "en.band1": ("Top 1k", "最常用 1000 词", "最常用 1000 詞"),
    "en.band2": ("Top 5k", "最常用 5000 词", "最常用 5000 詞"),
    "en.band3": ("Top 20k", "最常用 2 万词", "最常用 2 萬詞"),
    "en.form_of": ("{forms} of {lemma}", "{lemma} 的{forms}", "{lemma} 的{forms}"),
    "en.and": ("{a} and {b}", "{a}和{b}", "{a}和{b}"),
    "sep": (", ", "、", "、"),
    "en.forms": ("Forms", "词形变化", "詞形變化"),
    "en.meanings": ("Chinese translations", "中文释义", "中文釋義"),
    "en.terms_hint": ("Tap a Chinese word to look it up in the dictionary.", "点按中文词语即可在词典中查询。",
                      "點按中文詞語即可在詞典中查詢。"),
    "en.open": ("Open in the app", "在应用中打开", "在應用程式中開啟"),
    "en.title": ("{word} in Chinese — {terms} | English–Chinese dictionary", "{word} 的中文 — {terms} | 英汉词典 · 深圳词典",
                 "{word} 的中文 — {terms} | 英漢詞典 · 深圳詞典"),
    "en.description": ("{word}{phon}: {meanings}", "{word}{phon}：{meanings}", "{word}{phon}：{meanings}"),
    # Inflections (ECDICT exchange codes), lower case inside a sentence
    "form.s": ("plural", "复数", "複數"), "form.p": ("past tense", "过去式", "過去式"),
    "form.d": ("past participle", "过去分词", "過去分詞"), "form.i": ("present participle", "现在分词", "現在分詞"),
    "form.3": ("third person singular", "第三人称单数", "第三人稱單數"), "form.r": ("comparative", "比较级", "比較級"),
    "form.t": ("superlative", "最高级", "最高級"),
    # The same, capitalised as a label of the forms line
    "formlabel.s": ("Plural", "复数", "複數"), "formlabel.p": ("Past tense", "过去式", "過去式"),
    "formlabel.d": ("Past participle", "过去分词", "過去分詞"), "formlabel.i": ("Present participle", "现在分词", "現在分詞"),
    "formlabel.3": ("Third person", "第三人称单数", "第三人稱單數"), "formlabel.r": ("Comparative", "比较级", "比較級"),
    "formlabel.t": ("Superlative", "最高级", "最高級"),
    # Part-of-speech and field markers of the English pack's lines
    "mk.noun": ("Noun", "名词", "名詞"), "mk.verb": ("Verb", "动词", "動詞"),
    "mk.vt": ("Transitive verb", "及物动词", "及物動詞"), "mk.vi": ("Intransitive verb", "不及物动词", "不及物動詞"),
    "mk.adj": ("Adjective", "形容词", "形容詞"), "mk.adv": ("Adverb", "副词", "副詞"),
    "mk.prep": ("Preposition", "介词", "介詞"), "mk.conj": ("Conjunction", "连词", "連詞"),
    "mk.pron": ("Pronoun", "代词", "代詞"), "mk.int": ("Interjection", "感叹词", "感嘆詞"),
    "mk.num": ("Numeral", "数词", "數詞"), "mk.art": ("Article", "冠词", "冠詞"),
    "mk.aux": ("Auxiliary verb", "助动词", "助動詞"), "mk.abbr": ("Abbreviation", "缩写", "縮寫"),
    "mk.pl": ("Plural", "复数", "複數"), "mk.det": ("Determiner", "限定词", "限定詞"),
    "mk.suf": ("Suffix", "后缀", "後綴"), "mk.pref": ("Prefix", "前缀", "前綴"),
    "mk.med": ("Medicine", "医学", "醫學"), "mk.comp": ("Computing", "计算机", "電腦"),
    "mk.chem": ("Chemistry", "化学", "化學"), "mk.web": ("Internet", "网络用语", "網路用語"),
    "mk.econ": ("Economics", "经济", "經濟"), "mk.law": ("Law", "法律", "法律"),
    "mk.bio": ("Biology", "生物", "生物"), "mk.phys": ("Physics", "物理", "物理"),
    "mk.math": ("Mathematics", "数学", "數學"), "mk.mech": ("Mechanics", "机械", "機械"),
    "mk.elec": ("Electronics", "电子", "電子"), "mk.geo": ("Geology", "地质", "地質"),
    "mk.mil": ("Military", "军事", "軍事"), "mk.bot": ("Botany", "植物", "植物"),
    "mk.zool": ("Zoology", "动物", "動物"), "mk.pharm": ("Pharmacy", "药学", "藥學"),
    "mk.mus": ("Music", "音乐", "音樂"), "mk.sport": ("Sports", "体育", "體育"),
    "mk.astro": ("Astronomy", "天文", "天文"), "mk.arch": ("Architecture", "建筑", "建築"),
    "mk.naut": ("Nautical", "航海", "航海"), "mk.aero": ("Aviation", "航空", "航空"),
    "mk.agri": ("Agriculture", "农业", "農業"), "mk.meteo": ("Meteorology", "气象", "氣象"),
    "mk.trade": ("Trade", "经贸", "經貿"), "mk.ling": ("Linguistics", "语言学", "語言學"),
    "mk.psych": ("Psychology", "心理学", "心理學"), "mk.phil": ("Philosophy", "哲学", "哲學"),
    "mk.rel": ("Religion", "宗教", "宗教"), "mk.hist": ("History", "历史", "歷史"),
    "mk.ecol": ("Ecology", "生态", "生態"), "mk.tele": ("Telecom", "通信", "通訊"),
    "mk.metal": ("Metallurgy", "冶金", "冶金"), "mk.text": ("Textiles", "纺织", "紡織"),
    "mk.print": ("Printing", "印刷", "印刷"), "mk.photo": ("Photography", "摄影", "攝影"),
    "mk.auto": ("Automotive", "汽车", "汽車"), "mk.energy": ("Energy", "能源", "能源"),
    "mk.env": ("Environment", "环境", "環境"), "mk.surv": ("Surveying", "测量", "測量"),
    "mk.food": ("Food", "食品", "食品"), "mk.light": ("Light industry", "轻工", "輕工"),
    "mk.mining": ("Mining", "矿业", "礦業"), "mk.oil": ("Petroleum", "石油", "石油"),
    "mk.water": ("Hydraulics", "水利", "水利"), "mk.nuc": ("Nuclear", "核能", "核能"),
    "mk.ocean": ("Oceanography", "海洋", "海洋"), "mk.dent": ("Dentistry", "牙医", "牙醫"),
    "mk.given": ("Given name", "人名", "人名"), "mk.place": ("Place name", "地名", "地名"),
    "mk.surname": ("Surname", "姓氏", "姓氏"), "mk.slang": ("Slang", "俚语", "俚語"),
    "mk.informal": ("Informal", "口语", "口語"), "mk.dialect": ("Dialect", "方言", "方言"),
    "mk.us": ("US", "美式", "美式"), "mk.fish": ("Fish", "鱼类", "魚類"), "mk.bird": ("Bird", "鸟类", "鳥類"),
    "mk.insect": ("Insect", "昆虫", "昆蟲"), "mk.anat": ("Anatomy", "解剖", "解剖"),
    "mk.biochem": ("Biochemistry", "生化", "生化"), "mk.film": ("Film", "电影", "電影"),
    "mk.latin": ("Latin", "拉丁语", "拉丁語"), "mk.path": ("Pathology", "病理", "病理"),
    "mk.fin": ("Finance", "财务", "財務"), "mk.bible": ("Bible", "圣经", "聖經"),
}

# ECDICT's part-of-speech abbreviations (line starts) → marker label key.
POS_MARKERS = {
    "n.": "mk.noun", "v.": "mk.verb", "vt.": "mk.vt", "vi.": "mk.vi", "a.": "mk.adj", "adj.": "mk.adj",
    "adv.": "mk.adv", "ad.": "mk.adv", "prep.": "mk.prep", "conj.": "mk.conj", "pron.": "mk.pron",
    "int.": "mk.int", "interj.": "mk.int", "num.": "mk.num", "art.": "mk.art", "aux.": "mk.aux",
    "abbr.": "mk.abbr", "pl.": "mk.pl", "det.": "mk.det", "suf.": "mk.suf", "pref.": "mk.pref",
}
# ECDICT's field markers in brackets → marker label key. An unknown field shows as written.
FIELD_MARKERS = {
    "医": "mk.med", "计": "mk.comp", "化": "mk.chem", "网络": "mk.web", "经": "mk.econ", "法": "mk.law",
    "生": "mk.bio", "物": "mk.phys", "数": "mk.math", "机": "mk.mech", "电": "mk.elec", "地": "mk.geo",
    "军": "mk.mil", "植": "mk.bot", "动": "mk.zool", "药": "mk.pharm", "乐": "mk.mus", "体": "mk.sport",
    "天": "mk.astro", "建": "mk.arch", "航": "mk.naut", "空": "mk.aero", "农": "mk.agri", "气": "mk.meteo",
    "贸": "mk.trade", "语": "mk.ling", "心": "mk.psych", "哲": "mk.phil", "宗": "mk.rel", "史": "mk.hist",
    "生态": "mk.ecol", "通": "mk.tele", "冶": "mk.metal", "纺": "mk.text", "印": "mk.print", "摄": "mk.photo",
    "车": "mk.auto", "能源": "mk.energy", "环": "mk.env", "测": "mk.surv", "食": "mk.food", "轻": "mk.light",
    "矿": "mk.mining", "油": "mk.oil", "水": "mk.water", "核": "mk.nuc", "海洋": "mk.ocean", "牙": "mk.dent",
    "人名": "mk.given", "地名": "mk.place", "姓氏": "mk.surname", "俚": "mk.slang", "口": "mk.informal",
    "方": "mk.dialect", "美": "mk.us", "美国": "mk.us", "鱼": "mk.fish", "鸟": "mk.bird", "昆": "mk.insect",
    "解": "mk.anat", "生化": "mk.biochem", "电影": "mk.film", "拉": "mk.latin", "疾": "mk.path", "财": "mk.fin",
    "圣经": "mk.bible", "地质": "mk.geo", "生物": "mk.bio", "音": "mk.mus",
}


class _Ui:
    __slots__ = ("lang", "index", "used")

    def __init__(self, lang: str):
        self.lang = lang if lang in LANGS else DEFAULT
        self.index = LANGS.index(self.lang)
        self.used: dict[str, tuple[str, str, str]] = {}


_current: contextvars.ContextVar[_Ui | None] = contextvars.ContextVar("szdict_ui", default=None)


@contextmanager
def language(lang: str):
    """Renders the block in `lang`, collecting the labels it uses (see labels_json)."""
    token = _current.set(_Ui(lang))
    try:
        yield _current.get()
    finally:
        _current.reset(token)


def _ui() -> _Ui:
    ui = _current.get()
    if ui is None:  # outside language(): English, nothing collected
        ui = _Ui(DEFAULT)
        _current.set(ui)
    return ui


def current() -> str:
    return _ui().lang


def _template(key: str) -> str:
    ui = _ui()
    row = LABELS[key]
    ui.used[key] = row
    return row[ui.index]


def _fill(template: str, args: dict[str, str]) -> str:
    for name, value in args.items():
        template = template.replace("{" + name + "}", value)
    return template


def t(key: str, tag: str = "span", *, cls: str | None = None, id: str | None = None, **args) -> str:
    """The label as HTML in the page's language, in a `tag` element marked so the switch can replace
    it. Arguments are HTML (escape plain text first); the label's own text is escaped, except labels
    holding markup (<b>), which are trusted."""
    template = _template(key)
    body = _fill(template if "<b>" in template else escape(template, quote=False), args)
    attrs = (f' class="{cls}"' if cls else "") + (f' id="{id}"' if id else "")
    data = f' data-a="{escape(json.dumps(args, ensure_ascii=False), quote=True)}"' if args else ""
    return f'<{tag}{attrs} data-t="{key}"{data}>{body}</{tag}>'


def own(key: str, texts: tuple[str, str, str], tag: str = "span", *, cls: str | None = None) -> str:
    """Content with its own three texts (a grammar point's description), switched like a label.
    `key` must be unique on the page and not a key of LABELS."""
    ui = _ui()
    ui.used[key] = texts
    attrs = f' class="{cls}"' if cls else ""
    return f'<{tag}{attrs} data-t="{key}">{escape(texts[ui.index], quote=False)}</{tag}>'


def tx(key: str, **args) -> str:
    """The label as plain text in the page's language (titles, attribute values); arguments are text."""
    return _fill(_template(key), args)


def ta(*pairs: tuple[str, str], **args) -> str:
    """` attr="…"` for each (attribute, label key) pair, marked so the switch can replace them;
    the arguments (plain text) are shared by the labels."""
    out = "".join(f' {attr}="{escape(tx(key, **args), quote=True)}"' for attr, key in pairs)
    out += f' data-ta="{"|".join(f"{attr}:{key}" for attr, key in pairs)}"'
    if args:
        out += f' data-aa="{escape(json.dumps(args, ensure_ascii=False), quote=True)}"'
    return out


def has(key: str) -> bool:
    return key in LABELS


def every(key: str, **args) -> list[str]:
    """The label in each language (plain text), in LANGS order, e.g. the page title for the switch."""
    row = LABELS[key]
    return [_fill(x, args) for x in row]


def labels_json() -> str:
    """The labels the page used, in all three languages, for the switch (site.js)."""
    data = {"langs": list(LANGS), "labels": _ui().used}
    return json.dumps(data, ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/")
