package com.szdict.app.feature.entry

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.WithTooltip

/**
 * The share action in a loaded entry's app bar, for the word's canonical URL (`GLB-110`). Android and iOS
 * open the system share sheet, sending [text] (the word's pronunciation and definitions) above the link
 * when given; Web copies the link only, confirming with the copy check and a notice.
 */
@Composable
internal expect fun EntryShareButton(url: String, title: String, text: String? = null)

/** The app bar's Share button, drawn with the platform's own share glyph. */
@Composable
internal fun SystemShareButton(icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = appStrings().text("Share entry")
    WithTooltip(label) {
        IconButton(onClick = onClick, modifier = modifier) { Icon(icon, contentDescription = label) }
    }
}
