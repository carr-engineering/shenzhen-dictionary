package com.szdict.app.feature.entry

import engineering.carr.hanzianimator.codec.PackedCharacter
import engineering.carr.hanzianimator.codec.StrokeChild
import engineering.carr.hanzianimator.core.GlyphPoint
import engineering.carr.hanzianimator.core.Stroke
import engineering.carr.hanzianimator.core.StrokeOrder
import engineering.carr.hanzianimator.core.StrokeOutline
import kotlin.test.Test
import kotlin.test.assertEquals

/** How the stroke pack's two groupings become the parts of the Parts section (ENT-128). */
class PackedStrokesTest {
    private fun shown(glyph: String, leaves: List<String>, leafOf: List<Int>, children: List<String>, childOf: List<Int>): Pair<List<String>?, List<Int?>> {
        val line = listOf(GlyphPoint(0f, 0f), GlyphPoint(9f, 9f))
        val strokes = leafOf.mapIndexed { i, leaf -> Stroke(i, StrokeOutline.EMPTY, line, isRadical = i == 0, componentIndex = leaf) }
        val order = PackedCharacter(StrokeOrder(glyph, strokes, leaves), null, children.map { StrokeChild(it, null) }, childOf).byShownParts()
        assertEquals(strokes.map { it.isRadical }, order.strokes.map { it.isRadical })
        return order.components to order.strokes.map { it.componentIndex }
    }

    @Test fun aNamedChildIsOnePart() = assertEquals(
        listOf("九", "耎") to listOf(0, 0, 1, 1, 1, 1),
        shown("㐡", listOf("九", "而", "大"), listOf(0, 0, 1, 1, 2, 2), listOf("九", "耎"), listOf(0, 0, 1, 1, 1, 1)))

    @Test fun aChildWithoutACharacterOpensIntoItsParts() = assertEquals(
        listOf("士", "冖", "儿") to listOf(0, 1, 2, 2),
        shown("売", listOf("士", "冖", "儿"), listOf(0, 1, 2, 2), listOf("士", "⿱冖儿"), listOf(0, 1, 1, 1)))

    @Test fun aRadicalIsNeverSplitBetweenChildren() {
        assertEquals(listOf("囗") to listOf(0, 0, 0),
            shown("囗", listOf("囗"), listOf(0, 0, 0), listOf("冂", "一"), listOf(0, 0, 1)))
        // 行 is written on both sides of 首.
        assertEquals(listOf("行", "首") to listOf(0, 1, 0),
            shown("衜", listOf("行", "首"), listOf(0, 1, 0), listOf("彳", "首", "亍"), listOf(0, 1, 2)))
    }

    @Test fun repeatedPartsKeepTheirOwnStrokes() = assertEquals(
        listOf("木", "木") to listOf(0, 0, 1, 1),
        shown("林", listOf("木", "木"), listOf(0, 0, 1, 1), listOf("木", "木"), listOf(0, 0, 1, 1)))
}
