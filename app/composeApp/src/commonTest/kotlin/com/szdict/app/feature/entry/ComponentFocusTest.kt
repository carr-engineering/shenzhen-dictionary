package com.szdict.app.feature.entry

import com.szdict.core.api.CharacterInfo
import com.szdict.core.api.PartPosition
import engineering.carr.hanzianimator.core.GlyphPoint
import engineering.carr.hanzianimator.core.Stroke
import engineering.carr.hanzianimator.core.StrokeOrder
import engineering.carr.hanzianimator.core.StrokeOutline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComponentFocusTest {
    @Test fun namedGroupsPreserveExactStrokeOccurrences() {
        val flat = listOf(FocusPart("九", listOf(0, 1)), FocusPart("而", (2..7).toList()), FocusPart("大", (8..10).toList()))
        val info = CharacterInfo(parts = listOf("九", "耎"), childParts = mapOf("耎" to listOf("而", "大")))
        val result = alignComponents("㐡", flat, info)
        assertEquals(listOf("九", "耎"), result.map { it.glyph })
        assertEquals((2..10).toList(), result.last().ids)
        assertEquals(flat.drop(1).map { it.ids }, result.last().nested.map { it.ids })
        assertEquals(flat, alignComponents("㐡", flat, info.copy(childParts = mapOf("耎" to listOf("大", "而")))))
    }

    @Test fun enclosingStrokeCanBeWrittenLast() {
        val flat = listOf(FocusPart("火", (0..3).toList()), FocusPart("廾", (4..6).toList()), FocusPart("辶", (7..9).toList()))
        val info = CharacterInfo(parts = listOf("辶", "灷"), childParts = mapOf("灷" to listOf("火", "廾")),
            positions = listOf(PartPosition.OUTER, PartPosition.INNER))
        val result = alignComponents("䢠", flat, info)
        assertEquals(listOf("辶", "灷"), result.map { it.glyph })
        assertEquals((0..6).toList(), result[1].ids)
    }

    @Test fun sharedPathsAreSelectableThroughEitherOwner() {
        val cauldron = alignComponents("釜", listOf(FocusPart("父", listOf(0, 1)), FocusPart("金", (2..9).toList())), null)
        assertEquals(setOf(2, 3), cauldron[0].ids.intersect(cauldron[1].ids.toSet()))
        val parts = alignComponents("㔺", listOf(FocusPart("十", listOf(0, 1)), FocusPart("一", listOf(2)),
            FocusPart("丨", listOf(3)), FocusPart("乚", listOf(4))), null)
        assertEquals(listOf("十", "一", "十", "乚"), parts.map { it.glyph })
        assertEquals(listOf(2, 3), parts[2].ids)
    }

    @Test fun structuralExpressionsUseInkInsteadOfRawCodes() {
        assertFalse(FocusPart("⿰𠃌丿", listOf(1,2)).hasGlyph)
        assertFalse(FocusPart("&U-i019;", listOf(1,2)).hasGlyph)
        assertTrue(FocusPart("𠃜", listOf(3,4,5,6)).hasGlyph)
    }

    @Test fun contextualFormsStayFirstAndUnavailableFormsDisappear() {
        val forms = wordForms("法", "法", listOf("法", "灋", "㳒", "法"))
        val supported = setOf("法", "㳒")
        val menu = formOptions(forms, emptyList(), supported::contains)
        assertEquals(listOf("法", "㳒"), menu.inWord)
        assertTrue(menu.canChoose)
        assertFalse(formOptions(forms, emptyList()) { it == "法" }.canChoose)
        val bell = wordForms("钟", "钟声", listOf("鐘聲", "鐘", "钟声"))
        assertEquals(listOf("钟", "鐘"), bell)
        val also = otherForms(bell, mapOf("钟" to CharacterInfo(traditional = listOf("鍾", "鐘"))))
        assertEquals(listOf("鍾"), also)
        assertEquals(listOf("鐘", "钟"), wordForms("鐘", "鐘聲", listOf("钟声")))
        assertEquals(listOf("发", "發", "髮"), wordForms("发", "𠀀发发", listOf("𠀀發髮")))
    }

    private fun order(glyph: String, labels: List<String>, slots: List<Int>, lines: List<Pair<Int, Int>>) =
        StrokeOrder(glyph, lines.mapIndexed { i, (x, y) ->
            Stroke(i, StrokeOutline.EMPTY, listOf(GlyphPoint(x.toFloat(), y.toFloat()), GlyphPoint(x + 1f, y + 1f)),
                isRadical = i == 0, componentIndex = slots[i])
        }, labels)

    @Test fun occurrenceIdentityAndOrderBoundaries() {
        val points = listOf(0 to 0, 0 to 100, 100 to 0, 100 to 100)
        val model = order("林", listOf("木", "木"), listOf(0, 0, 1, 1), points)
        val parent = FocusPart("林", listOf(1, 2, 4, 5))
        fun split(indices: List<Int>) = focusChildren(
            order("森", listOf("木","林"), listOf(0,1,1,0,1,1),
                listOf(50 to 0) + indices.take(2).map { points[it] } + listOf(50 to 5) + indices.drop(2).map { points[it] }),
            parent, model, null,
        )
        val valid = split(listOf(1, 0, 2, 3))
        assertEquals(listOf(1, 2), valid[0].ids)
        assertEquals(listOf(4, 5), valid[1].ids)
        assertTrue(split(listOf(0, 2, 1, 3)).isEmpty())
        assertTrue(focusChildren(model, parent, model, null).isEmpty())
        assertEquals("1–5, 13", strokeRanges(listOf(0,1,2,3,4,12)))
    }

    @Test fun tallLeftComponentIsNotTheMiddleOfTheRightStack() {
        val drawing = order("㑴", listOf("亻", "帚", "又"), listOf(0, 1, 2), listOf(20 to 50, 58 to 15, 60 to 90))
        val info = CharacterInfo(parts = listOf("亻", "⿱帚又"), positions = listOf(PartPosition.LEFT, PartPosition.RIGHT))
        assertEquals(listOf(PartPosition.LEFT, PartPosition.TOP, PartPosition.BOTTOM),
            focusChildren(drawing, FocusPart("㑴", listOf(0, 1, 2)), drawing, info).map { it.position })
    }

    @Test fun flattenedRightHandStackHasTopAndBottom() {
        val order = order("㳒", listOf("氵", "大", "厶"), listOf(0,1,2), listOf(10 to 50, 85 to 20, 85 to 80))
        assertEquals(listOf(PartPosition.LEFT, PartPosition.TOP, PartPosition.BOTTOM),
            focusChildren(order, FocusPart("㳒", listOf(0,1,2)), order, null).map { it.position })
    }
}
