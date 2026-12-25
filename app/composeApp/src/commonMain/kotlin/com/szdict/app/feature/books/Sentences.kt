package com.szdict.app.feature.books

/** One spoken piece: characters [start] until [end] of a text of the chapter. */
data class SentenceRef(val key: TextKey, val start: Int, val end: Int)

/** Text [text] of block [block] of the open chapter. */
data class TextKey(val block: Int, val text: Int)

/**
 * Cuts [text] into sentences for reading aloud (MED-101): at the end of a sentence with the quotes that close
 * it, at line breaks, and inside a very long sentence at a comma, so that a voice never waits long.
 */
internal fun sentencesOf(text: String, chinese: Boolean): List<IntRange> {
    val out = ArrayList<IntRange>()
    val limit = if (chinese) 70 else 240
    fun add(from: Int, to: Int) {
        var a = from
        var b = to
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        if (a >= b || (a until b).none { text[it].isLetterOrDigit() || text[it].isSurrogate() }) return
        while (b - a > limit) {
            val part = (a + limit downTo a + limit / 3).firstOrNull { text[it - 1] in "，；：、,;:—" } ?: (a + limit downTo a + limit / 3).firstOrNull { text[it - 1].isWhitespace() } ?: (a + limit).let { if (text[it].isLowSurrogate()) it - 1 else it }
            out += a until part
            a = part
            while (a < b && text[a].isWhitespace()) a++
        }
        if (a < b) out += a until b
    }
    var start = 0
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val ends = when (c) {
            '\n' -> true
            '。', '！', '？', '!', '?', '．' -> true
            '…' -> i + 1 >= text.length || text[i + 1] != '…'
            '.' -> endsEnglishSentence(text, i)
            else -> false
        }
        i++
        if (!ends) continue
        while (i < text.length && (text[i] in "。！？!?…”’」』）)》\"" || (text[i] == '\'' && c != '\n'))) i++
        // An ellipsis or a quoted exclamation in the middle of a sentence goes on in small letters.
        if (c != '\n' && c in "…!?" && !chinese && text.substring(i).trimStart().firstOrNull()?.isLowerCase() == true) continue
        add(start, i)
        start = i
    }
    add(start, text.length)
    return out
}

private val ABBREVIATIONS = setOf("mr", "mrs", "ms", "dr", "st", "prof", "rev", "capt", "col", "gen", "sgt", "jr", "sr", "vs", "no", "vol", "etc", "i.e", "e.g", "messrs", "hon")

private fun endsEnglishSentence(text: String, dot: Int): Boolean {
    val next = text.getOrNull(dot + 1) ?: return true
    if (!next.isWhitespace() && next !in "”’\")") return false
    var i = dot
    while (i > 0 && (text[i - 1].isLetter() || text[i - 1] == '.')) i--
    val word = text.substring(i, dot)
    if (word.lowercase() in ABBREVIATIONS) return false
    // Initials: `H. G. Wells`.
    return !(word.length == 1 && word[0].isUpperCase() && word != "I")
}
