package com.szdict.app.feature.entry

import com.szdict.app.ui.kit.WithTooltip
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.theme.LocalIsDark
import engineering.carr.hanzianimator.compose.StrokeOrderCanvas
import engineering.carr.hanzianimator.compose.StrokeOrderController
import engineering.carr.hanzianimator.compose.StrokeOrderDefaults
import engineering.carr.hanzianimator.compose.StrokeOrderMode
import engineering.carr.hanzianimator.compose.StrokeOrderStyle
import engineering.carr.hanzianimator.compose.rememberStrokeOrderController
import engineering.carr.hanzianimator.core.StrokeOrder

/** The two modes of a stroke card (MED-062): it opens animating; practice is entered from a button. */
internal enum class StrokePaneMode { ANIMATION, PRACTICE }

/** Panes per row at compact / medium / expanded widths (ENT-066). */
internal fun strokeColumns(width: Dp): Int = when {
    width < 600.dp -> 1
    width < 840.dp -> 2
    else -> 3
}

/** Canvas cap so a whole card fits on short screens (MED-060). */
internal fun strokeCanvasCap(windowHeight: Dp): Dp =
    if (windowHeight > 0.dp) (windowHeight - 260.dp).coerceIn(180.dp, 420.dp) else 420.dp

/**
 * STROKES tab (ENT-066, MED-060…070): one card per distinct character with stroke data. Every card
 * starts animating at once; practice is the guided quiz of shenzhen-hanzi-animator. A card whose
 * character differs between scripts can switch to the other form.
 */
@Composable
internal fun StrokesTab(cards: List<StrokeCharacter>, orders: Map<String, StrokeOrder>, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val canvasCap = strokeCanvasCap(windowHeight)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = strokeColumns(maxWidth)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            cards.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { card -> StrokePane(card, orders, canvasCap, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Ink & brick (MED-063): ink, brick, stone, rose, sepia, indigo-grey — part 1 first. */
internal val LightStrokePartColors = listOf(
    Color(0xFF221F1A), Color(0xFFA53A2B), Color(0xFF7D766A), Color(0xFFC77B6A), Color(0xFF7A5A24), Color(0xFF5A6478),
)

/** Ink & brick for dark surfaces, in the same part order. */
internal val DarkStrokePartColors = listOf(
    Color(0xFFEAE4D8), Color(0xFFD46A58), Color(0xFFA69E8F), Color(0xFFE8A091), Color(0xFFC49A4E), Color(0xFF97A0B4),
)

@Composable
private fun strokeStyle(): StrokeOrderStyle {
    val palette = LocalDictionaryPalette.current
    return StrokeOrderDefaults.style(
        dark = LocalIsDark.current,
        outlineColor = palette.muted.copy(alpha = 0.16f),
        completedStrokeColor = palette.fg.copy(alpha = 0.92f),
        activeStrokeColor = palette.fg.copy(alpha = 0.92f),
        radicalStrokeColor = palette.accent,
        hintColor = palette.accent.copy(alpha = 0.58f),
        traceColor = palette.tone(3),
        gridColor = palette.border.copy(alpha = 0.6f),
        // MED-063: strokes take the colour of their component (Ink & brick palette, component-tree
        // order); characters without a component mapping keep radical colouring.
        componentColors = if (LocalIsDark.current) DarkStrokePartColors else LightStrokePartColors,
    )
}

@Composable
private fun StrokePane(card: StrokeCharacter, orders: Map<String, StrokeOrder>, canvasCap: Dp, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val alternateOrder = card.alternate?.let { orders[it] }?.takeIf { it.strokeCount > 0 }
    var showAlternate by rememberSaveable(card.character) { mutableStateOf(false) }
    val order = if (showAlternate && alternateOrder != null) alternateOrder else orders.getValue(card.character)
    val controller = rememberStrokeOrderController(order)
    var mode by rememberSaveable(card.character) { mutableStateOf(StrokePaneMode.ANIMATION) }
    val canPractice = order.supportsPractice   // MED-070: unusable medians still render, without practice

    LaunchedEffect(controller, mode, canPractice) {
        when {
            mode == StrokePaneMode.PRACTICE && canPractice && controller.startQuiz() -> Unit
            else -> { mode = StrokePaneMode.ANIMATION; controller.play() }
        }
    }

    Surface(modifier.padding(top = 4.dp), shape = RoundedCornerShape(16.dp), color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(order.character, style = MaterialTheme.typography.headlineSmall, color = palette.fg)
                Text(strings.text("{0} strokes", order.strokeCount), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                Spacer(Modifier.weight(1f))
                if (alternateOrder != null) {
                    ScriptSwitch(
                        toTraditional = card.displayedIsSimplified != showAlternate,
                        target = if (showAlternate) card.character else alternateOrder.character,
                        onClick = { showAlternate = !showAlternate },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            val canvasLabel = strings.text("Stroke order of {0}", order.character)
            StrokeOrderCanvas(
                controller = controller,
                modifier = Modifier.widthIn(max = canvasCap).fillMaxWidth().aspectRatio(1f).semantics { contentDescription = canvasLabel },
                style = strokeStyle(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                strokeFeedback(mode, controller, order, strings),
                style = MaterialTheme.typography.bodyMedium,
                color = if (controller.isQuizComplete) palette.tone(3) else palette.muted,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.heightIn(min = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when (mode) {
                    StrokePaneMode.ANIMATION -> {
                        // MED-063: Replay restarts from the first stroke even mid-animation (play() alone resumes).
                        PaneButton(Icons.Rounded.Replay, strings.text("Replay stroke order")) { controller.stop(); controller.play() }
                        if (canPractice) PaneTextButton(Icons.Rounded.Draw, strings.text("Practice")) { mode = StrokePaneMode.PRACTICE }
                    }
                    StrokePaneMode.PRACTICE -> {
                        PaneButton(Icons.Rounded.Lightbulb, strings.text("Show next stroke hint"), enabled = !controller.isQuizComplete) { controller.showHint() }
                        PaneButton(Icons.Rounded.Replay, strings.text("Reset practice")) { controller.startQuiz() }   // MED-068
                        PaneButton(
                            if (controller.outlineVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            if (controller.outlineVisible) strings.text("Hide outline") else strings.text("Show outline"),
                        ) { controller.outlineVisible = !controller.outlineVisible }
                        PaneTextButton(Icons.Rounded.PlayArrow, strings.text("Watch")) { controller.stopQuiz(); mode = StrokePaneMode.ANIMATION }
                    }
                }
            }
        }
    }
}

/**
 * Compact text switch to the other script's form, e.g. `Trad. 聽` (MED-062). Its end is pulled into
 * the card padding by the button's own end padding, so the label lines up with the card's content edge.
 */
@Composable
private fun ScriptSwitch(toTraditional: Boolean, target: String, onClick: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val label = if (toTraditional) strings.text("Trad. {0}", target) else strings.text("Simp. {0}", target)
    val description = if (toTraditional) strings.text("Show traditional form {0}", target) else strings.text("Show simplified form {0}", target)
    val endPadding = 8.dp
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 40.dp).offset(x = endPadding).semantics { contentDescription = description },
        contentPadding = PaddingValues(start = 10.dp, end = endPadding),
        colors = ButtonDefaults.textButtonColors(contentColor = palette.accent),
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}

/** Status line under the canvas (MED-064, MED-067). */
internal fun strokeFeedback(mode: StrokePaneMode, controller: StrokeOrderController, order: StrokeOrder, strings: AppStrings): String = when {
    mode == StrokePaneMode.ANIMATION -> if (controller.isAnimating) strings.text("Playing stroke order") else strings.text("Stroke order")
    controller.mode != StrokeOrderMode.Quiz -> strings.text("Practice")
    controller.isQuizComplete -> strings.text("Complete!")
    controller.hintVisible -> strings.text("Follow the hint for stroke {0} of {1}", controller.currentStroke + 1, order.strokeCount)
    controller.mistakesOnCurrentStroke > 0 -> strings.text("Try stroke {0} again", controller.currentStroke + 1)
    else -> strings.text("Draw stroke {0} of {1}", controller.currentStroke + 1, order.strokeCount)
}

@Composable
private fun PaneButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    WithTooltip(description) {
        OutlinedIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(40.dp),
            colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = palette.accent, disabledContentColor = palette.accent.copy(alpha = 0.35f)),
            border = BorderStroke(1.dp, palette.border),
        ) { Icon(icon, contentDescription = description, modifier = Modifier.size(21.dp)) }
    }
}

@Composable
private fun PaneTextButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.height(40.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
