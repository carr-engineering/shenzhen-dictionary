package com.szdict.app.ui.kit

import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.EnglishSegment
import com.szdict.core.api.EnglishWord
import com.szdict.core.api.PassageSegment
import com.szdict.core.api.Reading
import com.szdict.core.api.SegmentationMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a screen reader finds inside a passage (GLB-084, GLB-122). */
class PassageTargetsTest {
    private val hello = Reading("nǐ hǎo", "ni3 hao3", listOf("ni", "hao"), listOf(3, 3))
    private val none = Reading("", "", emptyList(), emptyList())

    // 你好 is a word, 𠀀 a covered character without one, "bus stop" two English words, ， nothing.
    private val passage = AnalysedPassage(
        text = "你好，𠀀bus stop",
        mode = DictMode.MANDARIN, segmentation = SegmentationMode.HANZI, generation = 1,
        segments = listOf(PassageSegment(0, 2, true, 1, hello, true), PassageSegment(3, 2, false, 0, none, false)),
        coveredOffsets = listOf(0, 1, 3, 5, 9),
        english = listOf(EnglishSegment(5, 8, "bus stop", listOf(EnglishWord(5, 3), EnglishWord(9, 4)))),
    )

    @Test
    fun everyWordIsOneNamedTarget() {
        assertEquals(
            listOf(TextTarget(0, 2, "你好, nǐ hǎo"), TextTarget(3, 5, "𠀀"), TextTarget(5, 8, "bus"), TextTarget(9, 13, "stop")),
            passageTargets(passage, withReadings = true),
        )
    }

    @Test
    fun hiddenReadingsAreNotSpoken() {
        assertEquals(listOf("你好", "𠀀", "bus", "stop"), passageTargets(passage, withReadings = false).map { it.label })
    }
}
