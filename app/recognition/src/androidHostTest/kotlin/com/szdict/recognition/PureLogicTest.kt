package com.szdict.recognition

import com.szdict.recognition.ocr.Box
import com.szdict.recognition.ocr.Geometry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PureLogicTest {
    @Test
    fun quadContainmentWorksForRotatedAndFlippedQuads() {
        val q = Quad(Point(10f, 0f), Point(20f, 10f), Point(10f, 20f), Point(0f, 10f))
        assertTrue(q.contains(10f, 10f))
        assertFalse(q.contains(1f, 1f))
        val flipped = Quad(q.bottomRight, q.bottomLeft, q.topLeft, q.topRight)
        assertTrue(flipped.contains(10f, 10f))
        assertEquals(Point(10f, 10f), q.center)
    }

    @Test
    fun readingOrderSplitsColumnsThenRows() {
        // Two columns of three rows, given shuffled; expected column-major order.
        val boxes = listOf(
            "R2" to Box(430.0, 105.0, 590.0, 150.0), "L3" to Box(35.0, 176.0, 195.0, 220.0), "L1" to Box(35.0, 35.0, 195.0, 80.0),
            "R1" to Box(430.0, 36.0, 590.0, 80.0), "L2" to Box(36.0, 105.0, 195.0, 150.0), "R3" to Box(430.0, 175.0, 590.0, 220.0),
        )
        assertEquals(listOf("L1", "L2", "L3", "R1", "R2", "R3"), Geometry.readingOrder(boxes, false) { it.second }.map { it.first })
        // Vertical columns read right to left.
        val columns = listOf("left" to Box(45.0, 10.0, 90.0, 240.0), "right" to Box(125.0, 10.0, 170.0, 240.0))
        assertEquals(listOf("right", "left"), Geometry.readingOrder(columns, true) { it.second }.map { it.first })
    }
}
