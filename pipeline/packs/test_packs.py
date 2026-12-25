"""Checks on the built packs. Build first (`uv run pipeline/packs/build_packs.py`), then:

    uv run --with pytest pytest pipeline/packs/test_packs.py
"""
import json
import re
import sqlite3
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]
PACKS = ROOT / "pipeline" / "out" / "packs"


def _db(name):
    path = PACKS / name
    if not path.exists():
        pytest.skip(f"{name} not built")
    return sqlite3.connect(f"file:{path}?mode=ro", uri=True)


def _varints(blob):
    out, n, shift = [], 0, 0
    for b in blob:
        n |= (b & 0x7F) << shift
        shift += 7
        if not b & 0x80:
            out.append(n)
            n, shift = 0, 0
    assert shift == 0, "truncated varint"
    return out


def _examples(db, word):
    row = db.execute("SELECT ids FROM word_sentences WHERE word = ?", (word,)).fetchone()
    assert row, f"no sentences for {word}"
    ids = _varints(row[0])
    assert 0 < len(ids) <= 20 and len(set(ids)) == len(ids)
    rows = [db.execute("SELECT zh, zh_alt, en FROM sentence WHERE id = ?", (i,)).fetchone() for i in ids]
    assert all(rows), "index points at a missing sentence"
    return rows


@pytest.mark.parametrize("word", ["你好", "研究"])
def test_mandarin_sentences(word):
    db = _db("sentences.db")
    rows = _examples(db, word)
    for zh, zh_alt, en in rows:
        assert word in zh and zh_alt and en
    # ranked: the top example is a short one, and the list is not longest-first
    lengths = [len(zh) for zh, _, _ in rows]
    assert lengths[0] <= 12
    assert lengths[0] == min(lengths[:5])


def test_mandarin_scripts_and_standalone_first():
    db = _db("sentences.db")
    # 研究 standalone before 研究 inside 研究生 / 研究所
    zhs = [zh for zh, _, _ in _examples(db, "研究")]
    inside = [i for i, zh in enumerate(zhs) if "研究生" in zh or "研究所" in zh or "研究员" in zh]
    plain = [i for i in range(len(zhs)) if i not in inside]
    assert plain and (not inside or min(inside) > min(plain))
    # zh simplified, zh_alt traditional
    zh, zh_alt, _ = next(r for r in _examples(db, "说") if "说" in r[0])
    assert "說" in zh_alt and "說" not in zh
    assert db.execute("PRAGMA user_version").fetchone()[0] == 1


def test_cantonese_sentences():
    db = _db("sentences-yue.db")
    rows = _examples(db, "唔")
    assert all("唔" in zh and en for zh, _, en in rows)
    assert all(len(zh) <= 20 for zh, _, _ in rows)
    zh, zh_alt, _ = _examples(db, "聽日")[0]
    assert "聽日" in zh and "听日" in zh_alt


def _decomp(db, ch):
    row = db.execute(
        "SELECT ids, parts, radical, strokes, name, svg, matches FROM decomp WHERE ch = ?", (ch,)
    ).fetchone()
    assert row, f"no decomposition row for {ch}"
    return dict(zip(("ids", "parts", "radical", "strokes", "name", "svg", "matches"), row))


def test_decomposition_keoi_matches_seven_stroke_form():
    assert _decomp(_db("decomposition.db"), "佢")["strokes"] == 7


def test_decomposition_matches_documented_biang_forms():
    db = _db("decomposition.db")
    assert _decomp(db, "𰻞")["strokes"] == 57
    assert _decomp(db, "𰻝")["strokes"] == 42
    assert _decomp(db, "〇")["strokes"] == 1
    assert _decomp(db, "𮉦")["strokes"] == 9
    assert _decomp(db, "𮴿")["strokes"] == 10


def test_decomposition_hao():
    db = _db("decomposition.db")
    hao = _decomp(db, "好")
    assert hao["ids"] == "⿰女子"
    assert json.loads(hao["parts"]) == ["女", "子"]
    assert hao["radical"] == "女" and hao["strokes"] == 6
    assert _decomp(db, "女")["name"] == "woman"
    assert _decomp(db, "氵")["name"].startswith("water")


OPERATORS = "⿰⿱⿲⿳⿴⿵⿶⿷⿸⿹⿺⿻⿼⿽⿾⿿㇯"


def _leaves(part):
    """Leaf components of a part: itself, or the leaves of a nested IDS written inline."""
    if part[0] not in OPERATORS:
        return [part]
    import re
    return [t for t in re.findall(r"&[^;]*;|.", part) if t not in OPERATORS]


def test_decomposition_recurses_to_roots():
    db = _db("decomposition.db")

    def walk(ch, path=()):
        assert ch not in path, f"cycle at {ch}"
        row = _decomp(db, ch)
        parts = json.loads(row["parts"])
        if not parts:
            assert row["ids"] == ""
            return {ch}
        assert row["ids"][0] in OPERATORS
        assert row["ids"] == row["ids"][0] + "".join(parts)
        roots = set()
        for part in parts:
            for leaf in _leaves(part):
                if leaf != "？":
                    roots |= walk(leaf, path + (ch,))
        return roots

    ni = _decomp(db, "你")
    assert json.loads(ni["parts"]) == ["亻", "尔"]
    roots = walk("你")
    assert "亻" in roots and "小" in roots
    assert walk("想") == {"木", "目", "心"}
    for ch in "說说龍龙麵鬱樂我":
        walk(ch)


def test_decomposition_prefers_encoded_sequences_with_the_radical():
    """我 is ⿻⿱㇒扌{97} in IDS.TXT's regional sequence; its alternative 〾⿰⿱㇒扌戈 (the hand
    written as 手) has every part encoded and holds the radical 戈, so it is the one stored."""
    db = _db("decomposition.db")
    wo = _decomp(db, "我")
    assert json.loads(wo["parts"]) == ["手", "戈"] and wo["radical"] == "戈"
    for ch, parts in {"会": ["𠆢", "云"], "在": ["才", "土"], "岛": ["鸟", "山"], "街": ["行", "圭"]}.items():
        assert json.loads(_decomp(db, ch)["parts"]) == parts, ch
    # No unencoded part where the preferred sequence was complete (好, 你 unchanged).
    assert json.loads(_decomp(db, "你")["parts"]) == ["亻", "尔"]
    # The reverse index follows the stored sequences.
    for part in ("手", "戈"):
        chars = db.execute("SELECT chars FROM part_of WHERE part = ?", (part,)).fetchone()[0]
        assert "我" in chars
    assert "我" not in (db.execute("SELECT chars FROM part_of WHERE part = '&U-i097;'").fetchone() or [""])[0]


def test_decomposition_radical_forms():
    db = _db("decomposition.db")
    forms = set(db.execute("SELECT form, radical FROM radical_form"))
    assert {("亻", "人"), ("扌", "手"), ("月", "肉"), ("阝", "邑"), ("阝", "阜"), ("耂", "老")} <= forms
    assert not any(f == r for f, r in forms)


def test_decomposition_follows_the_stroke_library():
    """The parts and stroke count of a drawn character are the library's, and each part lists it under Appears in."""
    db = _db("decomposition.db")
    lists = {part: set(chars) for part, chars in db.execute("SELECT part, chars FROM part_of")}
    rows = {ch: (ids, n) for ch, ids, n in db.execute("SELECT ch, ids, strokes FROM decomp")}
    table = (ROOT / "pipeline/strokes/parts.tsv").read_text(encoding="utf-8").splitlines()
    drawn = [line.split("\t") for line in table if not line.startswith("#")]
    assert len(drawn) > 24000
    for ch, count, ids in drawn:
        assert rows[ch] == (ids, int(count)), ch
        for part in _leaves(ids) if ids else ():
            assert part == "？" or ch in lists[part], (ch, part)
    # nothing installed reads strokes per part from this pack any more; the column stays for older versions
    assert db.execute("SELECT count(*) FROM decomp WHERE matches IS NOT NULL").fetchone()[0] == 0


def test_every_headword_character_is_drawn():
    """The words' simplified side is partly derived (Unihan variants), so it can hold characters no source file lists."""
    drawn = {line.split("\t")[0] for line in
             (ROOT / "pipeline/strokes/parts.tsv").read_text(encoding="utf-8").splitlines() if not line.startswith("#")}
    missing = set()
    for name in ("mandarin.db", "cantonese.db"):
        path = PACKS.parent / name
        if not path.exists():
            pytest.skip(f"{name} not built")
        with sqlite3.connect(f"file:{path}?mode=ro", uri=True) as db:
            for pair in db.execute("SELECT trad, simp FROM entry"):
                missing.update(c for word in pair for c in word or "" if c not in drawn and
                               (0x3400 <= ord(c) <= 0x9FFF or 0xF900 <= ord(c) <= 0xFAFF or ord(c) >= 0x20000))
    assert not missing, "no drawing: " + "".join(sorted(missing))


def test_audio_catalogue():
    cat_path = PACKS / "audio" / "catalog.json"
    if not cat_path.exists():
        pytest.skip("audio not built")
    cat = json.loads(cat_path.read_text(encoding="utf-8"))
    cmn, yue = cat["mandarin"], cat["cantonese"]
    assert {"ni3", "hao3", "lv4"} <= set(cmn["syllable_keys"])
    assert "peng2_you5" in cmn["word_keys"]
    assert "gaa3" in yue["syllable_keys"]
    for lang, field, keys in (
        (cmn, "syllables", ["ni3", "hao3"]),
        (cmn, "words", ["peng2_you5"]),
        (yue, "syllables", ["gaa3"]),
    ):
        for key in keys:
            f = PACKS / "audio" / lang[field] / f"{key}.{lang['ext']}"
            assert f.is_file() and f.stat().st_size > 500, f
    # every catalogued key has its file, and nothing else is in the folders
    for lang, field, kfield in (
        (cmn, "syllables", "syllable_keys"), (cmn, "words", "word_keys"), (yue, "syllables", "syllable_keys")
    ):
        on_disk = sorted(p.stem for p in (PACKS / "audio" / lang[field]).iterdir())
        assert on_disk == sorted(lang[kfield])
        assert all(k == k.lower() and ":" not in k and "ü" not in k for k in on_disk)


def test_cantonese_clips_are_the_syllables_entries_read():
    from build_packs import cantonese_syllables
    if not (PACKS / "audio" / "catalog.json").exists() or not (PACKS.parent / "cantonese.db").exists():
        pytest.skip("audio or dataset not built")
    clips = set(json.loads((PACKS / "audio" / "catalog.json").read_text("utf-8"))["cantonese"]["syllable_keys"])
    needed = cantonese_syllables()
    assert clips <= needed
    assert len(clips & needed) / len(needed) > 0.95, sorted(needed - clips)


def test_unicode_radical_lookup():
    db = _db("decomposition.db")
    groups = dict(db.execute("SELECT number,chars FROM radical_index"))
    assert set(groups) == set(range(1, 215))
    assert all(chars == "".join(sorted(set(chars))) for chars in groups.values())
    aliases = set(db.execute("SELECT form,number FROM radical_alias"))
    assert {("衣", 145), ("衤", 145), ("刀", 18), ("阝", 170), ("阝", 163), ("门", 169), ("門", 169)} <= aliases
    assert "初" in groups[18] and "初" in groups[145]
    assert db.execute("SELECT radical FROM decomp WHERE ch='初'").fetchone() == ("刀",)
    # Every displayed heading remains a lookup path, including normalized forms.
    for ch, radical in db.execute("SELECT ch,radical FROM decomp WHERE radical IS NOT NULL"):
        assert any(ch in groups[n] for form, n in aliases if form == radical), (ch, radical)


def test_animation_coverage_and_unihan_metadata():
    db = _db("decomposition.db")
    for ch, ids in zip("⺮楱榍毄碹舯龺", ["", "⿰木奏", "⿰木屑", "⿰軎殳", "⿰石宣", "⿰舟中", "⿱十早"]):
        assert _decomp(db, ch)["ids"] == ids
    gloss, variants = db.execute("SELECT definition, traditional FROM character_info WHERE ch='钟'").fetchone()
    assert gloss == "clock; bell"
    assert set(json.loads(variants)) == {"鍾", "鐘"}
    assert not db.execute("SELECT ch FROM character_info EXCEPT SELECT ch FROM decomp").fetchall()
    for ch, simp, trad in db.execute("SELECT ch, simplified, traditional FROM character_info"):
        for items in map(json.loads, (simp, trad)):
            assert ch not in items and len(set(items)) == len(items) and all(len(c) == 1 for c in items)


# --------------------------------------------------------------------------------------
# packs/english.db (contract/SCHEMA.md "packs/english.db", DATA-174...DATA-179, PIPE-067)
# --------------------------------------------------------------------------------------

import sys  # noqa: E402

sys.path.insert(0, str(Path(__file__).resolve().parent))
import english  # noqa: E402
import english_pack  # noqa: E402


@pytest.mark.parametrize("raw, key", [
    ("Seat-Belt", "seat belt"),
    ("seat belt", "seat belt"),
    ("rock ’n’ roll", "rock 'n' roll"),
    ("rock `n` roll", "rock 'n' roll"),
    ("  Café \t au   lait ", "café au lait"),
    ("x--ray", "x ray"),
    ("covid-19", "covid-19"),
    ("-ism", "-ism"),
    ("ﬁne", "fine"),  # NFKC
])
def test_english_key(raw, key):
    assert english.norm_key(raw) == key


@pytest.mark.parametrize("raw, ipa", [
    ("'æplz", "ˈæplz"),
    (",skrɑ:vən'hɑ:ɡə", "ˌskrɑːvənˈhɑːɡə"),
    ("әˈbaʊt", "əˈbaʊt"),
    ("/bæŋk/", "bæŋk"),
    ("", None),
])
def test_english_phonetic(raw, ipa):
    assert english.norm_phon(raw) == ipa


def test_english_lines_and_scores():
    assert english.translation_lines("n. 银行, 堤, 岸\\n\\n [医] 库 \\r") == ["n. 银行, 堤, 岸", "[医] 库"]
    assert english.parse_exchange("0:bank/1:dp/p:banked") == {"0": "bank", "1": "dp", "p": "banked"}
    assert english.order_codes("dp") == "pd" and english.order_codes("s3") == "3s"
    assert english.phrase_score("bank", 5.0) == 5.0
    assert english.phrase_score("seat belt", 4.0) == pytest.approx(2.8)
    assert english.phrase_score("in the", 4.0) == pytest.approx(0.8)
    assert english.phrase_score("a b c d", 1.0) == 0.3       # the floor for a seen phrase
    assert english.phrase_score("never seen", 0.0) == 0.0
    assert [english.band(r) for r in (None, 1, 1000, 1001, 5000, 20000, 20001)] == [0, 1, 1, 2, 2, 3, 0]


@pytest.mark.parametrize("word, code, rule, form", [
    ("bank", "p", 0, "banked"), ("like", "p", 1, "liked"), ("try", "d", 2, "tried"), ("stop", "p", 3, "stopped"),
    ("bank", "i", 0, "banking"), ("like", "i", 1, "liking"), ("stop", "i", 3, "stopping"),
    ("bank", "s", 0, "banks"), ("box", "3", 1, "boxes"), ("city", "s", 2, "cities"),
    ("tall", "r", 0, "taller"), ("large", "t", 1, "largest"), ("happy", "r", 2, "happier"), ("big", "t", 3, "biggest"),
])
def test_english_regular_forms(word, code, rule, form):
    """The app has the same rules and cases (EnglishPackTest.regularFormsFollowTheRules)."""
    assert english_pack.regular_forms(word, code)[rule] == form
    assert word in english_pack.stems(form)
    assert (code, form) in english_pack.decode_forms(word, f"{code}{rule}")


def test_english_clean_up():
    assert english.clean_lines(["n. 银行, 银行, 堤"]) == ["n. 银行, 堤"]


def _english():
    db = _db("english.db")
    return db, english_pack.EnglishReader(db)


def _en(reader, word):
    found = [e for e in reader.headwords(english.norm_key(word)) if e.word == word]
    assert found, f"{word} is not in the pack"
    return found[0]


def test_english_bank():
    db, reader = _english()
    bank = _en(reader, "bank")
    assert bank.band == 1 and bank.phon == "bæŋk"
    assert {("p", "banked"), ("d", "banked"), ("i", "banking"), ("s", "banks")} <= set(bank.forms)
    assert bank.lines[0] == "n. 银行, 堤, 岸"


def test_english_banked_is_a_headword_and_a_form():
    _db_, reader = _english()
    banked = _en(reader, "banked")
    assert banked.forms == () and banked.lines[0].startswith("a. ")
    assert [(e.word, codes) for e, codes in reader.lemmas("banked")] == [("bank", "pd")]


@pytest.mark.parametrize("form, head, codes", [
    ("apples", "apple", "s"), ("went", "go", "p"), ("children", "child", "s"), ("better", "good", "r"),
    ("stopped", "stop", "pd"), ("cities", "city", "s")])
def test_english_inflected_forms(form, head, codes):
    _db_, reader = _english()
    assert (head, codes) in [(e.word, c) for e, c in reader.lemmas(form)]


def test_english_reviewed_words_and_merged_spellings():
    _db_, reader = _english()
    for word in ("social media", "WeChat", "blockchain", "cryptocurrency", "chatbot", "QR code"):
        assert _en(reader, word).lines
    assert len(reader.headwords("seat belt")) == 1


def test_english_order_meta_and_audio_list():
    db, reader = _english()
    meta = dict(db.execute("SELECT key, value FROM meta"))
    n = int(meta["entry_count"])
    assert meta["licence"] == "MIT" and "Linwei" in meta["attribution"]
    assert len(meta["source_commit"]) == 40 and meta["rank_source"].startswith("wordfreq ")
    assert db.execute("SELECT count(*), min(id), max(id) FROM en").fetchone() == (n, 0, n - 1)
    assert english.gzip_size(PACKS / "english.db") <= english.BUDGET_BYTES
    assert db.execute("PRAGMA page_size").fetchone()[0] == 4096
    # ids follow the keys; `use` orders by usefulness: the ranked core words lead
    keys = [k for (k,) in db.execute("SELECT key FROM en ORDER BY id")]
    assert keys == sorted(keys)
    assert {"the", "be", "of"} <= set(reader.most_useful(80))
    # every body decodes, no empty lines, every entry has Chinese
    seen = 0
    for (blob,) in db.execute("SELECT data FROM body ORDER BY block"):
        for text in english_pack.inflate(blob, reader.zdict).split("\0"):
            seen += 1
            assert text and "" not in text.split("\n")
            assert any("\u3007" <= c for c in text), text
    assert seen == n
    words = (PACKS / "en" / "audio-words.txt").read_text("utf-8").split("\n")
    assert words[-1] == "" and len(words) - 1 == n
    assert set(words[:200]) & set(reader.most_useful(200)) and "the" in words[:5]
    # every listed form names a headword, and none is stored that the ending already gives
    assert db.execute("SELECT count(*) FROM en_form WHERE head NOT IN (SELECT key FROM en)").fetchone()[0] == 0


# ------------------------------------------------------------------------------------------------
# packs/grammar.db (contract/SCHEMA.md "packs/grammar.db", DATA-217...DATA-219, PIPE-083)
# ------------------------------------------------------------------------------------------------
import grammar  # noqa: E402

WORDS = grammar.Words([("把", "把", "ba3", "00" * 8), ("女兒", "女儿", "nü3 er2", "11" * 8),
                       ("王", "王", "Wang2", "22" * 8), ("王", "王", "wang2", "33" * 8)])


def test_grammar_runs():
    out = grammar.runs("Use **{{word|把|把|ba3}} + noun**, *not* https://a.example/x.", WORDS, "t")
    assert out == [{"t": "Use "}, {"w": "把", "h": "把", "k": "00" * 8, "s": 1}, {"t": " + noun", "s": 1}, {"t": ", "},
                   {"t": "not", "s": 2}, {"t": " "}, {"t": "a.example", "u": "https://a.example/x"}, {"t": "."}]
    # Nested emphasis closes one marker at a time; a full-width plus is a plain one.
    assert grammar.runs("***never** do* A ＋ B", WORDS, "t") == [
        {"t": "never", "s": 3}, {"t": " do", "s": 2}, {"t": " A + B"}]


def test_grammar_word_keys():
    assert WORDS.key("女儿", "女兒", "nu:3 er2") == "11" * 8          # every spelling of ü
    assert WORDS.key("王", "王", "Wang2") == "22" * 8 and WORDS.key("王", "王", "wang2") == "33" * 8
    assert WORDS.key("把", "把", "ba4") is None
    with pytest.raises(grammar.GrammarError):
        grammar.runs("{{word|没有的|沒有的|mei2 you3 de5}}", WORDS, "t")


@pytest.mark.parametrize("text,pattern", [
    ("Subject + 把 + Object + Verb", True), ("Receiver + 被 + The Doer + Verb", True), ("虽然 ⋯⋯ ，但是 ⋯⋯", True),
    ("x 点 y 分", True), ("This one is often used with Verb + 过.", False), ("吗 is a question particle", False),
    ("standing + eat = eating while standing", False),
])
def test_grammar_structure_lines(text, pattern):
    assert grammar.is_pattern(text) is pattern


SENTENCES = grammar.Sentences([
    ("從來", "从来", "cong2 lai2", "a1"), ("他", "他", "ta1", "a2"), ("好", "好", "hao3", "a3"), ("好", "好", "hao4", "a4"),
    ("學", "学", "xue2", "a5"), ("你", "你", "ni3", "a6"), ("你們", "你们", "ni3 men5", "a7"), ("一起", "一起", "yi1 qi3", "a8"),
    ("別", "别", "bie2", "a9"), ("別", "别", "Bie2", "b1"), ("王", "王", "Wang2", "b2"), ("王", "王", "wang2", "b3"),
    ("先生", "先生", "xian1 sheng5", "b4"), ("問", "问", "wen4", "b5"), ("來", "来", "lai2", "b6"), ("們", "们", "men5", "b7"),
    ("二十", "二十", "er4 shi2", "b8"), ("歲", "岁", "sui4", "b9"),
], frozenset({"er", "shi", "si"}), {"你们": 90, "你": 100, "好": 100, "来": 50})


@pytest.mark.parametrize("simp,trad,pinyin,words", [
    ("他从来好学。", "他從來好學。", "Tā cónglái hào xué.", [(0, 1, "a2"), (1, 2, "a1"), (3, 1, "a4"), (4, 1, "a5")]),   # hào, not hǎo
    ("问问他！", "問問他！", "Wènwen tā!", [(0, 2, None), (2, 1, "a2")]),                       # a word without an entry stays one word
    ("一起来", "一起來", "yìqǐ lái", [(0, 2, "a8"), (2, 1, "b6")]),                             # 一 changes its tone
    ("你们好", "你們好", "Nǐ men hǎo", [(0, 2, "a7"), (2, 1, "a3")]),                           # syllables written apart
    ("别来", "別來", "Bié lái", [(0, 1, "a9"), (1, 1, "b6")]),                                  # the capital of a sentence, not a surname
    ("王先生好", "王先生好", "Wáng xiānsheng hǎo", [(0, 1, "b2"), (1, 2, "b4"), (3, 1, "a3")]),
    ("B：他24岁", "B：他24歲", "Tā èrshí-sì suì", [(2, 1, "a2"), (5, 1, "b9")]),                # a speaker, a number
    ("他好", "他好", "Tā hǎo ma", None),
])
def test_grammar_sentence_words(simp, trad, pinyin, words):
    assert SENTENCES.words(simp, trad, pinyin) == words


def _grammar():
    db = _db("grammar.db")
    return db, db.execute("SELECT dict FROM body_dict").fetchone()[0]


def test_grammar_pack_is_complete():
    db, zdict = _grammar()
    levels = dict(db.execute("SELECT level, count(*) FROM point GROUP BY level"))
    assert levels == {1: 70, 2: 78, 3: 96, 4: 95, 5: 70, 6: 50, 7: 134}
    lessons = {r[0] for r in db.execute("SELECT id FROM lesson")}
    assert not db.execute("SELECT key FROM word_lesson EXCEPT SELECT key FROM word").fetchall()
    for table in ("point_lesson", "word_lesson"):
        assert {r[0] for r in db.execute(f"SELECT lesson FROM {table}")} <= lessons
    numbers = db.execute("SELECT max(id) FROM sentence_word").fetchone()[0]
    total = found = 0
    for lesson, slug, body in db.execute("SELECT id, slug, body FROM lesson"):
        assert re.fullmatch(r"[a-z0-9]{6}", lesson) and re.fullmatch(r"[a-z0-9]+(-[a-z0-9]+)*", slug), (lesson, slug)
        b = json.loads(grammar.inflate(body, zdict))
        assert b["x"] and b["src"], lesson
        assert set(b["see"]) <= lessons, lesson
        for x in b["ex"] + [x for block in b["x"] if block["b"] == "ex" and not block.get("bad") for x in block["x"]]:
            at = 0
            for gap, n, number in zip(*[iter(x[4])] * 3):
                assert gap >= 0 and n > 0 and number <= numbers, (lesson, x)
                at += gap + n
                total += 1
                found += number > 0
            assert at <= len(x[0]) == len(x[1]), (lesson, x)
        text = json.dumps(b, ensure_ascii=False)
        assert not re.search(r"\*\*|\{\{|\]\(|</?[a-z]+>", text), lesson      # no markup left
    assert total > 60_000 and found / total > 0.99      # a tap on a word of a sentence opens its entry (ENT-161)


def test_grammar_has_no_lesson_written_by_ai():
    lesson = {"lesson_id": "aaaaa1", "author": "Original editorial draft • Some model",
              "source": {"licence": "CC-BY-4.0", "licence_note": "", "url": "https://a.example"}}
    with pytest.raises(grammar.GrammarError):
        grammar.source_runs(lesson, WORDS)
    lessons, _, _ = grammar.load(Path(grammar.__file__).resolve().parents[1] / "sources-pinned" / "grammar")
    assert not [s["lesson_id"] for s in lessons if s["author"].startswith("Original editorial draft")]


def test_grammar_words_are_flagged_in_the_dataset():
    db, _ = _grammar()
    main = PACKS.parent / "mandarin.db"
    if not main.exists():
        pytest.skip("no mandarin.db")
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    from szdict.enc import NATURAL_COLUMNS, natural_key_of
    flagged = {natural_key_of(*r) for r in sqlite3.connect(main).execute(f"SELECT {NATURAL_COLUMNS} FROM entry WHERE flags & 256")}
    assert flagged == {bytes(k) for (k,) in db.execute("SELECT DISTINCT key FROM word_lesson")}


def test_grammar_words_are_flagged_in_cantonese():
    """Every taught word has a Cantonese entry with the flag, and only taught words have it (DATA-219)."""
    db, _ = _grammar()
    main = PACKS.parent / "cantonese.db"
    if not main.exists():
        pytest.skip("no cantonese.db")
    flagged = set(sqlite3.connect(main).execute("SELECT simp, trad FROM entry WHERE flags & 256"))
    assert flagged == set(db.execute("SELECT hans, hant FROM word"))
