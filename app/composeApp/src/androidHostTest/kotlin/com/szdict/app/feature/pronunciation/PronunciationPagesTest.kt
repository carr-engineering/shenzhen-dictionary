package com.szdict.app.feature.pronunciation

import com.szdict.app.i18n.AppStrings
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.PassageSegment
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.UiLang
import com.szdict.recognition.pronunciation.PartVerdict
import com.szdict.recognition.pronunciation.PronunciationResult
import com.szdict.recognition.pronunciation.SoundPart
import com.szdict.recognition.pronunciation.SoundState
import com.szdict.recognition.pronunciation.Syllables
import com.szdict.recognition.pronunciation.SyllableVerdict
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PronunciationPagesTest {
    private val data = PronunciationData.parse(File("src/commonMain/composeResources/files/pronunciation.json").readText())

    private fun spoken(word: String, pinyin: String) = data.practiceText(word, pinyin.split(' ')).spoken.map { it.readings }
    private fun usual(word: String, pinyin: String) = spoken(word, pinyin).joinToString(" ") { it.first() }

    @Test
    fun everySyllableHasAMovingMouth() {
        for ((syllable, clip) in data.clips) {
            val s = assertNotNull(Syllables.split(syllable), syllable)
            val plan = data.mouthPlan(s.initialName, s.finalName, clip)
            assertTrue(plan.from < plan.open && plan.open < plan.till && plan.voice.start < plan.voice.endInclusive, syllable)
            var ms = plan.from
            while (ms <= plan.till) {
                val pose = plan.at(ms).pose
                assertTrue(pose.tongue.all { it.isFinite() } && pose.jaw in -.01f..1.6f, "$syllable at $ms")
                ms += 25
            }
        }
    }

    /** Every recorded word moves the mouth from its first sound to its last, without closing it in between. */
    @Test
    fun everyRecordedWordHasAMovingMouth() {
        val plan = assertNotNull(data.wordPlan("xing1_qi1"))
        val times = assertNotNull(data.wordLines("xing1_qi1"))
        assertEquals(plan.keys.map { it.first }.sorted(), plan.keys.map { it.first })
        assertTrue(plan.till > times.last().till && plan.open < times.first().till)
        assertTrue(generateSequence(0f) { it + 10 }.takeWhile { it < times.last().till }.any { ms -> plan.at(ms).breath?.puff == true }, "the q of qi has no air")
        var words = 0
        for (syllable in data.clips.keys) for (word in data.words(syllable)) {
            val clip = data.recording(data.practiceText(word.simplified, word.pinyin)) ?: continue
            val p = assertNotNull(data.wordPlan(clip), clip)
            var ms = p.from
            while (ms <= p.till) { assertTrue(p.at(ms).pose.tongue.all { it.isFinite() }, "$clip at $ms"); ms += 40 }
            words++
        }
        assertTrue(words > 1000, "$words")
    }

    /** The native lines come from recordings, and look like the tones they are. */
    @Test
    fun tonesLookAsTheySound() {
        fun rise(line: FloatArray) = line.last() - line.first()
        assertTrue(rise(data.toneLine(2)) > 1 && rise(data.toneLine(4)) < -2)
        assertTrue(data.toneLine(1).min() > 3.5f && data.toneLine(3).min() < 2)
        for (tone in 1..4) data.toneBand(tone).let { (low, high) -> assertTrue(low.indices.all { low[it] <= high[it] }) }
        for (first in 1..4) for (second in 1..5) assertEquals(2, assertNotNull(data.pairLines(first, second), "$first $second").size)
        // Said as a second tone before a third, whatever is written.
        assertTrue(rise(data.nativeLines(data.practiceText("你好", listOf("ni3", "hao3")))[0]) > 0)
        val sentence = data.practiceText(AnalysedPassage("好", DictMode.MANDARIN, SegmentationMode.HANZI, 1, emptyList(), emptyList()))
        assertEquals(sentence.spoken.size, data.nativeLines(sentence).size)
        assertTrue(data.clips.keys.count { data.line(it)?.levels != null } > data.clips.size * .95)
        // Where the pitch of a recording was lost, the usual line stands in: no 4th tone that stays level.
        for (syllable in data.clips.keys) data.line(syllable)?.levels?.let { line ->
            if (syllable.last() == '4') assertTrue(rise(line) < -1, syllable)
            if (syllable.last() == '3') assertTrue(line.min() < 2.7f, syllable)
        }
    }

    @Test
    fun theChartLeadsToSoundsThatCanBeHeard() {
        assertTrue(data.order.size > 380, "${data.order.size}")
        for (base in data.order) assertTrue(data.tones(base).isNotEmpty(), base)
        assertNull(data.syllable("j", "u"))
        assertEquals("ju", data.syllable("j", "v"))
        assertEquals("yuan", data.syllable("", "van"))
        assertEquals("zhi", data.syllable("zh", "i"))
        for (language in UiLang.entries) {
            val texts = data.texts(language)
            for (row in data.rows) if (row.isNotEmpty()) assertNotNull(texts.how[row], "$row in $language")
            for (final in data.groups.flatMap { it.second }) assertNotNull(texts.how[final], "$final in $language")
            for (want in 1..5) for (heard in 1..5) if (want != heard) assertNotNull(texts.toneTip(want, heard), "$want>$heard in $language")
            assertEquals(data.texts(UiLang.EN).mixups.keys, texts.mixups.keys)
        }
    }

    @Test
    fun wordsAreReadAsTheyAreSpoken() {
        assertEquals("ni2 hao3", usual("你好", "ni3 hao3"))
        assertEquals(listOf("ni2", "ni3"), spoken("你好", "ni3 hao3")[0])
        assertEquals("bu2 dui4", usual("不对", "bu4 dui4"))
        assertEquals("bu4 hao3", usual("不好", "bu4 hao3"))
        assertEquals("yi2 yang4", usual("一样", "yi1 yang4"))
        assertEquals("yi4 qi3", usual("一起", "yi1 qi3"))
        assertEquals("di4 yi1", usual("第一", "di4 yi1"))
        assertEquals("ma1 ma5", usual("妈妈", "ma1 ma1"))
        assertTrue("ma1" in spoken("妈妈", "ma1 ma1")[1])
        assertTrue("qi2" in spoken("星期", "xing1 qi1")[1])
        // Where the dictionary writes a light syllable its full tone is right too, except in little words (VOICE-108).
        assertEquals(listOf("you5", "you3"), spoken("朋友", "peng2 you5")[1])
        assertEquals(listOf("huan5", "huan1"), spoken("喜歡", "xi3 huan5")[1])
        assertEquals(listOf("de5"), spoken("觉得", "jue2 de5")[1])
        assertEquals(listOf("men5"), spoken("我们", "wo3 men5")[1])
        assertEquals("wo2 xiang2 mai3", usual("我想买", "wo3 xiang3 mai3"))
    }

    @Test
    fun aCommaIsShownAndKeepsThirdTonesApart() {
        fun word(start: Int, pinyin: String, vararg tones: Int) = PassageSegment(start, tones.size, true, 1, com.szdict.core.api.Reading(pinyin, pinyin, pinyin.split(' '), tones.toList()), true)
        val text = "你好，你好！"
        val read = data.practiceText(AnalysedPassage(text, DictMode.MANDARIN, SegmentationMode.HANZI, 1, listOf(word(0, "ni hao", 3, 3), word(3, "ni hao", 3, 3)), emptyList()))
        assertEquals(text, read.pieces.joinToString("") { it.text })
        assertEquals("ni2 hao3 ni2 hao3", read.spoken.joinToString(" ") { it.readings.first() })
    }

    @Test
    fun aFinalErJoinsItsSyllable() {
        val text = data.practiceText("玩儿", listOf("wan2", "r5"))
        assertEquals(listOf(SpokenPiece("玩儿", listOf("wanr2"))), text.spoken)
        assertEquals("wánr", marked("wanr2"))
    }

    @Test
    fun everyWordOfTheSyllablePagesCanBeScored() {
        var words = 0
        for (syllable in data.clips.keys) for (word in data.words(syllable)) {
            val text = data.practiceText(word.simplified, word.pinyin)
            assertEquals(word.pinyin.size, text.spoken.size, word.simplified)
            for (piece in text.spoken) for (reading in piece.readings) assertNotNull(Syllables.split(reading), "${word.simplified} $reading")
            assertTrue(syllable in text.spoken[word.index].readings || syllable == word.pinyin[word.index], "${word.simplified} has no $syllable")
            words++
        }
        assertTrue(words > 1000)
        assertEquals(20, TonePairs.size)
        TonePairs.forEachIndexed { i, (simplified, _, first, second) ->
            assertEquals(i / 5 + 1, first.toneNumber, simplified)
            assertEquals(i % 5 + 1, second.toneNumber, simplified)
        }
    }

    private fun verdict(reading: String, tone: Pair<SoundState, Int>? = null, initial: Pair<SoundState, String>? = null, final: Pair<SoundState, String>? = null, doubt: Double = .1, heavy: Boolean = false): SyllableVerdict {
        val s = Syllables.split(reading)!!
        fun part(state: SoundState, heard: Int, want: Int) = (if (state == SoundState.RIGHT) doubt else 1.5).let { PartVerdict(state, heard, want, it / 5, it) }
        return SyllableVerdict(
            reading,
            part(tone?.first ?: SoundState.RIGHT, (tone?.second ?: s.tone) - 1, s.tone - 1),
            if (s.initial < 0) null else part(initial?.first ?: SoundState.RIGHT, initial?.second?.let(Syllables.INITIALS::indexOf) ?: s.initial, s.initial),
            part(final?.first ?: SoundState.RIGHT, final?.second?.let(Syllables.FINALS::indexOf) ?: s.final, s.final), 0, 20, heavy,
        )
    }

    private val missing = PartVerdict(SoundState.MISSING, 0, 0)

    @Test
    fun oneMistakeIsNamedAtATime() {
        val good = verdict("xing1")
        val mixup = verdict("qi1", initial = SoundState.WRONG to "ch")
        val result = PronunciationResult(listOf(good, mixup), FloatArray(0))
        assertEquals(1, result.first())
        assertEquals(Finding.Mixup(true, "q", "ch", "chi1"), data.finding(mixup))
        assertEquals(Finding.ToneOff(2, 3), data.finding(verdict("qi2", tone = SoundState.WRONG to 3)))
        assertEquals(Finding.Mixup(false, "i", "v", "qu1"), data.finding(verdict("qi1", final = SoundState.WRONG to "v")))
        // There is no recording of lu.
        assertEquals(Finding.Mixup(false, "v", "u", null), data.finding(verdict("lv4", final = SoundState.WRONG to "u")))
        // The i of chi is written like that of qi, but "heard qi, not qi" would say nothing.
        val alike = data.finding(verdict("qi1", final = SoundState.WRONG to "ir")) as Finding.Mixup
        assertEquals(Finding.Mixup(false, "i", "ir", null), alike)
        val en = AppStrings(UiLang.EN)
        assertEquals("the i of zhi" to "the i of yi", alike.label(alike.heard, en) to alike.label(alike.want, en))
        assertEquals(Finding.Good, data.finding(mixup, SoundPart.TONE))
        assertEquals(listOf("x", "ing", ""), good.said.map(good::letters))
        // A light word said heavily is a tip, and comes after every mistake.
        val heavy = verdict("de5", heavy = true)
        assertEquals(Finding.Heavy, data.finding(heavy))
        assertEquals(0, PronunciationResult(listOf(heavy, good), FloatArray(0)).first())
        assertEquals(1, PronunciationResult(listOf(heavy, mixup), FloatArray(0)).first())
        assertEquals("dē can be lighter".replace("ē", "e"), data.advice(PracticeTake(data.practiceText("的", listOf("de5")), PronunciationResult(listOf(heavy), FloatArray(0)), FloatArray(0), null), 0, en).title)
        assertEquals(listOf("yan", ""), verdict("yan2").let { v -> v.said.map(v::letters) })
        assertNull(PronunciationResult(listOf(good, good), FloatArray(0)).first())
        val silent = SyllableVerdict("qi1", missing, missing, missing, -1, -1)
        assertEquals(1, PronunciationResult(listOf(good, silent), FloatArray(0)).first())
        // What could be better comes after a mistake and a syllable that was not said, and is said more softly.
        val close = verdict("qi1", initial = SoundState.BETTER to "ch")
        val tone = verdict("xing1", tone = SoundState.BETTER to 2)
        fun of(vararg all: SyllableVerdict) = PronunciationResult(all.toList(), FloatArray(0))
        assertEquals(listOf(1, 1, 0, null), listOf(of(close, mixup), of(close, silent), of(close, heavy), of(good, good)).map { it.first() })
        assertEquals(data.finding(mixup), data.finding(close))
        val pair = data.practiceText("星期", listOf("xing1", "qi1"))
        fun title(vararg all: SyllableVerdict, at: Int?) = data.advice(PracticeTake(pair, of(*all), FloatArray(0), null), at, en)
        assertEquals("qī sounded a little like chī", title(good, close, at = 1).title)
        assertEquals("xīng sounded a little like the 2nd tone", title(tone, good, at = 0).title)
        // A sentence tells it only when asked, and a flashcard counts as right.
        assertNull(of(good, good, close, good, good).first())
        assertEquals(1, of(good, close).first())
        assertNull(of(good, close).first(hints = false))
        assertTrue("Nothing was wrong" in title(good, close, at = null).text!!)
        for (language in UiLang.entries) {
            val strings = AppStrings(language)
            val text = data.practiceText("星期", listOf("xing1", "qi1"))
            fun advice(second: SyllableVerdict) = data.advice(PracticeTake(text, PronunciationResult(listOf(good, second), FloatArray(0)), FloatArray(0), null), 1, strings)
            assertTrue("chī" in advice(mixup).title && !advice(mixup).text.isNullOrEmpty())
            assertTrue("xīng" in advice(silent).text!!)
        }
    }

    @Test
    fun aMixupHasTwoTonguesOrDifferentAir() {
        val same = ArrayList<String>()
        for (key in data.texts(UiLang.EN).mixups.keys) {
            val (want, heard) = key.split('>')
            val consonant = want in data.consonants
            if (consonant && heard !in data.consonants) continue
            val both = data.compare(want, heard, consonant)
            if (both.want.distance(both.heard) <= SAME_TONGUE) same += key
        }
        assertTrue("b>p" in same || "b>p" !in data.texts(UiLang.EN).mixups, "$same")
        assertTrue("q>ch" !in same && "x>sh" !in same, "$same")
    }

    @Test
    fun progressIsKeptAsText() {
        var progress = PracticeProgress.decode("")
        val bad = PronunciationResult(listOf(verdict("xing1"), verdict("qi1", initial = SoundState.WRONG to "ch")), FloatArray(0))
        repeat(3) { progress = progress.with(bad) }
        val read = PracticeProgress.decode(progress.encode())
        assertEquals(SoundState.WRONG, read.syllable("qi1"))
        assertEquals(SoundState.WRONG, read.cell("qi"))
        assertEquals(SoundState.RIGHT, read.syllable("xing1"))
        assertNull(read.cell("ma"))
        assertEquals(listOf(SoundPart.INITIAL to "q"), read.weakest())
        val close = PracticeProgress.decode(progress.with(PronunciationResult(listOf(verdict("qi1", initial = SoundState.BETTER to "ch")), FloatArray(0))).encode())
        assertEquals(SoundState.BETTER, close.cell("qi"))
        assertTrue(PracticeProgress.decode("rubbish :: a:").isEmpty)
        // One doubtful sound says nothing; the same one again and again is a habit, with or without a remark.
        val doubtful = PronunciationResult(listOf(verdict("xing1", doubt = .6)), FloatArray(0))
        var habit = PracticeProgress.decode("qi1:u iq:gwwwwwww")
        assertEquals(SoundState.RIGHT, habit.syllable("qi1"))
        assertTrue(habit.weakest().isEmpty(), "results of earlier versions")
        repeat(2) { habit = habit.with(doubtful) }
        assertTrue(habit.weakest().isEmpty())
        habit = habit.with(doubtful)
        assertTrue(SoundPart.INITIAL to "x" in habit.weakest())
        assertEquals(SoundState.RIGHT, habit.syllable("xing1"))
    }

    @Test
    fun aRecordingBecomesASoundFile() {
        val file = wav(floatArrayOf(0f, 1f, -1f))
        assertEquals(50, file.size)
        assertEquals("RIFF", file.decodeToString(0, 4))
        assertEquals(32767, (file[46].toInt() and 0xff) or (file[47].toInt() shl 8))
        assertIs<ByteArray>(file)
    }
}
