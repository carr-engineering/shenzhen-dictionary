package com.szdict.app.feature.books

/** Where the words of a book can go (TXT-144). Quizlet has no import of files: its words are copied. */
enum class WordFormat(val label: String, val hint: String, private val extension: String?) {
    ANKI("Anki", "A finished deck: open the file and Anki adds the cards", "apkg"),
    PLECO("Pleco", "A text file for Pleco's flashcard import", "txt"),
    QUIZLET("Quizlet", "Copies the words, ready to paste into a new set", null);

    val file: Boolean get() = extension != null
    fun fileName(title: String): String = if (this == ANKI) "$title.$extension" else "$title – $label.$extension"
}

internal object WordExport {
    private const val MEANING = 220
    const val MOST_COPIED = 1000

    /** [words] in the order they are given. A word that has several readings brings all of them, for nobody knows which one is meant. */
    fun write(format: WordFormat, title: String, words: List<Pair<StudyWord, WordInfo?>>, dictionary: String, now: Long): ByteArray =
        if (format == WordFormat.ANKI) AnkiDeck.write(plain(title), words.map { (word, info) -> note(word, info) }, dictionary, now)
        else text(format, title, words).encodeToByteArray()

    /** Pronunciation with accents, a space between syllables; the tone numbers are in a field of their own that the card does not show. */
    fun note(word: StudyWord, info: WordInfo?): AnkiNote {
        val readings = info?.readings.orEmpty()
        val numbered = readings.joinToString(" / ") { it.canonical.replace("u:", "ü") }
        val shown = readings.joinToString(" / ") { it.reading }
        return AnkiNote(
            word = html(info?.headword ?: word.text), pronunciation = html(shown), numbered = if (numbered == shown) "" else html(numbered),
            meaning = if (readings.size == 1) html(short(readings[0].meaning)) else readings.joinToString("<br>") { "<b>" + html(it.reading) + "</b> " + html(short(it.meaning)) },
            level = level(word.level), tag = when (word.level) { in 1..6 -> "HSK${word.level}"; 7 -> "HSK7-9"; else -> "NotInHSK" },
        )
    }

    /** Pleco reads tone numbers only and shows accents itself. */
    fun text(format: WordFormat, title: String, words: List<Pair<StudyWord, WordInfo?>>): String = when (format) {
        WordFormat.ANKI -> error("a deck is no text")
        WordFormat.PLECO -> buildString {
            append("// ").append(plain(title)).append('\n')
            for ((word, info) in words) {
                if (info == null) { append(word.text).append('\n'); continue }
                val head = if (info.traditional == info.simplified) info.simplified else info.simplified + "[" + info.traditional + "]"
                for (r in info.readings) append(head).append('\t').append(r.canonical.replace("u:", "v").replace("ü", "v").replace(" ", "")).append('\t').append(plain(short(r.meaning))).append('\n')
            }
        }
        WordFormat.QUIZLET -> words.joinToString("\n") { (word, info) ->
            (info?.headword ?: word.text) + "\t" + info?.readings.orEmpty().joinToString(" / ") { plain(it.reading) + ": " + plain(short(it.meaning)) }
        }
    }

    private fun level(level: Int) = when (level) { in 1..6 -> "HSK $level"; 7 -> "HSK 7–9"; else -> "Not in HSK" }
    private fun plain(s: String) = s.replace('\t', ' ').replace('\n', ' ').trim()
    private fun html(s: String) = plain(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    /** Whole meanings, as many as fit. */
    private fun short(s: String): String {
        if (s.length <= MEANING) return s
        val cut = s.lastIndexOf("; ", MEANING)
        return if (cut > 0) s.substring(0, cut) else s.take(MEANING) + "…"
    }
}
