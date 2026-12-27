package com.szdict.recognition.ocr2

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The second look at a region in which the detector joined several lines ([SecondLook]). */
class SecondLookTest {
    private val angle = -20 * PI / 180

    /** Page position of ([u], [v]) in a frame turned by [angle] about (500, 500). */
    private fun turned(u: Double, v: Double) = Pair(500 + u * cos(angle) - v * sin(angle), 500 + u * sin(angle) + v * cos(angle))

    private fun box(u0: Double, v0: Double, u1: Double, v1: Double, part: Boolean = false) = TextBox(
        listOf(turned(u0, v0), turned(u1, v0), turned(u1, v1), turned(u0, v1)).flatMap { listOf(it.first.toFloat(), it.second.toFloat()) }.toFloatArray(),
        0.9f, part = part,
    )

    /** The pixels of two rows of thickness 40, joined at their left end, lying at [angle]. */
    private fun region(): IntArray {
        val out = ArrayList<Int>()
        for (y in 0 until 1000) for (x in 0 until 1000) {
            val u = (x - 500) * cos(angle) + (y - 500) * sin(angle)
            val v = -(x - 500) * sin(angle) + (y - 500) * cos(angle)
            if (u in -200.0..200.0 && (v in -60.0..-20.0 || v in 20.0..60.0) || u in -200.0..-160.0 && v in -60.0..60.0) { out.add(x); out.add(y) }
        }
        return out.toIntArray()
    }

    private val neighbour = box(-150.0, 120.0, 100.0, 150.0)

    @Test
    fun theCutOutIsLevelAndBoxesReturnToThePage() {
        val look = assertNotNull(SecondLook.at(region(), 1.0, 1.0, listOf(neighbour)))
        assertTrue(look.width % 32 == 0 && look.height % 32 == 0)
        assertTrue(look.width < 400 && look.height < 200, "small beside the page: ${look.width} x ${look.height}")
        // Level in the cut-out is the neighbour's direction on the page.
        val p = look.toPage(floatArrayOf(10f, 10f, 110f, 10f, 110f, 40f, 10f, 40f))
        assertEquals(100 * cos(angle), (p[2] - p[0]).toDouble(), 0.5)
        assertEquals(100 * sin(angle), (p[3] - p[1]).toDouble(), 0.5)
        assertEquals(30 * cos(angle), (p[7] - p[1]).toDouble(), 0.5)
        // The region is seen whole, with its middle in the middle.
        val middle = look.toPage(FloatArray(8) { (if (it % 2 == 0) look.pageWidth else look.pageHeight) / 2f })
        assertEquals(500f, middle[0], 6f)
        assertEquals(500f, middle[1], 6f)
    }

    @Test
    fun theCutOutShowsThePage() {
        val pixels = region()
        val page = BgrImage(1000, 1000, ByteArray(3_000_000))
        for (i in pixels.indices step 2) for (c in 0 until 3) page.data[(pixels[i + 1] * 1000 + pixels[i]) * 3 + c] = -1
        val look = assertNotNull(SecondLook.at(pixels, 1.0, 1.0, listOf(neighbour)))
        val cut = look.cut(page)
        // The gap between the rows is level now: one dark pixel row right through it, right of the join.
        val dark = (0 until cut.height).filter { y -> (cut.width / 2 until cut.width / 2 + 50).all { x -> (cut.data[(y * cut.width + x) * 3].toInt() and 0xFF) < 40 } }
        assertTrue(dark.any { abs(it - cut.height / 2) <= 2 })
    }

    @Test
    fun aLineRunningOffTheCutOutWidensIt() {
        val look = assertNotNull(SecondLook.at(region(), 1.0, 1.0, listOf(neighbour)))
        val inside = floatArrayOf(20f, 20f, 100f, 20f, 100f, 50f, 20f, 50f)
        val left = floatArrayOf(0f, 20f, 100f, 20f, 100f, 50f, 0f, 50f)
        assertFalse(look.cutOff(inside))
        assertTrue(look.cutOff(left))
        val wider = assertNotNull(look.wider(listOf(inside, left)))
        assertTrue(wider.width > look.width)
        assertEquals(look.height, wider.height)
        // The added part is on the left: the right edge shows the same place.
        fun right(l: SecondLook) = l.toPage(FloatArray(8) { if (it % 2 == 0) l.pageWidth.toFloat() else 0f })
        assertEquals(right(look)[0], right(wider)[0], 2f)
        assertEquals(right(look)[1], right(wider)[1], 2f)
    }

    @Test
    fun smallPrintIsNotLookedAtAgain() {
        val pixels = (0 until 5).flatMap { y -> (0 until 100).flatMap { x -> listOf(x, y) } }.toIntArray()
        assertNull(SecondLook.at(pixels, 1.0, 1.0, emptyList()))
    }

    @Test
    fun sharesAreMeasuredInTurnedBoxes() {
        val whole = box(-100.0, -20.0, 100.0, 20.0).points
        val half = box(0.0, -20.0, 200.0, 20.0).points
        assertEquals(1.0, SecondLook.share(whole, whole), 0.01)
        assertEquals(0.5, SecondLook.share(whole, half), 0.07)
        assertEquals(0.0, SecondLook.share(whole, box(-100.0, 40.0, 100.0, 80.0).points), 0.01)
        assertTrue(SecondLook.alike(whole, half))
        assertFalse(SecondLook.alike(whole, box(-100.0, -60.0, 100.0, 60.0).points))
    }

    @Test
    fun aRegionWithHolesIsReported() {
        // Two rows joined at both ends: the border of the hole between them comes before the outline.
        val map = FloatArray(400 * 200) { i ->
            val x = i % 400
            val y = i / 400
            if (x in 50..349 && y in 40..159 && !(x in 80..319 && y in 70..129)) 0.9f else 0.01f
        }
        val regions = ArrayList<IntArray>()
        DbPostProcess.boxes(map, 400, 200, 400, 200, 0.3f, 0.6f, 1.5, 100, regions = regions)
        assertEquals(1, regions.size)
        assertEquals(300 * 120 - 240 * 60, regions[0].size / 2)
    }
}
