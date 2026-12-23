"""Checks on the built packs. Build first (`uv run pipeline/packs/build_packs.py`), then:

    uv run --with pytest pytest pipeline/packs/test_packs.py
"""
import json
import re
import sqlite3
from pathlib import Path

import pytest

PACKS = Path(__file__).resolve().parents[1] / "out" / "packs"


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
    matches = json.loads(hao["matches"])
    assert len(matches) == hao["strokes"]
    assert matches == [[0], [0], [0], [1], [1], [1]]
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


def test_decomposition_matches_are_valid_paths():
    """A match path walks slots: through nested IDS inline, then into the part's own row."""
    db = _db("decomposition.db")
    import re
    ids_of = {}

    def tree(ids):
        toks = re.findall(r"&[^;]*;|.", ids)
        pos = 0

        def node():
            nonlocal pos
            t = toks[pos]
            pos += 1
            if t in OPERATORS:
                return [node() for _ in range(3 if t in "⿲⿳" else 1 if t in "⿾⿿" else 2)]
            return t

        return node()

    def kids(node):
        if isinstance(node, list):
            return node
        if node not in ids_of:
            row = db.execute("SELECT ids FROM decomp WHERE ch = ?", (node,)).fetchone()
            ids_of[node] = tree(row[0]) if row and row[0] else []
        return ids_of[node]

    n = 0
    for ch, matches in db.execute("SELECT ch, matches FROM decomp WHERE matches IS NOT NULL"):
        n += 1
        for path in json.loads(matches):
            cur = ch
            for idx in path or ():
                assert idx < len(kids(cur)), (ch, path)
                cur = kids(cur)[idx]
    assert n > 5000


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


def _english():
    db = _db("english.db")
    zdict = db.execute("SELECT dict FROM body_dict WHERE id = 1").fetchone()[0]
    return db, zdict


def _en(db, word):
    row = db.execute("SELECT id, word, rank, band, phon, pos, forms, lemma, lemma_forms, body "
                     "FROM en WHERE word = ?", (word,)).fetchone()
    assert row, f"{word} is not in the pack"
    return dict(zip(("id", "word", "rank", "band", "phon", "pos", "forms", "lemma", "lemma_forms", "body"), row))


def test_english_bank():
    db, zdict = _english()
    bank = _en(db, "bank")
    assert bank["band"] == 1 and bank["rank"] <= 1000 and bank["phon"] == "bæŋk"
    assert "p:banked" in bank["forms"] and "d:banked" in bank["forms"] and "i:banking" in bank["forms"]
    assert bank["pos"] and "n:" in bank["pos"]
    lines = english.inflate(bank["body"], zdict).split("\n")
    assert lines[0] == "n. 银行, 堤, 岸"
    keys = db.execute("SELECT kind, id, form FROM en_key WHERE key = 'bank'").fetchall()
    assert (0, bank["id"], None) in keys


def test_english_banked_is_a_headword_and_a_form():
    db, zdict = _english()
    bank, banked = _en(db, "bank"), _en(db, "banked")
    assert banked["lemma"] == "bank" and banked["lemma_forms"] == "pd"
    assert banked["forms"] is None  # its own spurious p:banked is dropped
    rows = set(db.execute("SELECT kind, id, form FROM en_key WHERE key = 'banked'").fetchall())
    assert (0, banked["id"], None) in rows
    assert (1, bank["id"], "pd") in rows
    assert english.inflate(banked["body"], zdict).startswith("a. ")


def test_english_plural_and_phrase():
    db, _ = _english()
    apples = _en(db, "apples")
    assert apples["lemma"] == "apple" and apples["lemma_forms"] == "s"
    apple = _en(db, "apple")
    assert ("s",) in db.execute("SELECT form FROM en_key WHERE key = 'apples' AND kind = 1 AND id = ?",
                                (apple["id"],)).fetchall()
    seat = _en(db, "seat belt")
    assert db.execute("SELECT 1 FROM en_key WHERE key = 'seat belt' AND kind = 0 AND id = ?",
                      (seat["id"],)).fetchone()


def test_english_order_meta_and_audio_list():
    db, zdict = _english()
    meta = dict(db.execute("SELECT key, value FROM meta"))
    n = int(meta["entry_count"])
    assert meta["licence"] == "MIT" and "Linwei" in meta["attribution"]
    assert len(meta["source_commit"]) == 40 and meta["rank_source"].startswith("wordfreq ")
    assert db.execute("SELECT count(*), min(id), max(id) FROM en").fetchone() == (n, 1, n)
    assert int(meta["gzip_bytes"]) <= int(meta["download_budget_bytes"]) == 20_000_000
    assert int(meta["installed_bytes"]) == (PACKS / "english.db").stat().st_size
    assert db.execute("PRAGMA page_size").fetchone()[0] == 4096
    # most useful first: the ranked core words lead
    first = [w for (w,) in db.execute("SELECT word FROM en ORDER BY id LIMIT 50")]
    assert "the" in first[:5]
    assert _en(db, "bank")["id"] < 2000
    # every body decodes, no English definitions, no empty lines
    for (body,) in db.execute("SELECT body FROM en ORDER BY id LIMIT 2000"):
        text = english.inflate(body, zdict)
        assert text and "" not in text.split("\n")
    words = (PACKS / "en" / "audio-words.txt").read_text("utf-8").split("\n")
    assert words[-1] == "" and len(words) - 1 == n
    assert words[:3] == [w for (w,) in db.execute("SELECT word FROM en ORDER BY id LIMIT 3")]
    # every kind-1 key points at a row in the pack and is not the row's own headword
    assert db.execute("SELECT count(*) FROM en_key k LEFT JOIN en e ON e.id = k.id WHERE e.id IS NULL").fetchone()[0] == 0
    assert db.execute("SELECT count(*) FROM en_key WHERE kind = 1 AND (form IS NULL OR form = '')").fetchone()[0] == 0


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
    assert not db.execute("SELECT id FROM point WHERE id NOT IN (SELECT point FROM point_lesson)").fetchall()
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


def test_grammar_words_are_flagged_in_the_dataset():
    db, _ = _grammar()
    main = PACKS.parent / "mandarin.db"
    if not main.exists():
        pytest.skip("no mandarin.db")
    flagged = {bytes(k) for (k,) in sqlite3.connect(main).execute("SELECT natural_key FROM entry WHERE flags & 256")}
    assert flagged == {bytes(k) for (k,) in db.execute("SELECT DISTINCT key FROM word_lesson")}


def test_grammar_words_are_flagged_in_cantonese():
    """Every taught word has a Cantonese entry with the flag, and only taught words have it (DATA-219)."""
    db, _ = _grammar()
    main = PACKS.parent / "cantonese.db"
    if not main.exists():
        pytest.skip("no cantonese.db")
    flagged = set(sqlite3.connect(main).execute("SELECT simp, trad FROM entry WHERE flags & 256"))
    assert flagged == set(db.execute("SELECT hans, hant FROM word"))
