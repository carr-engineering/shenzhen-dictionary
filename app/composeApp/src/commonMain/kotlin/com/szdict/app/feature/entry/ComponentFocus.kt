package com.szdict.app.feature.entry

import com.szdict.app.ui.kit.codePointStrings
import com.szdict.core.api.CharacterInfo
import com.szdict.core.api.PartPosition
import engineering.carr.hanzianimator.core.GlyphPoint
import engineering.carr.hanzianimator.core.Stroke
import engineering.carr.hanzianimator.core.StrokeOrder
import kotlin.math.abs

/** IDs are always zero-based paths in the original drawing, including repeated components. */
internal data class FocusPart(
    val glyph: String,
    val ids: List<Int>,
    val slot: Int = 0,
    val position: PartPosition = PartPosition.PART,
    val radical: Boolean = false,
    val nested: List<FocusPart> = emptyList(),
) {
    val hasGlyph = glyph != "？" && glyph != "?" && codePointStrings(glyph).size == 1
}

internal fun strokeRanges(ids: List<Int>): String {
    val spans = mutableListOf<String>()
    var i = 0
    while (i < ids.size) {
        val start = ids[i] + 1
        while (i + 1 < ids.size && ids[i + 1] == ids[i] + 1) i++
        val end = ids[i++] + 1
        spans += if (start == end) "$start" else "$start–$end"
    }
    return spans.joinToString(", ")
}

/** Align by Unicode scalar, including a repeated simplified character with different counterparts. */
internal fun wordForms(glyph: String, headword: String, forms: List<String>): List<String> {
    val shown = codePointStrings(headword)
    val aligned = forms.distinct().map(::codePointStrings).filter { it.size == shown.size }
    return (listOf(glyph) + shown.indices.filter { shown[it] == glyph }.flatMap { i -> aligned.map { it[i] } }).distinct()
}

internal fun otherForms(inWord: List<String>, info: Map<String, CharacterInfo>): List<String> =
    inWord.flatMap { ch -> info[ch]?.let { it.simplified + it.traditional }.orEmpty() }.distinct() - inWord.toSet()

internal data class FormOptions(val inWord: List<String>, val other: List<String>) {
    val canChoose get() = inWord.size + other.size > 1
}

internal fun formOptions(context: List<String>, alternatives: List<String>, available: (String) -> Boolean) =
    FormOptions(context.filter(available), alternatives.filter(available))

private data class Centers(val x: List<Float>, val y: List<Float>)
private fun centers(strokes: List<Stroke>): Centers {
    val points = strokes.flatMap { it.median }
    fun axis(value: (GlyphPoint) -> Float): List<Float> {
        val lo = points.minOf(value)
        val size = (points.maxOf(value) - lo).coerceAtLeast(1f)
        return strokes.map { s -> ((s.median.minOf(value) + s.median.maxOf(value)) / 2 - lo) / size }
    }
    return Centers(axis { it.x }, axis { it.y })
}

/**
 * A standalone drawing may have a different order or shape from this occurrence. Gate reuse
 * on the locations of individual strokes in normalized coordinates, not just their count.
 * Never use dictionary stroke numbers to index a different drawing.
 */
internal fun focusChildren(root: StrokeOrder, part: FocusPart, model: StrokeOrder?, info: CharacterInfo?): List<FocusPart> {
    if (part.nested.isNotEmpty()) return part.nested.mapIndexed { i, child ->
        child.copy(position = info?.positions?.getOrNull(i) ?: child.position, radical = child.glyph == info?.radical)
    }
    if (model == null || model.character != part.glyph || model.componentCount < 2 ||
        model.strokeCount != part.ids.size || model.strokes.any { it.componentIndex == null } ||
        part.ids.any { it !in root.strokes.indices } || part.ids.distinct().size != part.ids.size) return emptyList()
    val actual = part.ids.map { root.strokes[it] }
    if (actual.any { it.median.isEmpty() } || model.strokes.any { it.median.isEmpty() }) return emptyList()
    val physical = centers(actual)
    val labels = model.components.orEmpty()
    val slots = labels.indices.map { j -> model.strokes.indices.filter { model.strokes[it].componentIndex == j } }
    if (slots.any { it.isEmpty() }) return emptyList()
    if (model !== root) {
        val reference = centers(model.strokes)
        // The 7th and 8th strokes of 重 exchange order in 鍾. A permutation is harmless
        // within the same child, but never move a stroke across a component boundary.
        fun close(i: Int, j: Int) = abs(physical.x[i] - reference.x[j]) <= .19f &&
            abs(physical.y[i] - reference.y[j]) <= .19f
        for (slot in slots) {
            if (slot.all { close(it, it) }) continue
            val owner = mutableMapOf<Int, Int>()
            fun match(i: Int, seen: MutableSet<Int>): Boolean {
                for (j in slot) {
                    if (!close(i, j) || !seen.add(j)) continue
                    val old = owner[j]
                    if (old == null || match(old, seen)) {
                        owner[j] = i
                        return true
                    }
                }
                return false
            }
            if (!slot.all { match(it, mutableSetOf()) }) return emptyList()
        }
    }
    val xs = slots.map { group -> group.map { physical.x[it] }.average() }
    val ys = slots.map { group -> group.map { physical.y[it] }.average() }
    val horizontal = xs.max() - xs.min() >= ys.max() - ys.min()
    val axis = if (horizontal) xs else ys
    val across = if (horizontal) ys else xs
    val flat = labels.mapIndexed { j, glyph ->
        val position = when {
            info == null -> null
            info.parts == labels -> info.positions.getOrNull(j)
            // A flattened sibling can span both rows. Keep the known side of
            // the direct child (e.g. 亻 sits left of 帚 over 又 in 㑴).
            info.parts.size == 2 && labels.size > 2 && labels.count { it == glyph } == 1 &&
                info.parts.count { it == glyph } == 1 && info.parts.any { it.isNotEmpty() && it[0] in "⿰⿱⿲⿳" } ->
                info.positions.getOrNull(info.parts.indexOf(glyph))
            else -> null
        }
        // When the artwork flattens an IDS subtree (㳒 = 氵 beside 大 over 厶),
        // distinguish stacked pieces by their own axis instead of calling 大 the middle.
        val peers = axis.indices.filter { abs(axis[it] - axis[j]) < .16 }
        val cross = peers.map { across[it] }
        val where = position?.takeUnless { it == PartPosition.PART } ?: when {
            cross.max() - cross.min() >= .25 && across[j] == cross.min() -> if (horizontal) PartPosition.TOP else PartPosition.LEFT
            cross.max() - cross.min() >= .25 && across[j] == cross.max() -> if (horizontal) PartPosition.BOTTOM else PartPosition.RIGHT
            axis.max() - axis.min() < .22 -> PartPosition.PART
            axis[j] == axis.min() -> if (horizontal) PartPosition.LEFT else PartPosition.TOP
            axis[j] == axis.max() -> if (horizontal) PartPosition.RIGHT else PartPosition.BOTTOM
            else -> PartPosition.MIDDLE
        }
        val ids = slots[j].map { part.ids[it] }
        val radical = when {
            labels.count { it == info?.radical } == 1 -> glyph == info?.radical
            info?.radical in labels && glyph != info?.radical -> false
            else -> slots[j].toSet() == model.radicalStrokeIndexes
        }
        FocusPart(glyph, ids, j, where, radical)
    }
    return alignComponents(part.glyph, flat, info)
}

/** Keep occurrence IDs from this drawing. A shared path is painted and played only once. */
internal fun alignComponents(glyph: String, flat: List<FocusPart>, info: CharacterInfo?): List<FocusPart> {
    val labels = flat.map { it.glyph }
    if (glyph == "釜" && labels == listOf("父", "金") && flat.map { it.ids.size } == listOf(2, 8)) {
        return listOf(flat[0].copy(ids = flat[0].ids + flat[1].ids.take(2)), flat[1])
    }
    if (glyph == "㔺" && labels == listOf("十", "一", "丨", "乚") && flat.map { it.ids.size } == listOf(2, 1, 1, 1)) {
        return listOf(flat[0], flat[1], flat[2].copy(glyph = "十", ids = flat[1].ids + flat[2].ids), flat[3])
    }
    if (info == null || info.parts.size !in 2 until flat.size) return flat
    // Group only complete, ordered matches, e.g. 九 + 而 + 大 → 九 + 耎.
    // Keep the original children for zoom even if 耎 has no standalone drawing.
    // A lower-left enclosure like 辶 is written last but comes first in its IDS.
    val order = if (info.positions.firstOrNull() == PartPosition.OUTER && info.parts.size == 2 &&
        labels.last() == info.parts.first() && labels.first() != labels.last()) listOf(1, 0)
        else info.parts.indices.toList()
    var at = 0
    val groups = order.map { i ->
        val name = info.parts[i]
        val position = info.positions.getOrNull(i) ?: PartPosition.PART
        if (labels.getOrNull(at) == name) {
            flat[at++].copy(slot = i, position = position)
        } else {
            val names = info.childParts[name] ?: return flat
            if (names.size < 2 || names.any { it == "？" || it == "?" } ||
                labels.drop(at).take(names.size) != names) return flat
            val children = flat.subList(at, at + names.size).mapIndexed { j, child -> child.copy(slot = j) }
            at += names.size
            FocusPart(name, children.flatMap { it.ids }.sorted(), i, position, name == info.radical, children)
        }
    }
    return if (at == flat.size) groups.sortedBy { it.slot } else flat
}
