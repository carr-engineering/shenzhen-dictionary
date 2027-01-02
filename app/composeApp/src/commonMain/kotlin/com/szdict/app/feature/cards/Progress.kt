package com.szdict.app.feature.cards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.UiLang

/** A day of the calendar. */
internal class Civil(val year: Int, val month: Int, val day: Int)

/** The date of an epoch day (Howard Hinnant's `civil_from_days`). */
internal fun civil(epochDay: Int): Civil {
    val z = epochDay + 719468
    val era = z.floorDiv(146097)
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val month = if (mp < 10) mp + 3 else mp - 9
    return Civil(yoe + era * 400 + if (month <= 2) 1 else 0, month, doy - (153 * mp + 2) / 5 + 1)
}

/** Monday is 0. */
internal fun weekday(epochDay: Int): Int = (epochDay + 3).mod(7)

internal enum class Span { DAYS, WEEKS, MONTHS }

/** One square: the cards of a day, a week or a month that begins on [from]. */
internal class Cell(val column: Int, val row: Int, val from: Int, val cards: Int)

/** The squares of [span] from the first day with cards to [today]. */
internal fun cells(perDay: Map<Int, Int>, today: Int, span: Span): List<Cell> {
    val first = perDay.filterValues { it > 0 }.keys.minOrNull() ?: return emptyList()
    val days = first..maxOf(today, first)
    return when (span) {
        Span.DAYS -> { val start = first - weekday(first); days.map { Cell((it - start) / 7, (it - start) % 7, it, perDay[it] ?: 0) } }
        Span.WEEKS -> {
            val weeks = days.groupBy { it - weekday(it) }
            val begin = civil(weeks.keys.min())
            weeks.map { (monday, own) -> civil(monday).let { c -> Cell((c.year - begin.year) * 12 + c.month - begin.month, (c.day - 1) / 7, monday, own.sumOf { perDay[it] ?: 0 }) } }
        }
        Span.MONTHS -> {
            val year = civil(first).year
            days.groupBy { civil(it).let { c -> c.year * 12 + c.month - 1 } }.map { (m, own) -> Cell(m % 12, m / 12 - year, own.first(), own.sumOf { perDay[it] ?: 0 }) }
        }
    }
}

/** How dark a square is, 0 (none) to 4. */
internal fun shade(cards: Int, span: Span): Int = if (cards <= 0) 0 else 1 + when (span) { Span.DAYS -> listOf(8, 16, 26); Span.WEEKS -> listOf(45, 80, 115); Span.MONTHS -> listOf(200, 350, 480) }.count { cards >= it }

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private fun month(m: Int, strings: AppStrings) = if (strings.lang == UiLang.EN) MONTHS[m - 1] else "${m}月"
internal fun date(day: Int, strings: AppStrings, year: Boolean = false): String = civil(day).let { c ->
    if (strings.lang == UiLang.EN) "${c.day} ${MONTHS[c.month - 1]}" + if (year) " ${c.year}" else "" else (if (year) "${c.year}年" else "") + "${c.month}月${c.day}日"
}

/** CARD-040: what was done, a square for each day, week or month. Not there before the first card. */
@Composable
internal fun ProgressBox(perDay: Map<Int, Int>, today: Int, modifier: Modifier = Modifier) {
    if (perDay.values.none { it > 0 }) return
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var span by remember { mutableIntStateOf(0) }
    val kind = Span.entries[span]
    val cells = remember(perDay, today, kind) { cells(perDay, today, kind) }
    var picked by remember(kind) { mutableStateOf<Cell?>(null) }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = palette.panel, border = androidx.compose.foundation.BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            val at = picked
            val (big, small) = if (at != null) at.cards to strings.text(if (at.cards == 1) "card, {0}" else "cards, {0}", named(at, kind, strings)) else when (kind) {
                Span.DAYS -> perDay.count { it.value > 0 }.let { it to strings.text(if (it == 1) "day with flashcards since {0}" else "days with flashcards since {0}", date(cells.first().from, strings, year = true)) }
                Span.WEEKS -> cells.last().cards to strings.text("cards this week")
                Span.MONTHS -> cells.last().cards to strings.text("cards this month")
            }
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(8.dp)) {
                Text(grouped(big), Modifier.alignByBaseline(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = palette.fg)
                Text(small, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
            }
            SegmentedPillRow(listOf("Days", "Weeks", "Months").map { strings.text(it) }, span, { span = it }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 40.dp)
            Squares(cells, kind, picked, big = "$big $small") { picked = if (picked?.from == it.from) null else it }
        }
    }
}

private fun named(cell: Cell, span: Span, strings: AppStrings): String = when (span) {
    Span.DAYS -> date(cell.from, strings, year = true)
    Span.WEEKS -> date(cell.from, strings) + " – " + date(cell.from + 6, strings, year = true)
    Span.MONTHS -> civil(cell.from).let { c -> if (strings.lang == UiLang.EN) "${MONTHS[c.month - 1]} ${c.year}" else "${c.year}年${c.month}月" }
}

@Composable
private fun Squares(cells: List<Cell>, span: Span, picked: Cell?, big: String, onPick: (Cell) -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    // One hue from light to dark.
    val ramp = remember(palette) { listOf(palette.bgSoft) + listOf(.3f, .5f, .75f, 1f).map { lerp(palette.panel, palette.accent, it) } }
    val columns = if (span == Span.MONTHS) 12 else cells.maxOf { it.column } + 1
    val rows = when (span) { Span.DAYS -> 7; Span.WEEKS -> 5; Span.MONTHS -> cells.maxOf { it.row } + 1 }
    val side = if (span == Span.MONTHS) 44.dp else 36.dp
    val label = MaterialTheme.typography.labelSmall
    Row(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val step: Dp = when (span) { Span.MONTHS -> (maxWidth - side) / 12; Span.WEEKS -> 30.dp; Span.DAYS -> 20.dp }.coerceAtMost(44.dp)
            Row {
                Box(Modifier.width(side).height(TOP + step * rows)) {
                    val names = when (span) {
                        Span.DAYS -> listOf(0 to "Mon", 2 to "Wed", 4 to "Fri").map { it.first to strings.text(it.second) }
                        Span.WEEKS -> listOf(0 to "1.", 2 to "3.", 4 to "5.")
                        Span.MONTHS -> civil(cells.first().from).year.let { y -> List(rows) { it to "${y + it}" } }
                    }
                    for ((r, n) in names) Text(n, Modifier.offset(y = TOP + step * r), style = label, color = palette.muted, maxLines = 1)
                }
                val scroll = rememberScrollState()
                LaunchedEffect(span, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
                Box(Modifier.weight(1f, fill = false).horizontalScroll(scroll)) {
                    Box(Modifier.size(step * columns, TOP + step * rows)) {
                        val marks = if (span == Span.MONTHS) List(12) { it to (if (strings.lang == UiLang.EN) MONTHS[it].take(1) else "${it + 1}") }
                        else cells.filter { it.row == 0 || it.from == cells.first().from }.map { it.column to civil(it.from).month }.distinctBy { it.second to it.first / 6 }.fold(emptyList<Pair<Int, Int>>()) { kept, m -> if (kept.isNotEmpty() && (kept.last().second == m.second || m.first - kept.last().first < (if (span == Span.DAYS) 2 else 1))) kept else kept + m }.map { it.first to month(it.second, strings) }
                        for ((c, n) in marks) if (span != Span.WEEKS || c % 2 == 0) Text(n, Modifier.offset(x = step * c), style = label, color = palette.muted, maxLines = 1, softWrap = false)
                        val ink = palette.fg
                        Canvas(
                            Modifier.offset(y = TOP).size(step * columns, step * rows).semantics { contentDescription = big }
                                .pointerInput(cells) { detectTapGestures { p -> val s = step.toPx(); cells.firstOrNull { it.column == (p.x / s).toInt() && it.row == (p.y / s).toInt() }?.let(onPick) } },
                        ) {
                            val s = step.toPx()
                            val gap = (s * .12f).coerceAtLeast(2.dp.toPx())
                            val r = CornerRadius((s * .18f).coerceAtMost(6.dp.toPx()))
                            for (c in cells) {
                                val at = Offset(c.column * s, c.row * s)
                                val color: Color = ramp[shade(c.cards, span)]
                                drawRoundRect(color, at, Size(s - gap, s - gap), r)
                                if (c.from == picked?.from) drawRoundRect(ink, at, Size(s - gap, s - gap), r, style = Stroke(2.dp.toPx()))
                            }
                        }
                    }
                }
            }
        }
    }
}

private val TOP = 18.dp
