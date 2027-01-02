package com.szdict.app.feature.books

import com.szdict.core.api.AnalysedPassage

/**
 * The pinyin of a text for the voice (ARCH-211): what the screen shows, a syllable for every character the dictionary
 * knows. NeuTTS keeps its own reading only for the rest: numbers it writes out itself, and characters without an entry.
 */
class SpokenReadings private constructor(private val syllables: Array<String?>, private val lastOfWord: BooleanArray) {
    /** The same readings for a text whose character i is character [place] (i) of this one. */
    fun at(length: Int, place: (Int) -> Int): SpokenReadings {
        val from = IntArray(length) { place(it) }
        return SpokenReadings(Array(length) { syllables.getOrNull(from[it]) }, BooleanArray(length) { lastOfWord.getOrElse(from[it]) { false } })
    }

    /** [spoken] with the reading behind each character, as `还{huan2}`; its characters are those from [start] on. */
    fun mark(spoken: String, start: Int): String {
        val beside = besideNumbers(spoken)
        return buildString(spoken.length * 6) {
            for ((i, c) in spoken.withIndex()) {
                append(c)
                if (c.isHighSurrogate()) continue
                val at = start + i
                val syllable = syllables.getOrNull(at) ?: continue
                if (!beside[i]) append('{').append(inSpeech(spoken, i, at, syllable)).append('}')
            }
        }
    }

    /**
     * The dictionary gives 一 and 不 their own tone; in speech it follows the next syllable: yí gè, yì tiān, bú shì. The
     * voice does the rest by itself, such as two third tones in a row.
     */
    private fun inSpeech(spoken: String, i: Int, at: Int, syllable: String): String {
        val c = spoken[i]
        val before = spoken.getOrNull(i - 1)
        val after = spoken.getOrNull(i + 1) ?: return syllable
        val next = syllables.getOrNull(at + 1)?.lastOrNull()?.digitToIntOrNull() ?: 0
        val falling = next == 4 || after == '个'
        return when {
            c == '不' && syllable == "bu4" -> if (falling) "bu2" else syllable
            c == '一' && syllable == "yi1" -> when {
                before != null && before == after -> "yi5"                                 // 看一看
                // 统一, 星期一 (but 一 alone is a word too), 第一, 十一, 一二三, 一月, 一号, 一楼, 一年级
                lastOfWord.getOrElse(at) { false } && before != null && syllables.getOrNull(at - 1) != null && !lastOfWord[at - 1] -> syllable
                before != null && before in ORDINAL || after in DIGITS || after in COUNTED || spoken.startsWith("年级", i + 1) -> syllable
                falling -> "yi2"
                next in 1..3 -> "yi4"
                else -> syllable
            }
            else -> syllable
        }
    }

    companion object {
        private const val DIGITS = "零〇一二三四五六七八九"
        private const val ORDINAL = "第十$DIGITS"
        private const val COUNTED = "月号楼"
        /** The voice's rules for dates, times, chapters and numbers of papers look for these signs right beside the digits. */
        private const val RULES = "年月日点时分第章卷页节部回上下午邮编政码身份证号"

        /** The readings [passage] shows, or null where it has none. */
        fun of(passage: AnalysedPassage): SpokenReadings {
            val text = passage.text
            val syllables = arrayOfNulls<String>(text.length)
            val last = BooleanArray(text.length)
            for (s in passage.segments) {
                if (!s.matched || !s.toneColourable || s.end > text.length) continue
                var i = s.start
                var n = 0
                while (i < s.end && n < s.reading.syllables.size) {
                    // A syllable stands at the last unit of its character.
                    if (text[i].isHighSurrogate() && i + 1 < s.end) i++
                    val tone = s.reading.tones.getOrElse(n) { 0 }
                    syllables[i] = s.reading.syllables[n].lowercase().replace('ü', 'v') + if (tone in 1..4) tone else 5
                    i++
                    n++
                }
                last[s.end - 1] = true
            }
            return SpokenReadings(syllables, last)
        }

        /** The characters of [RULES] that touch a number: a reading between them and the digits would hide the date. */
        private fun besideNumbers(text: String): BooleanArray {
            val out = BooleanArray(text.length)
            fun spread(from: Int, step: Int) {
                var i = from + step
                while (i in text.indices && text[i] == ' ') i += step
                while (i in text.indices && text[i] in RULES) { out[i] = true; i += step }
            }
            for (i in text.indices) if (text[i] in '0'..'9' || text[i] in '０'..'９') { spread(i, 1); spread(i, -1) }
            return out
        }
    }
}

/** The text without the readings that [SpokenReadings.mark] put into it. */
fun String.withoutReadings(): String = if ('{' !in this) this else buildString(length) {
    var inside = false
    for (c in this@withoutReadings) when {
        c == '{' -> inside = true
        c == '}' && inside -> inside = false
        !inside -> append(c)
    }
}
