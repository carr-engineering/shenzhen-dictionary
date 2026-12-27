package com.szdict.app.feature.books

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.szdict.app.feature.books.format.isHan
import kotlin.math.roundToInt

internal fun coverColor(rgb: Int): Color = Color(0xFF000000.toInt() or rgb)

/**
 * A book's cover (TXT-121): its picture, or its title on its colour, Chinese titles written down the page. The
 * size of the letters follows the cover, not the text size of the app: the cover is a picture of the book.
 * A [titled] cover has its title written over its picture, unless it is too small for both.
 */
@Composable
internal fun BookCover(title: String, color: Int, picture: ImageBitmap?, modifier: Modifier = Modifier, top: Boolean = false, titled: Boolean = false) {
    BoxWithConstraints(modifier.background(coverColor(color)).clipToBounds()) {
        if (picture != null) {
            Image(picture, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (!titled || maxWidth < 96.dp) return@BoxWithConstraints
        }
        val high = top || picture != null
        val width = maxWidth
        val height = maxHeight
        val short = minOf(width, height)
        // The title drawn on a cover is part of the picture: what holds the cover says it once.
        Box(Modifier.fillMaxSize().padding(short * 0.12f).clearAndSetSemantics {}, contentAlignment = if (high) Alignment.TopCenter else Alignment.Center) {
            // On a picture the title stands on a label, like the slip on an old Chinese book: it is legible on any picture.
            Box(if (picture != null) Modifier.background(coverColor(color)).padding(horizontal = short * 0.05f, vertical = short * 0.07f) else Modifier) {
                CoverTitle(title, width * 0.76f, height * (if (picture != null) 0.46f else if (high) 0.62f else 0.8f))
            }
        }
    }
}

/** The title alone, in white. */
@Composable
private fun CoverTitle(title: String, width: Dp, height: Dp) {
    val density = LocalDensity.current
    fun size(d: Dp): TextUnit = with(density) { d.toSp() }
    val han = title.count(::isHan)
    if (han > 0 && han * 2 >= title.count { !it.isWhitespace() }) {
        // A title of volumes or with a subtitle keeps its first part.
        val letters = title.takeWhile { it !in "（(：:—" }.ifBlank { title }.filter { !it.isWhitespace() && it !in "《》" }.take(12)
        val columns = letters.chunked(if (letters.length <= 5) 5 else 4).take(3)
        val rows = columns.maxOf { it.length }
        val letter = minOf(height / (rows * 1.16f), width / (columns.size * 1.2f), 34.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(letter * 0.18f)) {
            // Read from the right, like the back of a Chinese book.
            for (column in columns.reversed()) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                for (c in column) {
                    // Android gives a Chinese letter a taller line than asked for: the row's height is set here instead.
                    Box(Modifier.height(letter * 1.16f), contentAlignment = Alignment.Center) {
                        Text(c.toString(), Modifier.wrapContentHeight(unbounded = true), color = Color.White, fontSize = size(letter), lineHeight = size(letter * 1.16f), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    } else {
        val longest = title.split(' ').maxOf { it.length }.coerceAtLeast(1)
        val letter = minOf(width / (longest * 0.62f), height / 4.6f, 22.dp).coerceAtLeast(5.dp)
        Text(
            title, color = Color.White, fontSize = size(letter), lineHeight = size(letter * 1.2f), fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A cover of the carousel: the title at the top, author and progress at the bottom, wide enough to be read. */
@Composable
internal fun ShelfCover(title: String, author: String, progress: Float, color: Int, picture: ImageBitmap?, fullWidth: Dp, visible: () -> Rect, modifier: Modifier = Modifier, titled: Boolean = false) {
    // The carousel narrows a cover from both sides: the title stays where it is, the line below keeps to the part in view.
    // It may also make a cover a little wider than asked for, to fill the row: the picture then grows with it.
    // What holds the cover names the book, so nothing in here is read out again.
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().background(coverColor(color)).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Box(Modifier.requiredWidth(maxOf(fullWidth, maxWidth)).fillMaxSize()) {
            BookCover(title, color, picture, Modifier.fillMaxSize(), top = true, titled = titled)
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .then(if (picture != null) Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)))) else Modifier)
                .within(visible)
                .padding(start = 14.dp, end = 14.dp, top = 24.dp, bottom = 14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(author, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Clip, softWrap = false)
                if (progress > 0f) Text(percent(progress), color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
            }
            if (progress > 0f) {
                Spacer(Modifier.height(6.dp))
                ProgressLine(progress, Color.White, Color.White.copy(alpha = 0.32f))
            }
        }
    }
}

/** Lays its content out in the part of a carousel item that is in view, and fades it when that is only a sliver. */
private fun Modifier.within(visible: () -> Rect): Modifier = layout { measurable, constraints ->
    val rect = visible()
    val full = constraints.maxWidth
    val left = rect.left.roundToInt().coerceIn(0, full)
    val width = (rect.right.roundToInt().coerceIn(left, full) - left).takeIf { it > 0 } ?: full
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    val alpha = ((width - 56.dp.toPx()) / 32.dp.toPx()).coerceIn(0f, 1f)
    layout(full, placeable.height) { placeable.placeWithLayer(if (width == full) 0 else left, 0) { this.alpha = alpha } }
}

internal fun percent(progress: Float): String = when {
    progress <= 0f -> "0%"
    progress >= 1f -> "100%"
    else -> "${(progress * 100).toInt().coerceIn(1, 99)}%"
}

@Composable
internal fun ProgressLine(progress: Float, color: Color, track: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(track)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).clip(CircleShape).background(color))
    }
}
