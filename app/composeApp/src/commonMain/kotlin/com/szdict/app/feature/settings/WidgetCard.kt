package com.szdict.app.feature.settings

import com.szdict.app.ui.kit.keepTextSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.feature.hsk.WidgetMeanings
import com.szdict.app.feature.hsk.WidgetReading
import com.szdict.app.feature.hsk.WidgetRow
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.TonedReadingText
import com.szdict.app.ui.kit.codePointStrings
import com.szdict.app.ui.kit.tonedHanzi
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.theme.LocalIsDark
import com.szdict.core.api.DictMode
import com.szdict.core.api.Reading
import com.szdict.core.api.Script
import com.szdict.core.api.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Settings service key for the [WidgetShelf]; absent on Web, which has no widgets (SET-068). */
internal const val SETTINGS_SERVICE_WIDGETS = "settings.widgets"

/** SET-026: after this many visits to Settings without a widget, the card shrinks to its one-line row. */
internal const val WidgetCardFullVisits = 5

/** The HSK levels a new widget starts with (SET-061): 1–3. */
internal const val NewWidgetLevelMask = 0b111

/**
 * SET-026: the home-screen widgets as Settings sees them. Implemented on Android and iOS only.
 */
interface WidgetShelf {
    /** HSK word widgets placed now: both Android styles; every iOS size, Lock Screen included. */
    suspend fun count(): Int

    /** True when [add] opens the launcher's own add sheet (Android pinning); otherwise the card shows a guide. */
    val canAdd: Boolean

    /** Asks the launcher to add a widget; false when it can't, and the guide is shown instead. */
    fun add(): Boolean

    /** Whether a widget was ever placed; the platform records it the first time [count] is above 0. */
    val everPlaced: Boolean

    /** Counts one visit to Settings while no widget is placed and returns the total so far. */
    fun recordVisit(): Int

    /** The app's name as the launcher's widget list shows it, in the system language (深圳词典 on a Chinese phone). */
    val appLabel: String

    /** Today's word exactly as a new widget would show it (SET-063, [NewWidgetLevelMask]); null when unavailable. */
    suspend fun sample(mode: DictMode): WidgetRow?
}

/** The card's state, kept by the screen so that a list item scrolled out and back counts no extra visit. */
@Stable
internal class WidgetCardModel(val shelf: WidgetShelf) {
    var count by mutableStateOf<Int?>(null)
    var visits by mutableIntStateOf(0)
    var sample by mutableStateOf<WidgetRow?>(null)
}

/** Counts the widgets and this visit once per Settings visit, and picks the sample word for [mode]. */
@Composable
internal fun rememberWidgetCardModel(shelf: WidgetShelf, mode: DictMode): WidgetCardModel {
    val model = remember(shelf) { WidgetCardModel(shelf) }
    LaunchedEffect(model) {
        val placed = shelf.count()
        if (placed == 0) model.visits = shelf.recordVisit()
        model.count = placed
    }
    LaunchedEffect(model, mode) { model.sample = shelf.sample(mode) }
    return model
}

/** What the card shows (SET-026). */
internal enum class WidgetCardState { FULL, ROW_ADD, ROW_COUNT }

internal fun widgetCardState(count: Int, everPlaced: Boolean, visits: Int): WidgetCardState = when {
    count > 0 -> WidgetCardState.ROW_COUNT
    everPlaced || visits > WidgetCardFullVisits -> WidgetCardState.ROW_ADD
    else -> WidgetCardState.FULL
}

/**
 * SET-026: the card above the settings list. With no widget placed it shows the real Tone colours
 * widget with today's word on a small home-screen scene and one button; after [WidgetCardFullVisits]
 * visits, or once a widget has been placed and removed, it is a one-line row; with widgets placed
 * it says how many and offers another. There is no dismiss button.
 */
@Composable
internal fun WidgetCard(model: WidgetCardModel, settings: Settings, ios: Boolean, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val shelf = model.shelf
    var guide by remember { mutableStateOf(false) }
    // Some launchers accept the pin request and show nothing (a vivo, with its shortcut permission off).
    var asked by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val placed = model.count ?: return
    val add: () -> Unit = {
        if (shelf.canAdd && shelf.add()) {
            asked = true
            // The launcher places the widget after its own sheet closes: look again for a while.
            scope.launch {
                repeat(20) {
                    delay(1_500)
                    val now = shelf.count()
                    if (now != model.count) { model.count = now; return@launch }
                }
            }
        } else {
            guide = true
        }
    }
    Column(modifier) {
        when (widgetCardState(placed, shelf.everPlaced, model.visits)) {
            WidgetCardState.FULL -> FullCard(model.sample, settings, if (shelf.canAdd) strings.text("Add widget") else strings.text("Show me how"), add, Modifier)
            WidgetCardState.ROW_ADD -> WidgetRowLine(strings.text("Add today’s word to your home screen"), null, add, Modifier)
            WidgetCardState.ROW_COUNT -> WidgetRowLine(
                if (placed == 1) strings.text("1 widget on your home screen") else strings.text("{0} widgets on your home screen", placed),
                strings.text("Add another"), add, Modifier,
            )
        }
        if (asked) {
            val palette = LocalDictionaryPalette.current
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(strings.text("Nothing opened?"), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                TextButton(onClick = { guide = true }, colors = ButtonDefaults.textButtonColors(contentColor = palette.accent)) {
                    Text(strings.text("Show me how"))
                }
            }
        }
    }
    if (guide) AddWidgetGuide(ios, shelf.appLabel) { guide = false }
}

@Composable
private fun FullCard(sample: WidgetRow?, settings: Settings, action: String, onAdd: () -> Unit, modifier: Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeScene(sample, settings)
            Text(
                strings.text("Today’s word on your home screen"),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                strings.text("A new HSK word every day, in your tone colors. Tap it to open the word."),
                style = MaterialTheme.typography.bodyMedium, color = palette.muted,
            )
            Button(
                onClick = onAdd,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.bg),
            ) { Text(action, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** A home screen in miniature: app icons on a soft wallpaper, and the widget beside them. */
@Composable
private fun HomeScene(sample: WidgetRow?, settings: Settings) {
    val dark = LocalIsDark.current
    val wallpaper = if (dark) listOf(Color(0xFF2A3440), Color(0xFF2B3528)) else listOf(Color(0xFFC9DAE6), Color(0xFFDCE7D4))
    val icon = if (dark) Color(0x33FFFFFF) else Color(0x8CFFFFFF)
    Box(
        Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(wallpaper))
            .clearAndSetSemantics { },
    ) {
        Column(Modifier.align(Alignment.CenterStart).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(2) { Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(icon)) }
                }
            }
        }
        if (sample != null) SampleWidget(sample, settings, 148.dp, Modifier.align(Alignment.CenterEnd).padding(end = 16.dp))
    }
}

/**
 * The small Tone colours widget (SET-062) drawn in Compose: headword and reading in tone colours,
 * the first meaning, the speaker button, the HSK badge and the faint first character in the
 * bottom-right corner.
 */
@Composable
internal fun SampleWidget(row: WidgetRow, settings: Settings, side: Dp, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val mode = settings.dictionaryMode
    val headword = if (settings.script(mode) == Script.TRADITIONAL) row.trad.ifEmpty { row.simp } else row.simp
    val syllables = WidgetReading.syllables(mode, row.reading)
    val reading = Reading(row.reading, row.reading, syllables.map { it.text }, syllables.map { it.tone })
    val level = row.levels.filter { it in 1..7 && NewWidgetLevelMask and (1 shl (it - 1)) != 0 }.minOrNull() ?: row.levels.minOrNull()
    val first = codePointStrings(headword).firstOrNull().orEmpty()
    Box(
        modifier.size(side).clip(RoundedCornerShape(22.dp)).background(palette.bg).border(1.dp, palette.border, RoundedCornerShape(22.dp)),
    ) {
        Text(
            first, color = palette.muted.copy(alpha = 0.12f), fontSize = (side.value * 0.62f).sp,
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = side * 0.13f, y = side * 0.2f),
        )
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    tonedHanzi(headword, reading, settings.toneColors, palette), color = palette.fg,
                    fontSize = 26.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f),
                )
                Box(Modifier.size(28.dp).border(1.dp, palette.border, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                }
            }
            TonedReadingText(reading, settings.toneColors, MaterialTheme.typography.bodyMedium, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                WidgetMeanings.of(row).firstOrNull().orEmpty(), style = MaterialTheme.typography.bodySmall, color = palette.fg,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            if (level != null) {
                val colour = palette.hskColors[level - 1]
                Text(
                    if (level == 7) "HSK 7–9" else "HSK $level", color = colour, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.border(1.dp, colour, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun WidgetRowLine(text: String, action: String?, onAdd: () -> Unit, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    val clickable = if (action == null) Modifier.clickable(role = Role.Button, onClick = onAdd) else Modifier
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Row(
            clickable.heightIn(min = 56.dp).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Widgets, contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge, color = palette.fg, modifier = Modifier.weight(1f))
            if (action != null) {
                TextButton(onClick = onAdd, colors = ButtonDefaults.textButtonColors(contentColor = palette.accent)) { Text(action) }
            } else {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.muted, modifier = Modifier.padding(end = 6.dp))
            }
        }
    }
}

/** SET-026: three steps for adding the widget by hand (iOS always; Android when the launcher can't pin). */
@Composable
private fun AddWidgetGuide(ios: Boolean, appLabel: String, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val steps = if (ios) listOf(
        strings.text("Touch and hold an empty spot on your Home Screen until the apps jiggle."),
        strings.text("Tap Edit, then Add Widget."),
        strings.text("Search for {0}, choose a size and tap Add Widget.", appLabel),
    ) else listOf(
        strings.text("Touch and hold an empty spot on your home screen."),
        strings.text("Tap Widgets."),
        strings.text("Find {0}, then drag a widget onto your home screen.", appLabel),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = keepTextSize { Text(strings.text("Add {0} to your home screen", appLabel)) },
        text = keepTextSize {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                steps.forEachIndexed { index, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${index + 1}", color = palette.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(14.dp))
                        Text(step, color = palette.fg)
                    }
                }
            }
        },
        confirmButton = keepTextSize { TextButton(onClick = onDismiss) { Text(strings.text("Got it")) } },
        containerColor = palette.panel,
    )
}
