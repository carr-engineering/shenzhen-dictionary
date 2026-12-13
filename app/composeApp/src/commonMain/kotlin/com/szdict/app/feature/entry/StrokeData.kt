package com.szdict.app.feature.entry

import androidx.compose.runtime.Composable
import com.szdict.app.ui.kit.codePointStrings
import engineering.carr.hanzianimator.core.StrokeOrder
import engineering.carr.hanzianimator.data.StrokeOrderProvider
import kotlin.coroutines.cancellation.CancellationException

/**
 * The app-wide stroke-graphics provider (shenzhen-hanzi-animator bundled dataset, MED-061/071): one
 * instance for the process so its bounded caches are shared by every entry (MED-081).
 */
@Composable
internal expect fun rememberStrokeProvider(): StrokeOrderProvider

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

/** One STROKES card: a character of the displayed headword and its other-script form, if different (MED-062). */
internal data class StrokeCharacter(val character: String, val alternate: String?, val displayedIsSimplified: Boolean)

/**
 * Pairs each [characters] entry with the character at the same position of the other-script headword
 * (CC-CEDICT simplified and traditional headwords align by code point). A length mismatch or an
 * identical form gives no alternate.
 */
internal fun strokeCharacters(characters: List<String>, simplified: String, traditional: String, displayedIsSimplified: Boolean): List<StrokeCharacter> {
    val shown = codePointStrings(if (displayedIsSimplified) simplified else traditional)
    val other = codePointStrings(if (displayedIsSimplified) traditional else simplified)
    val aligned = shown.size == other.size
    return characters.map { c ->
        val index = shown.indexOf(c)
        val alt = if (aligned && index >= 0) other[index].takeIf { it != c } else null
        StrokeCharacter(c, alt, displayedIsSimplified)
    }
}
