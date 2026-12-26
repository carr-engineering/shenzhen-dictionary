package com.szdict.app.feature.books

/** Where the words of a book can go (TXT-144). Quizlet has no import of files: its words are copied. */
enum class WordFormat(val label: String, val hint: String, val file: Boolean) {
    ANKI("Anki", "A text file with pinyin, meaning and HSK level", true),
    PLECO("Pleco", "A text file for Pleco's flashcard import", true),
    QUIZLET("Quizlet", "Copies the words, ready to paste into a new set", false),
}

internal object WordExport {
    private const val MEANING = 220
    const val MOST_COPIED = 1000

    /** [words] in the order they are given. A word that has several readings brings all of them, for nobody knows which one is meant. */
    fun write(format: WordFormat, title: String, words: List<Pair<StudyWord, WordInfo?>>): String = when (format) {
        WordFormat.ANKI -> buildString {
            append("#separator:tab\n#html:true\n#columns:Front\tBack\tTags\n#tags column:3\n#deck:").append(plain(title)).append('\n')
            for ((word, info) in words) {
                val back = info?.readings.orEmpty().joinToString("<br><br>") { "<b>" + html(plain(it.reading)) + "</b><br>" + html(short(it.meaning)) }
                append(html(info?.headword ?: word.text)).append('\t').append(back + (if (back.isEmpty()) "" else "<br><br>") + level(word.level)).append('\t').append(level(word.level).replace(" ", "")).append('\n')
            }
        }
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
