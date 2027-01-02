package com.szdict.recognition.pronunciation

import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PronunciationTest {
    private fun parts(s: String) = Syllables.split(s)?.let { listOf(it.initialName, it.finalName, it.tone.toString()) }

    @Test
    fun syllablesAreTakenApart() {
        assertEquals(listOf("zh", "uang", "3"), parts("zhuang3"))
        assertEquals(listOf("q", "v", "1"), parts("qu1"))
        assertEquals(listOf("", "van", "2"), parts("yuan2"))
        assertEquals(listOf("l", "ve", "4"), parts("lu:e4"))
        assertEquals(listOf("zh", "ir", "1"), parts("zhi1"))
        assertEquals(listOf("c", "iz", "2"), parts("ci2"))
        assertEquals(listOf("", "er", "4"), parts("er4"))
        assertTrue(Syllables.split("wanr2")!!.er)
        assertNull(Syllables.split("xx5"))
        assertNull(Syllables.split("ma"))
        for ((initial, final, written) in listOf(Triple("q", "van", "quan"), Triple("", "iu", "you"), Triple("n", "v", "nv"), Triple("sh", "ir", "shi"), Triple("", "ueng", "weng")))
            assertEquals(written, Syllables.spell(initial, final))
    }

    /** A syllable as the networks hear it: [sure] of the consonant and the tone it was heard with. */
    private class Said(val readings: List<String>, val initial: String? = null, val tone: Int? = null, val sure: Float = .999f, val said: Boolean = true)

    private fun result(vararg text: Said): PronunciationResult {
        val net = object : PronunciationNet {
            override fun add(bytes: ByteArray, shapes: IntArray, ear: Int, blocks: Int, tones: Int, judges: Int, prior: FloatArray) = Unit
            override fun clear() = Unit
            override fun score(audio: FloatArray, sounds: IntArray, counts: IntArray, wideTone: Int, wideSound: Int): FloatArray {
                val first = Syllables.split(text[0].readings[0])!!
                assertEquals(listOf(1 + first.initial, 1 + 21 + first.final), sounds.take(2))
                fun chances(n: Int, heard: Int, sure: Float) = FloatArray(n) { if (it == heard) ln(sure) else ln((1 - sure) / (n - 1)) }
                val pitch = FloatArray(60) { if (it in 10..50) 200f else 0f }
                return text.fold(floatArrayOf(60f) + pitch) { all, s ->
                    val want = Syllables.split(s.readings[0])!!
                    all + floatArrayOf(if (s.said) 5f else -1f, 25f, 8f, 25f) +
                        chances(21, s.initial?.let(Syllables.INITIALS::indexOf) ?: want.initial, if (s.initial != null) s.sure else .999f) + chances(40, want.final, .999f) +
                        chances(5, (s.tone ?: want.tone) - 1, if (s.tone != null) s.sure else .999f)
                }
            }
        }
        val model = """
            wide 1 1
            judge 0 0.4 -3.32894 -0.34795 -0.28126 0.17554 -0.08143 -0.09586 -0.66873 0.04213 0.15494 0.00762 0.15841 -1.07622
            judge 1 0.2 -4.43773 -0.33689 -0.23399 0.20159 -0.08041 -0.20929 -0.67875
            judge 2 0.2 -4.44737 -0.45983 0.02994 0.08245 -0.10901 -0.2333 -0.63395
        """.trimIndent()
        return assertNotNull(PronunciationScorer(net) { model.encodeToByteArray() }.score(FloatArray(9600), text.map { it.readings }))
    }

    private fun result(heard: String, sure: Float, said: Boolean = true) = result(Said(listOf("qi1"), heard, sure = sure, said = said))

    @Test
    fun verdictSaysWhatWasHeard() {
        val good = result("q", .99f).syllables.single()
        assertEquals(SoundState.RIGHT, good.state)
        val mixed = result("ch", .999f).syllables.single()
        assertEquals(SoundState.WRONG, mixed.state)
        assertEquals(SoundState.RIGHT, mixed.tone.state)
        assertEquals("ch", Syllables.INITIALS[mixed.initial!!.heard])
        assertTrue(mixed.initial.chance > .2 && mixed.initial.weight > 1)
        val missing = result("q", .99f, said = false)
        assertTrue(missing.syllables.single().missing && !missing.finished)
        assertTrue(missing.pitchLines(0).isEmpty())
        val line = result("q", .99f).pitchLines(0).single()
        assertEquals(0f, line.first().x)
        assertEquals(1f, line.last().x)
        assertEquals(3f, line[20].level)
    }

    /** Doubt alone is no mistake (VOICE-104): only a sound that was clearly another one is. */
    @Test
    fun aDoubtfulSoundGetsNoRemark() {
        val doubtful = result("ch", .6f).syllables.single()
        assertEquals(SoundState.RIGHT, doubtful.state)
        // Between the two lines it could be better, and the weight still counts from the limit of model.txt.
        val states = (60..99).map { result("ch", it / 100f).syllables.single().initial!! }
        assertEquals(listOf(SoundState.RIGHT, SoundState.BETTER, SoundState.WRONG), states.map { it.state }.distinct())
        for (part in states) {
            assertEquals(if (part.chance > .25) SoundState.WRONG else if (part.chance > .1) SoundState.BETTER else SoundState.RIGHT, part.state)
            assertEquals(part.chance / .2, part.weight, 1e-9)
        }
        assertTrue(doubtful.initial!!.chance > result("q", .99f).syllables.single().initial!!.chance)
        // The same sound counts for more where the rest of the text went wrong too.
        fun chance(vararg rest: Said) = result(Said(listOf("qi1"), "ch", sure = .9f), *rest).syllables[0].initial!!.chance
        assertTrue(chance(Said(listOf("ma1"), "t", 4), Said(listOf("ba4"), "sh", 2)) > chance(Said(listOf("ma1")), Said(listOf("ba4"))) * 1.5)
    }

    /** VOICE-104: the score never says something else than the words do. */
    @Test
    fun theScoreAgreesWithTheVerdict() {
        for (sure in 60..99) for (heard in listOf("q", "ch")) {
            val s = result(heard, sure / 100f).syllables.single()
            val points = s.points(SoundPart.INITIAL)!!
            when (s.initial!!.state) {
                SoundState.RIGHT -> assertTrue(points in 80..100)
                SoundState.BETTER -> assertTrue(points in 60..79)
                else -> assertTrue(points in 0..59)
            }
            assertEquals(SoundPart.entries.minOf { s.points(it)!! }, s.points)
        }
        // A tone that may be either one is good, however sure it is that the usual one was not said.
        val friend = result(Said(listOf("peng2")), Said(listOf("you5", "you3"), tone = 3))
        assertTrue(friend.syllables[1].points(SoundPart.TONE)!! >= 80)
        assertEquals(friend.syllables.map { it.points!! }.average().let { kotlin.math.round(it).toInt() }, friend.points)
        assertNull(result(Said(listOf("peng2")), Said(listOf("you5"), said = false)).points)
    }

    /** 的 with a full tone is no mistake, 友 may have either tone, and 吗 for a 2nd tone is one (VOICE-108). */
    @Test
    fun lightSyllablesAreForgiven() {
        val particle = result(Said(listOf("hao3")), Said(listOf("de5"), tone = 4)).syllables[1]
        assertEquals(SoundState.RIGHT, particle.state)
        assertTrue(particle.heavy && particle.tone.heard == 3)
        val friend = result(Said(listOf("peng2")), Said(listOf("you5", "you3"), tone = 3)).syllables[1]
        assertTrue(friend.state == SoundState.RIGHT && !friend.heavy && friend.tone.chance < .1)
        assertEquals(SoundState.WRONG, result(Said(listOf("peng2")), Said(listOf("you5", "you3"), tone = 4)).syllables[1].tone.state)
        assertTrue(!result(Said(listOf("hao3")), Said(listOf("de5"))).syllables[1].heavy)
    }

    /** VOICE-109 */
    @Test
    fun anotherTextIsNoListOfMistakes() {
        val right = List(4) { Said(listOf("ma1")) }
        val wrong = List(4) { Said(listOf("ma1"), "sh", 4) }
        assertTrue(!result(*right.toTypedArray()).otherText)
        assertTrue(!result(*(right.take(3) + wrong.take(1)).toTypedArray()).otherText)
        assertTrue(result(*wrong.toTypedArray()).otherText)
        assertTrue(!result(*wrong.take(2).toTypedArray()).otherText)
    }

    private fun record(recording: PracticeRecording, seconds: Double, loud: Float): PracticeRecording.Next {
        val random = Random(1)
        var next = PracticeRecording.Next.GO_ON
        repeat((seconds * 50).toInt()) { step ->
            if (next == PracticeRecording.Next.STOP) return next
            val n = recording.add(FloatArray(320) { (sin(2 * PI * 200 * (step * 320 + it) / 16_000) * loud + random.nextDouble(-.0005, .0005)).toFloat() })
            if (n > next) next = n
        }
        return next
    }

    @Test
    fun recordingEndsAfterThePauseThatFollowsTheText() {
        val r = PracticeRecording(2)
        assertEquals(PracticeRecording.Next.GO_ON, record(r, .5, 0f))
        assertEquals(PracticeRecording.Next.GO_ON, record(r, .8, .2f))
        assertEquals(PracticeRecording.Next.ASK, record(r, 1.2, 0f))
        assertEquals(PracticeRecording.Next.STOP, record(r, 1.6, 0f))
        val (sound, problem) = r.finish()
        assertNull(problem)
        assertTrue(assertNotNull(sound).size in 16_000..26_000)
        assertTrue(sound.max() in .8f..(.9f))
    }

    @Test
    fun silenceIsNotScored() {
        val r = PracticeRecording(2)
        assertEquals(PracticeRecording.Next.STOP, record(r, 7.0, 0f))
        assertEquals(null to PracticeRecording.Problem.NOTHING_HEARD, r.finish())
    }
}
