package com.szdict.core.api

/*
 * HSK grammar points and the lessons that teach them (contract/SCHEMA.md `packs/grammar.db`,
 * HSK-100…, ENT-160…). Lessons teach Mandarin; both dictionaries offer them, each with its own entries
 * behind the words.
 */

/** A piece of lesson text. */
sealed interface GrammarRun {
    val bold: Boolean
    val italic: Boolean

    data class Text(val text: String, override val bold: Boolean = false, override val italic: Boolean = false) : GrammarRun

    /** A Chinese word in both scripts; [naturalKey] is its dictionary entry, null for a phrase without one. */
    data class Word(
        val simplified: String,
        val traditional: String,
        val naturalKey: String?,
        override val bold: Boolean = false,
        override val italic: Boolean = false,
    ) : GrammarRun

    data class Link(val text: String, val url: String, override val bold: Boolean = false, override val italic: Boolean = false) : GrammarRun

    fun text(script: Script): String = when (this) {
        is Text -> text
        is Link -> text
        is Word -> if (script == Script.SIMPLIFIED) simplified else traditional
    }
}

fun List<GrammarRun>.plainText(script: Script): String = joinToString("") { it.text(script) }

/** A lesson as lists name it. */
data class GrammarLessonRef(
    /** Six characters, permanent; the end of the lesson's address. */
    val id: String,
    /** The readable part of the address; may change with the title. */
    val slug: String,
    val title: List<GrammarRun>,
    /** HSK levels of the points it teaches, ascending (7 = band 7–9); empty for a lesson outside the syllabus. */
    val levels: List<Int>,
)

/** One grammar point of the HSK syllabus with the lessons that teach it, best first. */
data class GrammarPoint(
    val id: Int,
    val level: Int,
    val category: Label,
    val simplified: String,
    val traditional: String,
    val gloss: Label,
    val lessons: List<GrammarLessonRef>,
) {
    fun title(script: Script): String = if (script == Script.SIMPLIFIED) simplified else traditional
}

/** A word of an example sentence, UTF-16 offsets that hold in both scripts; [naturalKey] as in [GrammarRun.Word]. */
data class GrammarWord(val start: Int, val end: Int, val naturalKey: String?)

/** [words]: the sentence divided as its Pinyin is, in order; empty for an incorrect sentence. */
data class GrammarExample(
    val simplified: String,
    val traditional: String,
    val pinyin: String,
    val english: String,
    val words: List<GrammarWord> = emptyList(),
) {
    fun word(at: GrammarWord): GrammarRun.Word =
        GrammarRun.Word(simplified.substring(at.start, at.end), traditional.substring(at.start, at.end), at.naturalKey)

    fun text(script: Script): String = if (script == Script.SIMPLIFIED) simplified else traditional
}

/** One block of a lesson's explanation, in reading order. */
sealed interface GrammarBlock {
    data class Heading(val level: Int, val text: List<GrammarRun>) : GrammarBlock
    data class Paragraph(val text: List<GrammarRun>) : GrammarBlock

    /** A structure line: `Subject + 把 + object + verb`. */
    data class Pattern(val text: List<GrammarRun>) : GrammarBlock

    /** Example sentences; [incorrect] ones show a mistake. */
    data class Examples(val items: List<GrammarExample>, val incorrect: Boolean) : GrammarBlock
    data class Table(val header: List<List<GrammarRun>>, val rows: List<List<List<GrammarRun>>>) : GrammarBlock
    data class Bullets(val items: List<List<GrammarRun>>, val ordered: Boolean) : GrammarBlock
}

data class GrammarLesson(
    val ref: GrammarLessonRef,
    val patterns: List<List<GrammarRun>>,
    val blocks: List<GrammarBlock>,
    val examples: List<GrammarExample>,
    /** The HSK points it teaches, syllabus order. */
    val points: List<GrammarPoint>,
    val related: List<GrammarLessonRef>,
    /** Where it comes from, under which licence and what was changed. */
    val source: List<GrammarRun>,
)
