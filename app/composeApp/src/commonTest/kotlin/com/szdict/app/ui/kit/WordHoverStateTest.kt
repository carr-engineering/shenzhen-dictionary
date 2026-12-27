package com.szdict.app.ui.kit

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** TXT-137: while a voice moves the page only a mouse that moves points at words. */
class WordHoverStateTest {
    @Test
    fun aMovingMousePointsAtWordsWhileThePageMoves() {
        val state = WordHoverState().apply { pageMoves = true }
        state.pointerAt(Offset(10f, 10f))
        assertTrue(state.pointedAt)
        state.pointerAt(Offset(12f, 10f))
        assertTrue(state.pointedAt)
    }

    @Test
    fun aWordSlidingUnderAStillMouseIsNotPointedAt() {
        val state = WordHoverState().apply { pageMoves = true }
        state.pointerAt(Offset(10f, 10f))
        state.pointerAt(Offset(10f, 10f))
        assertFalse(state.pointedAt)
        state.pageMoves = false
        assertTrue(state.pointedAt)
    }
}
