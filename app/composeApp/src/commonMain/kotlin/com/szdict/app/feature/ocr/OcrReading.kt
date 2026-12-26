package com.szdict.app.feature.ocr

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.books.BookPlayer
import com.szdict.app.feature.books.PauseRing
import com.szdict.app.feature.books.SentenceRef
import com.szdict.app.feature.books.SheetTitle
import com.szdict.app.feature.books.VoiceDownload
import com.szdict.app.feature.books.VoiceRow
import com.szdict.app.feature.books.VoiceSheet
import com.szdict.app.feature.books.VoiceSpeedAndPause
import com.szdict.app.feature.books.drawSentence
import com.szdict.app.feature.books.speedLabel
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.BookTextLook
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.theme.LocalDictionaryPalette

/** CAM-140: reads the photo aloud, from the word that is looked up or from its start; beside it the speed. */
@Composable
internal fun ReadAloudPill(session: AppSession, holder: OcrStateHolder, onSettings: () -> Unit, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val player = holder.player
    val settings by session.settings.collectAsState()
    Surface(modifier, CircleShape, palette.accent, palette.onAccent, shadowElevation = 6.dp) {
        Row(Modifier.height(52.dp).animateContentSize(), verticalAlignment = Alignment.CenterVertically) {
            if (player.playing) {
                Row(Modifier.padding(start = 6.dp)) {
                    PillButton(Icons.Rounded.SkipPrevious, strings.text("Previous sentence")) { player.previous() }
                    Box(contentAlignment = Alignment.Center) {
                        PillButton(Icons.Rounded.Pause, strings.text("Pause reading aloud")) { player.pause() }
                        PauseRing(player.waiting, palette.onAccent, Modifier.size(40.dp))
                    }
                    PillButton(Icons.Rounded.SkipNext, strings.text("Next sentence")) { player.next() }
                }
            } else {
                val word = holder.lookedUpWord
                Row(
                    Modifier.height(52.dp).clickable(role = Role.Button) { holder.toggleReading() }.padding(start = 16.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text(
                        if (word != null) strings.text("Read from {0}", word) else strings.text("Read aloud"),
                        Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(Modifier.width(1.dp).height(24.dp).background(palette.onAccent.copy(alpha = 0.45f)))
            val speed = speedLabel(settings.voiceSpeed)
            val label = strings.text("Voice speed") + ", " + speed
            Box(
                Modifier.height(52.dp).clickable(role = Role.Button, onClick = onSettings).padding(start = 12.dp, end = 18.dp).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Text(speed, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun PillButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    WithTooltip(label) { IconButton(onClick) { Icon(icon, label) } }
}

/** Speed, pauses and the voice of each language, without leaving the photo (SET-033, SET-035). */
@Composable
internal fun ReadAloudSheet(session: AppSession, player: BookPlayer, onDismiss: () -> Unit) {
    val strings = appStrings()
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
    var voices by remember { mutableStateOf<Boolean?>(null) }
    voices?.let { chinese -> VoiceSheet(session, player, chinese, wide) { voices = null; onDismiss() }; return }
    val title = strings.text("Reading aloud")
    // The voices come once this one has slid out.
    var toVoices by remember { mutableStateOf<Boolean?>(null) }
    AppSheet({ if (toVoices != null) voices = toVoices else onDismiss() }, wide, title) { close ->
        SheetTitle(title) { close() }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            VoiceSpeedAndPause(session) { player.settingsChanged() }
            VoiceDownload(session)
            // A photo may have both languages; Cantonese has no voice to choose.
            val rows = listOf(true, false).mapNotNull(player::voice)
            if (rows.isNotEmpty()) Column {
                HorizontalDivider(Modifier.padding(bottom = 10.dp), color = LocalDictionaryPalette.current.border)
                for (voice in rows) VoiceRow(strings.text(if (voice.chinese) "Chinese voice" else "English voice"), voice) { toVoices = voice.chinese; close() }
            }
        }
    }
}

/** The part of the marked sentence on line [line] of the text view, which shows [length] characters there. */
@Composable
internal fun sentenceLook(holder: OcrStateHolder, line: Int, length: Int): BookTextLook? {
    val text = holder.spoken ?: return null
    val sentence = holder.shownSentence ?: return null
    val part = remember(text, sentence, line) { text.parts(sentence).firstOrNull { it.line == line } } ?: return null
    val original = text.review.texts.getOrNull(line)?.length ?: return null
    // Converted text may be longer or shorter: the same share of the line.
    fun shown(at: Int) = if (original == length || original == 0) at.coerceAtMost(length) else at * length / original
    val palette by rememberUpdatedState(LocalDictionaryPalette.current)
    return remember(holder, part, length) {
        BookTextLook(boundaries = true, behind = { layout ->
            val voice = holder.voicePlace?.takeIf { it.first.line == line }
            drawSentence(
                layout, SentenceRef(PhotoText.KEY, shown(part.start), shown(part.end)),
                voice?.let { shown(it.first.start) + it.second } ?: 0f, palette, glows = voice != null,
            )
        })
    }
}

/** The marked sentence on the photo: a tint over its glyphs, and the light of the voice (MED-102). */
internal fun DrawScope.drawSentence(holder: OcrStateHolder, sentence: SentenceRef, colour: Color, map: (Float, Float) -> Offset) {
    val text = holder.spoken ?: return
    val voice = holder.voicePlace
    val lines = holder.lines
    for (part in text.parts(sentence)) {
        val line = lines.getOrNull(part.line) ?: continue
        val from = line.charIndexAt(part.start) ?: continue
        val to = line.charIndexAt(part.end - 1) ?: continue
        val boxes = line.original.chars.subList(from.coerceAtMost(to), to + 1).map { it.box }
        // The upper edge in reading direction, and back along the lower one.
        val path = Path().apply {
            boxes.forEachIndexed { i, q ->
                val a = map(q.topLeft.x, q.topLeft.y); if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y)
                val b = map(q.topRight.x, q.topRight.y); lineTo(b.x, b.y)
            }
            for (q in boxes.asReversed()) {
                val a = map(q.bottomRight.x, q.bottomRight.y); lineTo(a.x, a.y)
                val b = map(q.bottomLeft.x, q.bottomLeft.y); lineTo(b.x, b.y)
            }
            close()
        }
        drawPath(path, colour.copy(alpha = 0.3f))
        val at = voice?.takeIf { it.first.line == part.line }?.let { line.charIndexAt(it.first.start) } ?: continue
        val box = line.original.chars.getOrNull(at)?.box ?: continue
        val next = line.original.chars.getOrNull(at + 1)?.box ?: box
        val share = voice.second
        val centre = map(box.center.x + (next.center.x - box.center.x) * share, box.center.y + (next.center.y - box.center.y) * share)
        val reach = maxOf((map(box.topLeft.x, box.topLeft.y) - map(box.bottomLeft.x, box.bottomLeft.y)).getDistance(), (map(box.topLeft.x, box.topLeft.y) - map(box.topRight.x, box.topRight.y)).getDistance()) * 2.6f
        if (reach > 0f) drawPath(path, Brush.radialGradient(listOf(colour.copy(alpha = 0.5f), colour.copy(alpha = 0f)), centre, reach))
    }
}
