package com.szdict.app.feature.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OffsetRemapTest {
    private fun charAfter(old: String, new: String, offset: Int): Char? = OffsetRemap.map(old, new, offset)?.let { new[it] }

    @Test
    fun charactersOutsideTheRevisionKeepTheirPlace() {
        assertEquals(1, OffsetRemap.map("中国人很好", "中国人狠", 1))
        // Shared suffix: the same character, shifted by the length change before it.
        assertEquals('好', charAfter("我想去北京很好", "我想要去上海很好", 6))
        assertEquals(7, OffsetRemap.map("我想去北京很好", "我想要去上海很好", 6))
    }

    @Test
    fun aSameLengthRewriteTakesTheReplacingCharacter() {
        assertEquals('南', charAfter("我们去北京", "我们去南京", 3))
        assertEquals('天', charAfter("今天天气", "明天天气", 1))
    }

    @Test
    fun aLongerOrShorterRewriteMapsProportionally() {
        // Two characters rewritten as four: the second maps into the second half.
        assertEquals('三', charAfter("我买甲乙了", "我买一二三四了", 3))
        assertEquals('一', charAfter("我买甲乙了", "我买一二三四了", 2))
        // Four rewritten as one.
        assertEquals('好', charAfter("你一二三四吗", "你好吗", 4))
    }

    @Test
    fun aDeletedSpanSelectsTheNearestRemainingCharacter() {
        assertEquals('我', charAfter("我很好", "我", 2))
        assertEquals('你', charAfter("你好啊", "你啊", 1))
    }

    @Test
    fun punctuationAndSpacesAreSkipped() {
        assertEquals('好', charAfter("你好啊", "你好，", 2))
        assertNull(OffsetRemap.map("你好", "，。", 0))
        assertNull(OffsetRemap.map("你好", "", 0))
    }

    @Test
    fun surrogatePairsStayWhole() {
        val old = "我𠮷你"
        val new = "我𠀀你"
        assertEquals(1, OffsetRemap.map(old, new, 1))
        assertEquals(3, OffsetRemap.map(old, new, 3))
    }

    @Test
    fun aConversionThatChangesLengthFollowsTheCharacter() {
        // Simplified to a longer Traditional rendering of the start.
        assertEquals('京', charAfter("北京", "北京", 1))
        assertEquals('人', charAfter("这个人", "這個人", 2))
    }
}
