package com.szdict.app.feature.entry

import androidx.compose.runtime.Composable
import com.szdict.core.api.EntryCard
import engineering.carr.hanzianimator.codec.PackedCharacter
import engineering.carr.hanzianimator.core.Stroke
import engineering.carr.hanzianimator.core.StrokeOrder
import engineering.carr.hanzianimator.data.PackedStrokeOrderProvider
import engineering.carr.hanzianimator.data.StrokeDataSource
import engineering.carr.hanzianimator.data.StrokeOrderProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlin.coroutines.cancellation.CancellationException

/**
 * The app-wide stroke-graphics provider (the animator's stroke pack `strokes/strokes.hzp`,
 * MED-061/071): one instance for the process so its bounded cache is shared by every entry (MED-081).
 */
@Composable
internal expect fun rememberStrokeProvider(): StrokeOrderProvider

/**
 * Draws characters from the pack [source] reads: the file stays packed in memory (about 1 MB) and
 * each character is built when it is asked for. The scope lives as long as the process.
 */
internal fun packedStrokes(source: StrokeDataSource): StrokeOrderProvider {
    val pack = PackedStrokeOrderProvider(source, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    return object : StrokeOrderProvider {
        override suspend fun strokeOrder(character: String): StrokeOrder? = pack.character(character)?.byShownParts()
    }
}

/**
 * The strokes grouped as the Parts section names them (ENT-128): by direct child (九 + 耎), except
 * that a child without a character of its own (`⿱冖儿`) opens into its smallest parts, and a
 * smallest part, a radical, is never split between children (囗 stays whole).
 */
internal fun PackedCharacter.byShownParts(): StrokeOrder {
    val leaves = order.components ?: return order
    val leafOf = order.strokes.map { it.componentIndex ?: return order }
    val split = leafOf.indices.groupBy({ leafOf[it] }, { childOfStroke[it] }).values
        .map { it.toSet() }.filter { it.size > 1 }.flatten().toSet()
    val shown = children.indices.filter { it !in split && FocusPart(children[it].label, emptyList()).hasGlyph }.toSet()
    val slots = LinkedHashMap<Pair<Boolean, Int>, Int>()
    val labels = ArrayList<String>()
    val strokes = order.strokes.mapIndexed { i, s ->
        val child = childOfStroke[i]
        val whole = child in shown
        val slot = slots.getOrPut(whole to if (whole) child else leafOf[i]) {
            labels += if (whole) children[child].label else leaves[leafOf[i]]
            labels.lastIndex
        }
        Stroke(s.index, s.outline, s.median, s.isRadical, slot)
    }
    return StrokeOrder(order.character, strokes, labels)
}

/**
 * Stroke graphics of each character that has a valid record (stroke count > 0, MED-070). Reading
 * never fails the entry: a missing or unreadable record simply has no strokes (ENT-108, MED-082).
 */
internal suspend fun loadStrokeOrders(provider: StrokeOrderProvider, characters: List<String>): Map<String, StrokeOrder> {
    val out = LinkedHashMap<String, StrokeOrder>()
    for (character in characters) {
        val order = try {
            provider.strokeOrder(character)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
        if (order != null && order.strokeCount > 0) out[character] = order
    }
    return out
}

internal fun contextualForms(glyph: String, word: EntryCard): List<String> =
    wordForms(glyph, word.headword, listOf(word.simplified, word.traditional) + word.alternateForms)
