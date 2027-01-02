package com.szdict.app.ui.kit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val IconMotionEase = CubicBezierEasing(.22f, .68f, .27f, 1f)
internal val IconSettleEase = CubicBezierEasing(.2f, 0f, 0f, 1f)

/** The passage controls (MED-020). Playback toggles to a stop glyph while the sentence is speaking. */
@Composable
internal fun SentenceActionButtons(
    enabled: Boolean,
    playing: Boolean,
    onPlay: () -> Unit,
    onTranslate: () -> Unit,
    onCopy: suspend () -> Boolean,
    modifier: Modifier = Modifier,
    /** Bare icons, side by side, for a row that is no higher than they are. */
    plain: Boolean = false,
    /** Say it and see how it went (VOICE-121); null where that is not possible. */
    onPractise: (() -> Unit)? = null,
    /** What the star saves (LIST-003); null for a text that is no sentence. */
    saving: com.szdict.app.user.Saving? = null,
) {
    val strings = appStrings()
    val playLabel = strings.text(if (playing) "Stop sentence playback" else "Play sentence")
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (plain) 0.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedActionButton(playLabel, enabled, onPlay, plain = plain) {
            AnimatedContent(
                targetState = playing,
                transitionSpec = {
                    (fadeIn(tween(120)) + scaleIn(tween(120), initialScale = .86f)) togetherWith
                        (fadeOut(tween(90)) + scaleOut(tween(90), targetScale = .86f))
                },
                label = "sentence-playback-icon",
            ) { speaking ->
                Icon(
                    if (speaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
        if (onPractise != null) OutlinedActionButton(strings.text("Practise saying it"), enabled, onPractise, plain = plain) {
            Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(21.dp))
        }
        TranslateActionButton(strings.text("Translate sentence"), enabled, plain, onTranslate)
        CopyActionButton(strings.text("Copy sentence"), enabled, onCopy, plain)
        val session = LocalSession.current
        if (saving != null && session.desk.keepsLearning) SaveStar(session, saving, if (plain) 48 else 40)
    }
}

@Composable
internal fun OutlinedActionButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    confirmed: Boolean = false,
    plain: Boolean = false,
    content: @Composable () -> Unit,
) {
    val palette = LocalDictionaryPalette.current
    val copiedLabel = appStrings().text("Copied")
    WithTooltip(label) {
        OutlinedIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(if (plain) 48.dp else 40.dp).semantics {
                contentDescription = label
                if (confirmed) {
                    stateDescription = copiedLabel
                    liveRegion = LiveRegionMode.Polite
                }
            },
            colors = IconButtonDefaults.outlinedIconButtonColors(
                containerColor = if (confirmed && !plain) palette.accentSoft else Color.Transparent,
                contentColor = if (plain) palette.fg else palette.accent,
                disabledContentColor = palette.accent.copy(alpha = .35f),
            ),
            border = if (plain) null else BorderStroke(1.dp, palette.border),
            content = content,
        )
    }
}

@Composable
private fun TranslateActionButton(label: String, enabled: Boolean, plain: Boolean, onTranslate: () -> Unit) {
    val scope = rememberCoroutineScope()
    val immediate = LocalSession.current.env.translator.requiresImmediateHandoff
    val convergence = remember { Animatable(0f) }
    var animation by remember { mutableStateOf<Job?>(null) }

    OutlinedActionButton(label, enabled, plain = plain, onClick = {
        animation?.cancel()
        animation = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            convergence.snapTo(0f)
            convergence.animateTo(1f, tween(126, easing = IconMotionEase))
            if (!immediate) onTranslate()
            convergence.animateTo(0f, tween(173, delayMillis = 41, easing = IconMotionEase))
        }
        // A Web popup must open directly from the user gesture (MED-033).
        if (immediate) onTranslate()
    }) {
        val tint = LocalContentColor.current
        Box(Modifier.size(21.dp).drawWithCache {
            val nodes = (Icons.Rounded.Translate.root[0] as VectorPath).pathData
            val split = nodes.drop(1).indexOfFirst { it is PathNode.MoveTo } + 1
            val source = PathParser().addPathNodes(nodes.subList(0, split)).toPath()
            val destination = PathParser().addPathNodes(nodes.subList(split, nodes.size)).toPath()
            val sourceCenter = source.getBounds().center
            val destinationCenter = destination.getBounds().center
            onDrawBehind {
                val amount = convergence.value
                val zoom = lerp(1f, .93f, amount)
                scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                    translate(1.15f * amount, 1.4f * amount) {
                        scale(zoom, pivot = sourceCenter) { drawPath(source, tint) }
                    }
                    translate(-1.15f * amount, -1.4f * amount) {
                        scale(zoom, pivot = destinationCenter) { drawPath(destination, tint) }
                    }
                }
            }
        })
    }
}

@Composable
internal fun CopyActionButton(label: String, enabled: Boolean, onCopy: suspend () -> Boolean, plain: Boolean = false) {
    val confirmation = rememberCopyConfirmation()
    OutlinedActionButton(label, enabled, confirmed = confirmation.copied, plain = plain, onClick = { confirmation.run(onCopy) }) {
        CopyConfirmationIcon(confirmation, Modifier.size(21.dp)) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.matchParentSize())
        }
    }
}

/** The copy-then-check motion shared by every copy action: [run] copies and, on success, shows the check. */
@Stable
internal class CopyConfirmation(private val scope: CoroutineScope) {
    internal val stroke = Animatable(0f)
    var copied by mutableStateOf(false)
        private set
    private var request: Job? = null

    /** Calls [onCopy] before suspending, while the click still grants a browser's clipboard access. */
    fun run(onCopy: suspend () -> Boolean) {
        request?.cancel()
        request = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            copied = false
            if (!onCopy()) return@launch
            stroke.snapTo(0f)
            copied = true
            stroke.animateTo(1f, tween(200, delayMillis = 60, easing = IconSettleEase))
            delay(990)
            copied = false
        }
    }
}

@Composable
internal fun rememberCopyConfirmation(): CopyConfirmation {
    val scope = rememberCoroutineScope()
    return remember(scope) { CopyConfirmation(scope) }
}

/** [icon] shrinks away while a check draws itself in its place, for as long as [confirmation] shows a copy. */
@Composable
internal fun CopyConfirmationIcon(
    confirmation: CopyConfirmation,
    modifier: Modifier,
    icon: @Composable BoxScope.() -> Unit,
) {
    val transition = updateTransition(confirmation.copied, label = "copy-confirmation")
    val checkAlpha = transition.animateFloat(transitionSpec = { tween(135, easing = IconMotionEase) }, label = "check-alpha") {
        if (it) 1f else 0f
    }
    val iconScale = transition.animateFloat(transitionSpec = { tween(180, easing = IconMotionEase) }, label = "icon-scale") {
        if (it) .62f else 1f
    }
    val checkScale = transition.animateFloat(transitionSpec = { tween(180, easing = IconMotionEase) }, label = "check-scale") {
        if (it) 1f else .82f
    }
    val tint = LocalContentColor.current
    val stroke = confirmation.stroke
    Box(modifier) {
        Box(Modifier.matchParentSize().graphicsLayer {
            alpha = 1f - checkAlpha.value
            scaleX = iconScale.value
            scaleY = iconScale.value
        }, content = icon)
        Box(Modifier.matchParentSize().graphicsLayer {
            alpha = checkAlpha.value
            scaleX = checkScale.value
            scaleY = checkScale.value
        }.drawWithCache {
            val check = Path().apply {
                moveTo(4.7f, 12.1f)
                lineTo(9.5f, 17f)
                lineTo(19.5f, 7.4f)
            }
            val measure = PathMeasure().apply { setPath(check, false) }
            val segment = Path()
            val style = Stroke(2.25f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            onDrawBehind {
                val progress = stroke.value
                if (progress > 0f) {
                    segment.rewind()
                    measure.getSegment(0f, progress * measure.length, segment)
                    scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                        drawPath(segment, tint, style = style)
                    }
                }
            }
        })
    }
}
