package com.szdict.app.feature.books

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BookSpeechTest {
    private fun cut(text: String, chinese: Boolean = true) = sentencesOf(text, chinese).map { text.substring(it.first, it.last + 1) }

    @Test
    fun sentencesEndAtTheirSignsWithTheClosingQuote() {
        assertEquals(listOf("他说：「你好！」", "我走了。", "真的……", "好吗？"), cut("他说：「你好！」我走了。真的……好吗？"))
        assertEquals(listOf("第一行", "第二行。"), cut("第一行\n第二行。"))
    }

    @Test
    fun englishAbbreviationsDoNotEndASentence() {
        assertEquals(listOf("Mr. Smith met H. G. Wells.", "\"Oh!\" said she.", "It cost 3.50."), cut("Mr. Smith met H. G. Wells. \"Oh!\" said she. It cost 3.50.", false))
    }

    @Test
    fun aVeryLongSentenceIsCutAtACommaAndNothingIsLost() {
        val text = "我们走了很久很久的路，".repeat(20) + "到了。"
        val parts = cut(text)
        assertTrue(parts.size > 2 && parts.all { it.length <= 70 }, parts.map { it.length }.toString())
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.dropLast(1).all { it.endsWith("，") })
    }

    @Test
    fun wordsOfTheVoiceMeetTheirCharacters() {
        val text = "「花生的味儿很美。」"
        val units = SpokenUnits(text)
        assertEquals(7, units.units.size)
        assertEquals(SpokenRange(1, 2), units.at(0))
        assertEquals("美", units.at(6, 7)!!.let { text.substring(it.start, it.end) })
        assertEquals(listOf("I", "shan't", "go", "at", "any", "rate"), SpokenUnits("I shan't go, at any rate.").let { u -> u.units.map { "I shan't go, at any rate.".substring(it.start, it.end) } })
        // Read out in more words than characters: the share counts, and the end is the end.
        assertEquals(SpokenRange(3, 4), SpokenUnits("3000").at(7, 8))
        assertNull(SpokenUnits("——").at(0))
    }

    /** One second of tone, a dip into silence, one more second of tone, as chunks of a tenth of a second. */
    private fun speech(rate: Int) = FloatArray(rate * 5 / 2) { i ->
        val t = i.toDouble() / rate
        if (t in 1.20..1.30) 0f else (0.5 * sin(2 * PI * 200 * t)).toFloat()
    }

    @Test
    fun aPauseIsPutIntoTheSilenceBehindAComma() {
        val rate = 24_000
        val source = speech(rate)
        val out = ArrayList<Float>()
        val times = ArrayList<Pair<Double, Double>>()
        val pauses = PhrasePauses(rate, { chunk -> chunk.forEach(out::add) }, { a, b -> times += a to b })
        for (i in 0 until 14) pauses.audio(source.copyOfRange(i * 2400, (i + 1) * 2400))
        assertTrue(out.isEmpty(), "nothing is played before the first word is known")
        pauses.word("wo3,", 0.0, 1.2)
        assertTrue(out.size <= rate * 12 / 10)
        pauses.word("lai2", 1.3, 2.3)
        for (i in 14 until 25) pauses.audio(source.copyOfRange(i * 2400, (i + 1) * 2400))
        pauses.finish()
        val silence = rate * PhrasePauses.SHORT / 1000
        assertEquals(source.size + silence, out.size)
        assertEquals(1.3 + PhrasePauses.SHORT / 1000.0, times[1].first, 0.001)
        // The cut lies in the dip, so no sound is torn apart, and what follows is untouched.
        val cut = (0 until source.size).first { abs(source[it] - out[it]) > 1e-6f }
        assertTrue(cut >= rate * 13 / 10, "sound changed at ${cut.toDouble() / rate}")
        for (i in rate * 13 / 10 until source.size) assertEquals(source[i], out[i + silence])
    }

    @Test
    fun shortPhrasesStayTogether() {
        val out = ArrayList<Float>()
        val pauses = PhrasePauses(24_000, { chunk -> chunk.forEach(out::add) }, { _, _ -> })
        pauses.audio(speech(24_000))
        pauses.word("hao3,", 0.0, 0.4)
        pauses.word("lai2", 0.5, 0.9)
        pauses.finish()
        assertEquals(24_000 * 5 / 2, out.size)
    }

    @Test
    fun aVoiceThatRunsOnBehindACommaIsNotCut() {
        val rate = 24_000
        val tone = FloatArray(rate * 5 / 2) { (0.5 * sin(2 * PI * 200 * it / rate)).toFloat() }
        val out = ArrayList<Float>()
        val pauses = PhrasePauses(rate, { chunk -> chunk.forEach(out::add) }, { _, _ -> })
        pauses.audio(tone.copyOf())
        pauses.word("shuo1,", 0.0, 1.2)
        pauses.word("lai2", 1.3, 2.3)
        pauses.finish()
        assertEquals(tone.toList(), out)
    }

    @Test
    fun aWordThatIsKnownBeforeItIsHeardDoesNotTearTheSound() {
        val rate = 24_000
        val source = speech(rate)
        // However far the words run ahead of the sound, the result is the same.
        val results = listOf(0, 3, 8, 13, 25).map { late ->
            val out = ArrayList<Float>()
            val times = ArrayList<Pair<Double, Double>>()
            val pauses = PhrasePauses(rate, { chunk -> chunk.forEach(out::add) }, { a, b -> times += a to b })
            for (i in 0 until 25) {
                if (i == late) { pauses.word("wo3,", 0.0, 1.2); pauses.word("lai2", 1.3, 2.3) }
                pauses.audio(source.copyOfRange(i * 2400, (i + 1) * 2400))
            }
            if (late == 25) { pauses.word("wo3,", 0.0, 1.2); pauses.word("lai2", 1.3, 2.3) }
            pauses.finish()
            assertEquals(source.size + rate * PhrasePauses.SHORT / 1000, out.size, "words after $late chunks")
            // Every sound is there, and nothing silent lies inside it.
            for (at in listOf(0.2, 0.5, 0.9, 1.1)) assertEquals(source[(at * rate).toInt()], out[(at * rate).toInt()], "at $at, words after $late chunks")
            out.toList() to times.toList()
        }
        assertEquals(1, results.toSet().size)
    }

    @Test
    fun bracesOfABookAreNotPinyin() {
        assertEquals("他{huan2}".length, "他{huan2}".withoutPinyinMarks().length)
        assertEquals("他（huan2）", "他{huan2}".withoutPinyinMarks())
    }
}
