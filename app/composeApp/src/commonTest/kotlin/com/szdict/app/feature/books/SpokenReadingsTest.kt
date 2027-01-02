package com.szdict.app.feature.books

import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.PassageSegment
import com.szdict.core.api.Reading
import com.szdict.core.api.SegmentationMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the voice is told (ARCH-211). */
class SpokenReadingsTest {
    /** "我 wo3|银行 yin2 hang2|，": a word without a reading has no entry. */
    private fun passage(words: String): AnalysedPassage {
        val segments = ArrayList<PassageSegment>()
        val text = StringBuilder()
        for (w in words.split('|')) {
            val parts = w.split(' ')
            val syllables = parts.drop(1)
            segments += PassageSegment(text.length, parts[0].length, syllables.isNotEmpty(), segments.size, Reading("", syllables.joinToString(" "), syllables.map { it.dropLast(1) }, syllables.map { it.last().digitToInt() }), syllables.isNotEmpty())
            text.append(parts[0])
        }
        return AnalysedPassage(text.toString(), DictMode.MANDARIN, SegmentationMode.HANZI, 1, segments, emptyList())
    }

    private fun marked(words: String): String = passage(words).let { SpokenReadings.of(it).mark(it.text, 0) }

    @Test
    fun everyCharacterHasItsReading() {
        assertEquals("我{wo3}得{dei3}去{qu4}银{yin2}行{hang2}，好{hao3}吗{ma5}", marked("我 wo3|得 dei3|去 qu4|银行 yin2 hang2|，|好 hao3|吗 ma5"))
        assertEquals("绿{lv4}𠀀{he1}厶", marked("绿 lü4|𠀀 he1|厶"))
        assertEquals("我得去银行", "我{wo3}得{dei3}去{qu4}银{yin2}行{hang2}".withoutReadings())
    }

    @Test
    fun partOfATextAndAnotherScript() {
        val p = passage("我 wo3|得 dei3|走 zou3")
        assertEquals("得{dei3}走{zou3}", SpokenReadings.of(p).mark("得走", 1))
        // A line break of the photo stands between the characters.
        assertEquals("我{wo3} 得{dei3}", SpokenReadings.of(p).at(3) { listOf(0, 9, 1)[it] }.mark("我 得", 0))
    }

    @Test
    fun oneAndNotFollowTheNextTone() {
        assertEquals("一{yi2}个{ge4}", marked("一个 yi1 ge4"))
        assertEquals("一{yi4}天{tian1}", marked("一 yi1|天 tian1"))
        assertEquals("不{bu2}是{shi4}", marked("不 bu4|是 shi4"))
        assertEquals("不{bu4}好{hao3}", marked("不 bu4|好 hao3"))
        assertEquals("对{dui4}不{bu5}起{qi3}", marked("对不起 dui4 bu5 qi3"))
        assertEquals("看{kan4}一{yi5}看{kan4}", marked("看 kan4|一 yi1|看 kan4"))
        for (same in listOf("统一 tong3 yi1|大 da4", "第一 di4 yi1|次 ci4", "十一 shi2 yi1|个 ge4", "一 yi1|九 jiu3", "一月 yi1 yue4", "一 yi1|年级 nian2 ji2", "一 yi1")) {
            assertEquals(true, "一{yi1}" in marked(same), same)
        }
    }

    @Test
    fun datesAndNumbersStayAsTheVoiceKnowsThem() {
        assertEquals("他{ta1}2024年5月3日来{lai2}", marked("他 ta1|2024|年 nian2|5|月 yue4|3|日 ri4|来 lai2"))
        assertEquals("第3章讲{jiang3}", marked("第 di4|3|章 zhang1|讲 jiang3"))
        assertEquals("3只{zhi1}猫{mao1}", marked("3|只 zhi1|猫 mao1"))
        assertEquals("3:30下午走{zou3}", marked("3:30|下午 xia4 wu3|走 zou3"))
        assertEquals("去{qu4}年{nian2}", marked("去年 qu4 nian2"))
    }
}
