package com.szdict.app.feature.pronunciation

import androidx.compose.ui.unit.dp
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

    /** VOICE-122: phones held sideways, and neither upright phones, nor tablets, nor a small window. */
    @Test
    fun practiceFillsTheWindowOfAPhoneHeldSideways() {
        assertTrue(needsPracticeStage(956.dp, 440.dp) && needsPracticeStage(667.dp, 375.dp))
        for ((width, height) in listOf(440.dp to 956.dp, 1366.dp to 1024.dp, 1024.dp to 1366.dp, 480.dp to 400.dp)) {
            assertTrue(!needsPracticeStage(width, height), "$width x $height")
        }
    }

    @Test
    fun everySyllableHasAMovingMouth() {
        for ((syllable, clip) in data.clips) {
            assertNotNull(Syllables.split(syllable), syllable)
            val plan = assertNotNull(data.mouthPlan(syllable))
            assertTrue(plan.from < clip.open && plan.till > clip.end, syllable)
            var ms = plan.from
            while (ms <= plan.till) {
                val pose = plan.at(ms).pose
                assertTrue(pose.tongue.all { it.isFinite() } && pose.jaw in -.01f..1.6f, "$syllable at $ms")
                ms += 25
            }
        }
    }

    /** While the lips are shut for b, p, m and f the tongue lies on the jaw and does not go down ahead of it. */
    @Test
    fun theTongueGoesDownWithTheJaw() {
        for (syllable in listOf("ma1", "ba4", "pa4", "fa3", "mai3")) {
            val plan = data.mouthPlan(syllable)!!
            val open = data.clips.getValue(syllable).open.toFloat()
            val steps = (0..30).map { plan.at(open - 100 + it * 20).pose }
            for ((a, b) in steps.zipWithNext()) if (b.jaw > a.jaw + .02f) assertTrue(b.tongue[9] > a.tongue[9] - 3, syllable)
        }
    }

    /** Every recorded word moves the mouth from its first sound to its last, and each syllable has its own stretch of time. */
    @Test
    fun everyRecordedWordHasAMovingMouth() {
        val track = data.track(data.practiceText("星期", listOf("xing1", "qi1")))
        assertEquals("xing1_qi1", track.recording)
        assertEquals(track.plan.keys.map { it.first }.sorted(), track.plan.keys.map { it.first })
        assertTrue(track.plan.till > track.spans.last().endInclusive)
        assertTrue(generateSequence(0f) { it + 10 }.takeWhile { it < track.spans.last().endInclusive }.any { ms -> track.plan.at(ms).breath?.puff == true }, "the q of qi has no air")
        var words = 0
        for (syllable in data.clips.keys) for (word in data.words(syllable)) {
            val t = data.track(data.practiceText(word.simplified, word.pinyin))
            assertEquals(word.pinyin.size, t.spans.size, word.simplified)
            for ((a, b) in t.spans.zipWithNext()) assertTrue(a.start < a.endInclusive && a.endInclusive <= b.start, "${word.simplified} ${t.spans}")
            for (i in t.spans.indices) assertEquals(i, t.plan.indexAt(t.rest(i)), word.simplified)
            var ms = t.plan.from
            while (ms <= t.plan.till) { assertTrue(t.plan.at(ms).pose.tongue.all { it.isFinite() }, "${word.simplified} at $ms"); ms += 40 }
            words++
        }
        assertTrue(words > 1000, "$words")
        // The voice of 有 creaks in its middle: that is no border.
        assertTrue(data.wordSpans("mei2_you3")!![1].start in 560f..640f)
    }

    /** The lines look like the tones of a textbook, and no tone like another one (VOICE-107). */
    @Test
    fun tonesLookAsTheySound() {
        fun rise(line: FloatArray) = line.last() - line.first()
        for (before in listOf(null, 1, 2, 3, 4)) for (after in listOf(null, 1, 2, 3, 4, 5)) {
            val of = (1..4).associateWith { data.toneGuide(it, before, after).line }
            val at = "$before $after"
            assertTrue(of.getValue(1).min() > 3.8f && of.getValue(1).let { it.max() - it.min() } < 1, at)
            assertTrue(rise(of.getValue(2)) > 1 && of.getValue(2).min() > 2, at)
            assertTrue(of.getValue(3).min() < 1.7f && of.getValue(3)[5] < of.getValue(3)[0], at)
            assertTrue(rise(of.getValue(4)) < -2, at)
        }
        assertTrue((1..4).all { t -> data.toneGuide(t).stray.all { it in .3f..0.76f } })
        // Said as a second tone before a third, whatever is written.
        assertTrue(rise(data.toneGuides(data.practiceText("你好", listOf("ni3", "hao3")))[0].line) > 0)
        val sentence = data.practiceText(AnalysedPassage("好", DictMode.MANDARIN, SegmentationMode.HANZI, 1, emptyList(), emptyList()))
        assertEquals(sentence.spoken.size, data.toneGuides(sentence).size)
    }

    /** The line goes where the sound is: over a recording, over one syllable, and over the learner's voice, who is faster. */
    @Test
    fun theLineFollowsWhatIsHeard() {
        val track = data.track(data.practiceText("星期", listOf("xing1", "qi1")))
        val (first, second) = track.spans
        assertEquals(500f, SoundMap.whole(track).at(500f))
        val one = SoundMap.one(track, 1, 100f, 700f)
        assertEquals(listOf(second.start, second.endInclusive), listOf(one.at(100f), one.at(700f)))
        assertEquals(one.from, one.at(-500f))
        val own = SoundMap.own(track, listOf(200f..400f, 410f..700f))
        assertEquals(listOf(first.start, second.start, second.endInclusive), listOf(own.at(200f), own.at(410f), own.at(700f)))
        assertTrue((0..90).map { own.at(it * 10f) }.zipWithNext().all { (a, b) -> a <= b })
        val half = SoundMap.own(track, listOf(null, 100f..400f))
        assertEquals(second.start, half.at(100f))
        val sentence = data.track(data.practiceText("这个很好吃", listOf("zhe4", "ge5", "hen3", "hao3", "chi1")))
        assertEquals(listOf(0, 2, 4), listOf(0, 2, 4).map(sentence::syllableAt))
        assertTrue(sentence.spans.zipWithNext().all { (a, b) -> a.endInclusive <= b.start })
    }

    /** With MOUTH_CHECK: what is drawn at some moments, to compare with `design/pronunciation/human.mjs`. */
    @Test
    fun drawnLikeTheDesign() {
        val out = StringBuilder()
        for (syllable in listOf("nv3", "ma1", "qi1", "shi4", "fa3", "zhuang1", "lai2")) for (share in listOf(.1f, .35f, .5f, .7f, .9f)) {
            val plan = data.mouthPlan(syllable)!!
            val ms = plan.from + (plan.till - plan.from) * share
            val now = plan.at(ms)
            val layers = mouthLayers(now)
            out.append("$syllable $ms POSE ${now.voiced} ${now.breath?.puff} ${now.breath?.t} ${now.breath?.left} ${now.pose.flat().joinToString(",")}\n")
            assertTrue(layers.size > 50 && layers.all { l -> (0 until l.shape.count).all { l.shape.numbers[it].isFinite() } }, syllable)
            for (l in layers) out.append("$syllable $ms ${l.ink}${if (l.ink == MouthInk.CROWN || l.ink == MouthInk.SHADE) l.back else ""} ${l.width} ${l.alpha} ").append((0 until l.shape.count).joinToString(",") { "${l.shape.numbers[it]}" }).append('\n')
        }
        System.getenv("MOUTH_CHECK")?.let { File(it).writeText(out.toString()) }
    }

    /** A swipe down the chart keeps its speed when it drifts sideways at the edge of the table, and ends where nothing moves any more. */
    @Test
    fun aSwipeDriftingAtTheEdgeGoesOn() {
        val down = androidx.compose.ui.geometry.Offset(6f, -40f)
        assertEquals(down, usedUp(down, down.copy(x = 0f)))
        val slanted = androidx.compose.ui.geometry.Offset(20f, -30f)
        assertEquals(slanted, usedUp(slanted, slanted.copy(y = 0f)))
        assertEquals(androidx.compose.ui.geometry.Offset(6f, 0f), usedUp(down, down.copy(y = 0f)))
        assertEquals(androidx.compose.ui.geometry.Offset.Zero, usedUp(down, androidx.compose.ui.geometry.Offset.Zero))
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
