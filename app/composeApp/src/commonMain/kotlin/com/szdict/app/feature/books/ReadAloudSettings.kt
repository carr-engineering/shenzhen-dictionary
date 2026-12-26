package com.szdict.app.feature.books

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.settings.SettingToggle
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.SENTENCE_PAUSE_MAX
import com.szdict.core.api.VOICE_SPEEDS
import kotlin.math.roundToInt

/** `1.0×`: 100 is the speed the app calls normal, which is slower than the voices' own (MED-103). */
internal fun speedLabel(percent: Int): String = "${percent / 100}.${percent % 100 / 10}×"

/** SET-033, SET-035: speed and pauses of every voice that reads sentences. [onSpeed]: what is being read starts again with it. */
@Composable
internal fun VoiceSpeedAndPause(session: AppSession, onSpeed: () -> Unit) {
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    StepSlider(
        strings.text("Voice speed"), speedLabel(settings.voiceSpeed), VOICE_SPEEDS.indexOf(settings.voiceSpeed).coerceAtLeast(0), VOICE_SPEEDS.lastIndex,
        strings.text("Slower"), strings.text("Faster"), onDone = onSpeed,
    ) { i -> session.updateSettings(debounceMs = 300) { it.copy(voiceSpeed = VOICE_SPEEDS[i]) } }
    Column {
        val match = settings.matchSentenceLength
        val pause = settings.sentencePause
        StepSlider(
            strings.text("Pause between sentences"),
            when {
                match -> strings.text("As long as the sentence")
                pause == 0 -> strings.text("Short")
                pause % 2 == 0 -> strings.text("{0} s", pause / 2)
                else -> strings.text("{0} s", "${pause / 2}.5")
            },
            pause, SENTENCE_PAUSE_MAX, strings.text("Shorter pause"), strings.text("Longer pause"), enabled = !match,
        ) { i -> session.updateSettings(debounceMs = 300) { it.copy(sentencePause = i) } }
        SettingToggle(strings.text("Match sentence length"), match, strings.text("Time to say each sentence yourself")) { on ->
            session.updateSettings { it.copy(matchSentenceLength = on) }
        }
    }
}

/** A slider over [last] + 1 steps with a button at each end, for a step that a finger would miss. [onDone]: the finger has left it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StepSlider(
    label: String, value: String, step: Int, last: Int, less: String, more: String,
    enabled: Boolean = true, onDone: () -> Unit = {}, onStep: (Int) -> Unit,
) {
    val palette = LocalDictionaryPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = palette.fg)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
        }
        Row(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StepButton(Icons.Rounded.Remove, less, enabled && step > 0) { onStep(step - 1); onDone() }
            Slider(
                step.toFloat(), { to -> to.roundToInt().let { if (it != step) onStep(it) } },
                Modifier.weight(1f).semantics { contentDescription = label; stateDescription = value },
                enabled = enabled, valueRange = 0f..last.toFloat(), steps = last - 1, onValueChangeFinished = onDone,
                colors = SliderDefaults.colors(
                    thumbColor = palette.accent, activeTrackColor = palette.accent, inactiveTrackColor = palette.border,
                    activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
                    disabledThumbColor = palette.accent, disabledActiveTrackColor = palette.accent, disabledInactiveTrackColor = palette.border,
                    disabledActiveTickColor = Color.Transparent, disabledInactiveTickColor = Color.Transparent,
                ),
            )
            StepButton(Icons.Rounded.Add, more, enabled && step < last) { onStep(step + 1); onDone() }
        }
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(onClick, Modifier.size(48.dp), enabled, CircleShape, palette.bgSoft, palette.fg, border = BorderStroke(1.dp, palette.border)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.alpha(if (enabled) 1f else 0.4f)) }
    }
}
