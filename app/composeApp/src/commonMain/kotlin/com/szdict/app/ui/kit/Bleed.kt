package com.szdict.app.ui.kit

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.offset

/**
 * Makes the element [extra] wider on both sides, so padding of the same size inside it leaves the content where it
 * was. For clickable rows that sit in a padded column: the ripple's rounded shape stands clear of the text.
 */
internal fun Modifier.bleedHorizontally(extra: Dp): Modifier = layout { measurable, constraints ->
    val e = extra.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = 2 * e))
    layout(placeable.width - 2 * e, placeable.height) { placeable.place(-e, 0) }
}
