package com.szdict.core.api

/**
 * English → Chinese lookup (ECDICT, contract/SCHEMA.md `packs/english.db`, SRCH-024, ENT-150…).
 * The pack is optional: without it every English call answers empty and the app shows no English
 * section (GLB-035).
 */

/** One piece of an English card's definition line, in source order. */
sealed interface EnglishPart {
    /**
     * A part-of-speech or field marker as the source writes it (`n.`, `vt.`, `[医]`), shown as a small
     * outlined label (ENT-058). [key] is the label key the app localises ([EnglishMarkers]).
     */
    data class Marker(val raw: String, val key: String) : EnglishPart

    /**
     * A Chinese term: its own tap target. [lookup] is the text the term sheet looks up (brackets and
     * ellipses removed); [index] is the term's position among the card's terms (sheet arrows).
     */
    data class Term(val text: String, val lookup: String, val index: Int) : EnglishPart

    /** Between terms: `、` (a comma in the source) or `；` (a semicolon). */
    data class Separator(val text: String) : EnglishPart

    /** Anything else (Latin text, a bracketed note). */
    data class Plain(val text: String) : EnglishPart
}

/** One numbered definition line. */
data class EnglishLine(val parts: List<EnglishPart>)

/** Inflection codes of the source's `exchange` field. */
enum class EnglishForm(val code: Char, val label: String) {
    PAST('p', "past tense"),
    PAST_PARTICIPLE('d', "past participle"),
    PRESENT_PARTICIPLE('i', "present participle"),
    THIRD_PERSON('3', "third person singular"),
    PLURAL('s', "plural"),
    COMPARATIVE('r', "comparative"),
    SUPERLATIVE('t', "superlative"),
    ;

    companion object {
        fun of(code: Char): EnglishForm? = entries.firstOrNull { it.code == code }
        fun parse(codes: String?): List<EnglishForm> = codes.orEmpty().mapNotNull { of(it) }.distinct()
    }
}

/**
 * The redirect line of an English card (like a Chinese `variant of` header, ENT-047):
 * - [Kind.FORM_OF]: this headword is [forms] of [word] (`apples` → `Plural of apple`); [ownLines]
 *   tells whether the card's definitions are its own (`Also the past tense of seat`) or [word]'s;
 * - [Kind.HAS_FORM]: the searched [word] is [forms] of this headword (`bank`, searched as `banked`:
 *   `Its past tense and past participle: banked`).
 */
data class EnglishRedirect(val kind: Kind, val word: String, val forms: List<EnglishForm>, val ownLines: Boolean = true) {
    enum class Kind { FORM_OF, HAS_FORM }
}

/** An English card (SRCH-094 layout shared with Chinese cards, ENT-150). */
data class EnglishCard(
    /** `en.id`: lower is more useful. */
    val id: Int,
    /** The headword as the source spells it (`seat belt`, `Marcus`). */
    val headword: String,
    /** IPA without slashes; null when the source has none. */
    val ipa: String?,
    /** Frequency badge: 1 = Top 1k, 2 = Top 5k, 3 = Top 20k, 0 = none. */
    val band: Int,
    val lines: List<EnglishLine>,
    val redirect: EnglishRedirect?,
    /** The headword's own inflections (of the lemma when the card shows the lemma's lines). */
    val forms: List<Pair<EnglishForm, String>>,
    /** For a phrase: its words that are headwords themselves, in order (`seat`, `belt`). */
    val wordsWithin: List<String>,
) {
    /** Every Chinese term of the card, in order (the term sheet steps through them). */
    val terms: List<EnglishPart.Term> get() = lines.flatMap { l -> l.parts.filterIsInstance<EnglishPart.Term>() }

    /** One-line summary: the terms of the first line. */
    val gloss: String get() = lines.firstOrNull()?.parts?.joinToString("") {
        when (it) {
            is EnglishPart.Term -> it.text
            is EnglishPart.Separator -> it.text
            is EnglishPart.Plain -> it.text
            is EnglishPart.Marker -> ""
        }
    }.orEmpty().trim()
}

/** A matched English span of a passage: one headword covering [words] (TXT-090). UTF-16 offsets. */
data class EnglishSegment(val start: Int, val length: Int, val key: String, val words: List<EnglishWord>) {
    val end: Int get() = start + length

    /** The same segment [by] UTF-16 units later (passages joined from lines). */
    fun shifted(by: Int): EnglishSegment =
        if (by == 0) this else EnglishSegment(start + by, length, key, words.map { EnglishWord(it.start + by, it.length) })
}

/** One word of an English segment. */
data class EnglishWord(val start: Int, val length: Int) {
    val end: Int get() = start + length
}

/** The term sheet of a Chinese term in an English card (ENT-155): the normal lookup of the term's text. */
data class TermLookup(
    val term: String,
    /** Every entry spelled exactly like the term, all readings. */
    val exact: List<EntryCard>,
    /** Per character of the term: the words starting there within the term (not the whole term). */
    val groups: List<TermGroup>,
)

/** The phrases an English word is a word of (ENT-154 `Appears in`): [total] of them, [cards] the page asked for. */
data class EnglishContaining(val total: Int, val cards: List<EnglishCard>)

data class TermGroup(val character: String, val cards: List<EntryCard>)

/** Label keys of the markers (`contract/labels.json`-style keys localised by the app). */
object EnglishMarkers {
    private val POS = mapOf(
        "n" to "Noun", "v" to "Verb", "vt" to "Verb", "vi" to "Verb", "a" to "Adjective", "adj" to "Adjective",
        "adv" to "Adverb", "prep" to "Preposition", "conj" to "Conjunction", "pron" to "Pronoun", "int" to "Interjection",
        "interj" to "Interjection", "num" to "Numeral", "art" to "Article", "aux" to "Auxiliary verb", "abbr" to "Abbreviation",
        "pl" to "Plural",
    )
    private val FIELDS = mapOf(
        "医" to "Medicine", "计" to "Computing", "化" to "Chemistry", "网络" to "Internet", "电" to "Electrical", "经" to "Economics",
        "法" to "Law", "化工" to "Chemical engineering", "机" to "Mechanical", "物" to "Physics", "数" to "Mathematics",
        "生" to "Biology", "地" to "Geology", "地理" to "Geography", "天" to "Astronomy", "建" to "Architecture", "农" to "Agriculture",
        "军" to "Military", "海" to "Nautical", "航" to "Aviation", "体" to "Sport", "音" to "Music", "宗" to "Religion",
        "律" to "Law", "贸易" to "Trade", "经管" to "Management", "车辆" to "Vehicles", "矿" to "Mining", "冶" to "Metallurgy",
        "纺" to "Textiles", "动" to "Zoology", "植" to "Botany", "解" to "Anatomy", "药" to "Pharmacy", "心" to "Psychology",
        "语" to "Linguistics", "印" to "Printing", "林" to "Forestry", "水利" to "Hydraulics", "电子" to "Electronics",
        "无线电" to "Radio", "测" to "Surveying", "气" to "Meteorology", "石" to "Petroleum", "化学" to "Chemistry",
        "计算机" to "Computing", "医学" to "Medicine", "经济" to "Economics", "法律" to "Law", "生物" to "Biology",
        "军事" to "Military", "体育" to "Sport", "音乐" to "Music", "宗教" to "Religion", "建筑" to "Architecture",
    )

    /** The label key of a source marker (`n.` → `Noun`, `[医]` → `Medicine`), or the marker itself. */
    fun keyOf(raw: String): String {
        val t = raw.trim()
        if (t.startsWith("[") && t.endsWith("]")) return FIELDS[t.substring(1, t.length - 1)] ?: t.substring(1, t.length - 1)
        return POS[t.removeSuffix(".").lowercase()] ?: t
    }

    fun isPos(token: String): Boolean = token.removeSuffix(".").lowercase() in POS
}
