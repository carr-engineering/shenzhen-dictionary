package com.szdict.app.feature.books

/**
 * Which characters of [text] a voice says one after the other (MED-102): NeuTTS gives the times of its words, one
 * per Chinese character, digit or English word, but not where they are in the text.
 */
class SpokenUnits(text: String) {
    val units: List<SpokenRange> = buildList {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val length = when {
                c.isHighSurrogate() && i + 1 < text.length -> 2
                c.code in 0x3400..0x9FFF || c.code in 0xF900..0xFAFF || c.isDigit() -> 1
                c.isLetter() -> {
                    var j = i + 1
                    while (j < text.length && (text[j].isLetter() && text[j].code !in 0x3400..0x9FFF || text[j] in "'’-" && j + 1 < text.length && text[j + 1].isLetter())) j++
                    j - i
                }
                else -> 0
            }
            if (length > 0) add(SpokenRange(i, i + length))
            i += maxOf(1, length)
        }
    }

    /** The characters of word [index]; [count] is how many words the voice says in all, or null while that is not known. */
    fun at(index: Int, count: Int? = null): SpokenRange? {
        if (units.isEmpty()) return null
        // Numbers and signs are read out in more or fewer words than they have characters: then the share counts.
        val i = if (count == null || count == units.size || count == 0) index else index * units.size / count
        return units[i.coerceIn(units.indices)]
    }
}

/** A piece of speech while and after it is made: [samples] at [rate], and when each word is said. */
class SpokenWords {
    private class Word(val start: Double, val end: Double)

    private val words = ArrayList<Word>()
    @kotlin.concurrent.Volatile private var size = 0
    @kotlin.concurrent.Volatile var complete = false

    fun add(start: Double, end: Double) { words.add(Word(start, end)); size = words.size }

    /** The word heard [seconds] after the start: the last one that has begun. */
    fun indexAt(seconds: Double): Int {
        var last = -1
        for (i in 0 until size) if (words[i].start <= seconds) last = i else break
        return last
    }

    val count: Int? get() = if (complete) size else null
}

/** The voices of the NeuTTS files this app ships, by name only and in the order they are listed: the first of a language is its default (SET-032). */
internal val NeuTtsVoices: List<BookVoice> = listOf(
    BookVoice("mei", "Mei", chinese = true),
    BookVoice("wei", "Wei", chinese = true),
    BookVoice("hao", "Hao", chinese = true),
    BookVoice("amelia", "Amelia", chinese = false),
    BookVoice("oscar", "Oscar", chinese = false),
)

/** The voice takes `还{huan2}` as "read this character huan2" (ARCH-211). Braces of a book are ordinary signs, as many as before. */
fun String.withoutPinyinMarks(): String = replace('{', '（').replace('}', '）')
