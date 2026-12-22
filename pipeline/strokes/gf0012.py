"""GF 0012 reference for offline comparisons only. No app or pack build depends on it."""
import csv
import hashlib
from pathlib import Path

TABLE = Path(__file__).resolve().parents[1] / "data/gf0012/radicals.csv"
SHA256 = "3ac16280053a58fc1425aecd4c1144d93ebf7672344884fd854e7a47e2984e2d"

# Written forms used only to classify comparison results. Never infer these from classification alone
# (e.g. 二 is indexed under 一). Preserve the distinction between 月 and 肉.
FORMS = {
    "丨": "亅", "乛": "乙乚⺄", "卜": "⺊", "八": "丷", "人": "亻𠆢",
    "卩": "㔾", "刀": "刂⺈", "土": "士", "艹": "艸", "尢": "兀尣",
    "小": "⺌", "夂": "夊", "丬": "爿", "门": "門", "辶": "辵⻌⻍⻎", "彐": "彑",
    "己": "已巳", "飞": "飛", "马": "馬", "王": "玉", "无": "旡", "韦": "韋",
    "犬": "犭", "歹": "歺", "车": "車", "攴": "攵", "日": "曰", "贝": "貝",
    "水": "氵氺", "见": "見", "牛": "牜", "手": "扌", "长": "長镸", "爪": "爫",
    "风": "風", "火": "灬", "户": "戶戸", "心": "忄⺗", "毋": "母", "示": "礻",
    "龙": "龍", "罒": "网⺳", "鸟": "鳥", "老": "耂", "覀": "襾西", "页": "頁",
    "虍": "虎", "肉": "⺼", "竹": "⺮𥫗", "齐": "齊", "衣": "衤", "聿": "肀",
    "糸": "糹纟", "麦": "麥", "卤": "鹵", "足": "𧾷", "龟": "龜", "言": "讠訁",
    "青": "靑", "齿": "齒", "黾": "黽", "金": "钅釒", "鱼": "魚", "食": "饣飠",
    "黄": "黃",
}


def load():
    data = TABLE.read_bytes()
    if hashlib.sha256(data).hexdigest() != SHA256:
        raise ValueError("GF 0012 transcription changed. Verify against the scan before repinning.")
    rows = csv.DictReader(data.decode("utf-8").splitlines())
    result, headings = {}, {}
    for cp, row in enumerate(rows, 0x4E00):
        ch, radical = row["character"], row["radical"]
        number = int(row["gf_number"])
        if (ch != chr(cp) or row["codepoint"] != f"U+{cp:04X}" or len(radical) != 1
                or not 127 <= int(row["appendix_pdf_page"]) <= 236
                or headings.setdefault(number, radical) != radical):
            raise ValueError(f"Invalid GF 0012 entry at U+{cp:04X}")
        result[ch] = radical
    if (len(result) != 20902 or set(headings) != set(range(1, 202))
            or len(set(headings.values())) != 201
            or any(result.get(r, r) != r for r in headings.values())):
        raise ValueError("Incomplete GF 0012 table")
    return result
