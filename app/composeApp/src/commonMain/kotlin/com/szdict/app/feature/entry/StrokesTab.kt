package com.szdict.app.feature.entry

import com.szdict.app.ui.kit.growingWithText
import com.szdict.app.ui.kit.LocalReduceMotion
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Print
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.LocalSession
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.theme.LocalIsDark
import engineering.carr.strokes.compose.StrokeOrderCanvas
import engineering.carr.strokes.compose.StrokeOrderController
import engineering.carr.strokes.compose.StrokeOrderDefaults
import engineering.carr.strokes.compose.StrokeOrderMode
import engineering.carr.strokes.compose.StrokeOrderStyle
import engineering.carr.strokes.compose.rememberStrokeOrderController
import engineering.carr.strokes.core.StrokeAnimationConfig
import engineering.carr.strokes.core.StrokeOrder
import com.szdict.core.api.EntryCard
import com.szdict.core.api.StrokeSpeed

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
 * starts animating at once; practice is the guided quiz of the Shenzhen Strokes library. Each card shares
 * the available drawings and the active form with its DICT explorer.
 */
@Composable
internal fun StrokesTab(cards: List<ExplorerState>, word: EntryCard, actions: EntryActions, orders: Map<String, StrokeOrder>, modifier: Modifier = Modifier, onPrint: (() -> Unit)? = null) {
    val strings = appStrings()
    val density = LocalDensity.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val canvasCap = strokeCanvasCap(windowHeight)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = strokeColumns(maxWidth)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            cards.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { card -> StrokePane(card, word, actions, orders, canvasCap, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            // MED-092: a printable practice sheet of the whole word.
            if (onPrint != null && cards.isNotEmpty()) PaneTextButton(Icons.Rounded.Print, strings.text("Print practice sheet"), onPrint)
        }
    }
}

/** Stroke playback and practice always use ink, including the indexing radical. */
@Composable
internal fun strokeStyle(): StrokeOrderStyle {
    val palette = LocalDictionaryPalette.current
    val ink = palette.fg.copy(alpha = 0.92f)
    return StrokeOrderDefaults.style(
        dark = LocalIsDark.current,
        outlineColor = palette.muted.copy(alpha = 0.16f),
        completedStrokeColor = ink,
        activeStrokeColor = ink,
        radicalStrokeColor = ink,
        hintColor = ink.copy(alpha = 0.58f),
        traceColor = ink,
        errorColor = ink.copy(alpha = 0.45f),
        gridColor = palette.border.copy(alpha = 0.6f),
        componentColors = emptyList(),
    )
}

/**
 * SET-024: the animation timing for [speed]. The library's speed multiplier is clamped by its
 * shortest and longest stroke, so those bounds and the pause between strokes scale with it.
 */
internal fun strokeAnimationConfig(speed: StrokeSpeed): StrokeAnimationConfig = when (speed) {
    StrokeSpeed.NORMAL -> NormalStrokeTiming
    StrokeSpeed.SLOW -> scaledTiming(0.5f)   // every stroke and pause takes twice as long
    StrokeSpeed.FAST -> scaledTiming(2f)     // half as long
}

private val NormalStrokeTiming = StrokeAnimationConfig()

private fun scaledTiming(factor: Float): StrokeAnimationConfig = StrokeAnimationConfig(
    minStrokeDurationMillis = (NormalStrokeTiming.minStrokeDurationMillis / factor).toLong(),
    maxStrokeDurationMillis = (NormalStrokeTiming.maxStrokeDurationMillis / factor).toLong(),
    speedMultiplier = factor,
    delayBetweenStrokesMillis = (NormalStrokeTiming.delayBetweenStrokesMillis / factor).toLong(),
)

@Composable
private fun StrokePane(card: ExplorerState, word: EntryCard, actions: EntryActions, orders: Map<String, StrokeOrder>, canvasCap: Dp, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val order = orders[card.form] ?: card.extra[card.form] ?: orders.getValue(card.original)
    val settings by LocalSession.current.settings.collectAsState()
    // A new speed makes a new controller, which starts the character again at that speed.
    val controller = rememberStrokeOrderController(order, strokeAnimationConfig(settings.strokeSpeed))
    var mode by rememberSaveable(card.original) { mutableStateOf(StrokePaneMode.ANIMATION) }
    val canPractice = order.supportsPractice   // MED-070: unusable medians still render, without practice

    // GLB-085: with reduced motion the character stands complete; Replay still writes it.
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(controller, mode, canPractice) {
        when {
            mode == StrokePaneMode.PRACTICE && canPractice && controller.startQuiz() -> Unit
            else -> { mode = StrokePaneMode.ANIMATION; if (reduceMotion) controller.showFullCharacter() else controller.play() }
        }
    }

    Surface(modifier.padding(top = 4.dp), shape = RoundedCornerShape(16.dp), color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(order.character, style = MaterialTheme.typography.headlineSmall, color = palette.fg)
                Text(strings.text("{0} strokes", order.strokeCount), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                FormPicker(card, word, orders, actions)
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
        modifier = Modifier.height(40.dp.growingWithText()),
        contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
