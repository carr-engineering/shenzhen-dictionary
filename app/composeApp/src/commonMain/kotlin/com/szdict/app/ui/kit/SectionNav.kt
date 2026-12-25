package com.szdict.app.ui.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** A chip of [SectionNav]: [label] is already localised. */
class SectionChip(val key: String, val label: String, val count: Int?)

/** The section shown under the chip row: the last one whose label is at or before [firstIndex]. */
internal fun sectionAt(labels: IntArray, firstIndex: Int): Int = labels.indexOfLast { it <= firstIndex }.coerceAtLeast(0)

/**
 * The sticky section chips of a list (ENT-066, ENT-154), placed as its sticky header at [navIndex]:
 * one chip per section, whose label is the list item [labels]`[i]`. The section under the row is
 * selected and its chip kept in view as the list scrolls; a tapped chip stays selected until the
 * user scrolls, so one near the end that cannot reach the top still shows as chosen.
 */
@Composable
fun SectionNav(chips: List<SectionChip>, labels: IntArray, list: LazyListState, navIndex: Int = 0) {
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalReduceMotion.current
    val chipRow = rememberLazyListState()
    var navHeight by remember { mutableIntStateOf(0) }
    var requested by remember { mutableStateOf<Int?>(null) }
    var request by remember { mutableIntStateOf(0) }
    var jumping by remember { mutableStateOf(false) }
    val shown by remember(labels, navIndex) {
        derivedStateOf {
            val first = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index > navIndex && it.offset + it.size > navHeight + 1 }?.index ?: 0
            sectionAt(labels, first)
        }
    }
    val selected = (requested ?: shown).coerceIn(0, maxOf(0, chips.lastIndex))
    val stuck by remember(navIndex) {
        derivedStateOf { list.firstVisibleItemIndex > navIndex || (list.firstVisibleItemIndex == navIndex && list.firstVisibleItemScrollOffset > 0) }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { scrolling -> if (scrolling && !jumping) requested = null }
    }
    FollowSelectedChip(chipRow, selected = selected, chipCount = chips.size)
    TranslucentChipBar(scrolledUnder = stuck, onBarHeight = { navHeight = it }) {
        LazyRow(
            state = chipRow,
            modifier = Modifier.fillMaxWidth().padding(vertical = ChipBarVerticalPadding),
            contentPadding = PaddingValues(horizontal = ChipBarHorizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(chips.size, key = { "section-chip-${chips[it].key}" }) { i ->
                NavChip(chips[i].label, chips[i].count, selected = i == selected, onClick = {
                    val token = ++request
                    requested = i
                    jumping = true
                    scope.launch {
                        try {
                            // The label lands just under the sticky row.
                            list.moveToItem(labels[i], reduceMotion, -navHeight)
                        } finally {
                            if (request == token) jumping = false
                        }
                    }
                })
            }
        }
    }
}
