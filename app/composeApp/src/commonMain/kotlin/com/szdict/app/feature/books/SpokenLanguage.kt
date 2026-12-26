package com.szdict.app.feature.books

import com.szdict.app.feature.books.format.isHan

/** Characters [range] of a text, spoken in one go by the Chinese or the English voice (MED-112). */
data class SpokenPart(val range: IntRange, val chinese: Boolean)

/** Cuts [text] into sentences and says which language each one is in: signs, menus and lessons mix the two. */
internal fun spokenParts(text: String): List<SpokenPart> {
    // Numbers alone are read like the rest of the text.
    val rest = isChinese(text) ?: true
    val out = ArrayList<SpokenPart>()
    var line = 0
    while (line <= text.length) {
        val end = text.indexOf('\n', line).let { if (it < 0) text.length else it }
        val said = text.substring(line, end)
        for (r in sentencesOf(said, isChinese(said) ?: rest)) for (part in languagesOf(said, r)) {
            out += SpokenPart(line + part.first..line + part.last, isChinese(said.substring(part.first, part.last + 1)) ?: rest)
        }
        line = end + 1
    }
    return out
}

/** Whether [text] is for the Chinese voice; null when it has no words at all. Pinyin is Chinese. */
internal fun isChinese(text: String): Boolean? {
    val han = text.count(::isHan)
    val words = latinWords(text).size
    return when {
        text.any { it in PINYIN } -> true
        han == 0 && words == 0 -> null
        else -> han > words
    }
}

/**
 * A line that says the same in both languages, `安全出口 EMERGENCY EXIT`, is two parts. English words inside a Chinese
 * sentence stay in it: the Chinese voice can say them, and another voice in mid-sentence is hard to follow.
 */
private fun languagesOf(line: String, sentence: IntRange): List<IntRange> {
    val part = line.substring(sentence.first, sentence.last + 1)
    if (part.any { it in PINYIN }) return listOf(sentence)
    val han = part.indices.filter { isHan(part[it]) }
    val words = latinWords(part)
    if (han.isEmpty() || words.isEmpty()) return listOf(sentence)
    val chineseFirst = han.last() < words.first().first
    if (!chineseFirst && words.last().last > han.first()) return listOf(sentence)
    if (words.size == 1 && han.size > LABEL) return listOf(sentence)
    val before = if (chineseFirst) han.last() else words.last().last
    val after = if (chineseFirst) words.first().first else han.first()
    val gap = (after - 1 downTo before + 1).firstOrNull { part[it].isWhitespace() || part[it] in "/／|｜(（[【" } ?: return listOf(sentence)
    // A bracket opens the second part, everything else between them belongs to neither or to the first.
    val cut = sentence.first + if (part[gap] in "(（[【") gap else gap + 1
    var end = cut - 1
    while (line[end].isWhitespace() || line[end] in "/／|｜") end--
    return listOf(sentence.first..end, cut..sentence.last)
}

/** Words of two Latin letters or more: the `T` of `T恤` and the `A` of `A座` belong to the Chinese around them. */
private fun latinWords(text: String): List<IntRange> = buildList {
    var start = -1
    for (i in 0..text.length) {
        val latin = i < text.length && text[i].let { it in 'a'..'z' || it in 'A'..'Z' || it in 'À'..'ɏ' }
        if (latin && start < 0) start = i
        if (!latin && start >= 0) { if (i - start > 1) add(start until i); start = -1 }
    }
}

/** Vowels only pinyin has: first and third tone. The others are in French and Spanish too. */
private const val PINYIN = "āēīōūǖǎěǐǒǔǚǘǜĀĒĪŌŪǍĚǏǑǓ"
/** So many characters are a label, not the beginning of a sentence. */
private const val LABEL = 4
