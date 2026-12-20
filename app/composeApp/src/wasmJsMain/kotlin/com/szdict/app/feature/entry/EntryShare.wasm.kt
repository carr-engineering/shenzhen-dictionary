package com.szdict.app.feature.entry

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.CopyConfirmationIcon
import com.szdict.app.ui.kit.IconMotionEase
import com.szdict.app.ui.kit.IconSettleEase
import com.szdict.app.ui.kit.LocalSession
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.rememberCopyConfirmation

private const val LinkMotionMillis = 445
private const val LinkCenterLeadMillis = 50

/** The browser has no share sheet worth opening from a desktop page, so the button copies the link. */
@Composable
internal actual fun EntryShareButton(url: String, title: String, text: String?) {
    val session = LocalSession.current
    val strings = appStrings()
    val label = strings.text("Copy link")
    val copiedLabel = strings.text("Link copied")
    val confirmation = rememberCopyConfirmation()
    val linkMotion = remember { Animatable(0f) }
    var linkMoving by remember { mutableStateOf(false) }
    WithTooltip(label) {
        IconButton(
            onClick = {
                confirmation.run {
                    session.env.clipboard.writeText(url).also { copied ->
                        session.showNotice(if (copied) "Link copied" else "Couldn’t copy the link")
                        if (copied) {
                            linkMotion.snapTo(0f)
                            linkMoving = true
                            try {
                                linkMotion.animateTo(LinkMotionMillis.toFloat(), tween(LinkMotionMillis, easing = LinearEasing))
                            } finally {
                                linkMoving = false
                            }
                        }
                    }
                }
            },
            modifier = Modifier.semantics {
                contentDescription = label
                if (confirmation.copied) {
                    stateDescription = copiedLabel
                    liveRegion = LiveRegionMode.Polite
                }
            },
        ) {
            CopyConfirmationIcon(confirmation, Modifier.size(24.dp)) {
                CopyLinkGlyph { if (linkMoving) linkMotion.value else 0f }
            }
        }
    }
}

@Composable
private fun BoxScope.CopyLinkGlyph(elapsedMillis: () -> Float) {
    val tint = LocalContentColor.current
    Box(Modifier.matchParentSize().drawWithCache {
        val vector = Icons.Rounded.Link
        val nodes = (vector.root[0] as VectorPath).pathData
        // The rounded Link vector contains three closed contours in right, center, left order.
        val (_, centerStart, leftStart) = nodes.indices.filter { nodes[it] is PathNode.MoveTo }
        val right = PathParser().addPathNodes(nodes.subList(0, centerStart)).toPath()
        val center = PathParser().addPathNodes(nodes.subList(centerStart, leftStart)).toPath()
        val left = PathParser().addPathNodes(nodes.subList(leftStart, nodes.size)).toPath()
        val centerPivot = center.getBounds().center
        onDrawBehind {
            val elapsed = elapsedMillis()
            val spread = 3f * linkPulse(
                elapsed, start = 0f, expandFor = 140f, returnAt = 195f, finishAt = LinkMotionMillis.toFloat(),
            )
            val stretch = 1f + .22f * linkPulse(
                elapsed, start = 35f, expandFor = 150f, returnAt = 215f,
                finishAt = (LinkMotionMillis - LinkCenterLeadMillis).toFloat(),
            )
            scale(size.width / vector.viewportWidth, size.height / vector.viewportHeight, pivot = Offset.Zero) {
                translate(left = -spread) { drawPath(left, tint) }
                scale(stretch, 1f, pivot = centerPivot) { drawPath(center, tint) }
                translate(left = spread) { drawPath(right, tint) }
            }
        }
    })
}

private fun linkPulse(elapsed: Float, start: Float, expandFor: Float, returnAt: Float, finishAt: Float): Float =
    IconMotionEase.transform(((elapsed - start) / expandFor).coerceIn(0f, 1f)) -
        IconSettleEase.transform(((elapsed - returnAt) / (finishAt - returnAt)).coerceIn(0f, 1f))
