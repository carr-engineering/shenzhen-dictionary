package com.szdict.app.feature.search

import com.szdict.app.ui.kit.moveToItem
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.kit.orFade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.InputMethodGate
import com.szdict.app.ui.kit.InputMethodIcon
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.theme.LocalDictionaryPalette

/** One cell of the section row (SRCH-090): label, count (-1: none), and the list item it scrolls to. */
internal data class CategoryChip(val label: String, val count: Int, val itemIndex: Int)


/**
 * The floating search control (SRCH-090…093): field with paste/clear and the input-method button,
 * and the section row under it: one cell per section of the joined list, the cell of the section
 * being read selected (SRCH-091).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SearchControl(
    field: TextFieldValue,
    onFieldChange: (TextFieldValue) -> Unit,
    cantonese: Boolean,
    handwriting: Boolean,
    canPaste: Boolean,
    indicatorVisible: Boolean,
    cells: List<CategoryChip>,
    countsShown: Boolean,
    selectedCell: Int,
    elevated: Boolean,
    fieldFocus: FocusRequester,
    onFieldFocused: () -> Unit,
    onFieldTapped: () -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onToggleInputMethod: () -> Unit,
    onImeSearch: () -> Unit,
    onCell: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    // Flat on the page until the list beneath it has scrolled.
    val elevation by animateDpAsState(if (elevated) 8.dp else 0.dp, tween(160), label = "search-shadow")
    val interactions = remember { MutableInteractionSource() }
    // The latest callback: it closes over the current input method, which changes while the collector runs.
    val fieldTapped by rememberUpdatedState(onFieldTapped)
    LaunchedEffect(interactions) {
        interactions.interactions.collect { if (it is PressInteraction.Release) fieldTapped() }
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = palette.panel,
        border = BorderStroke(1.dp, palette.border),
        shadowElevation = elevation,
    ) {
        Column {
            SearchField(
                value = field,
                onValueChange = onFieldChange,
                placeholder = strings.text(if (cantonese) "English · Jyutping · 漢字" else "English · Pinyin · 汉字"),
                textColor = palette.fg,
                placeholderColor = palette.muted,
                cursorColor = palette.accent,
                // No auto-correction: queries are pinyin, jyutping and partial syllables, which a keyboard
                // would "fix" into English words. Suggestions stay on (plain text type, no
                // no-suggestions flag); only the auto-correct hint is withdrawn, and nothing is capitalised.
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = { onImeSearch() }),
                focusRequester = fieldFocus,
                onFocused = onFieldFocused,
                interactionSource = interactions,
                fieldWrapper = { InputMethodGate(it) },
                leading = {
                    Box(Modifier) {
                        val label = strings.text(if (handwriting) "Switch to keyboard" else "Switch to handwriting")
                        ControlIcon(label, onToggleInputMethod) {
                            InputMethodIcon(
                                keyboard = handwriting,
                                label = label,
                                tint = palette.muted,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                },
                trailing = {
                    val clear = field.text.isNotEmpty()
                    if (clear || canPaste) {
                        Box(Modifier) {
                            val label = strings.text(if (clear) "Clear search" else "Paste clipboard into search")
                            ControlIcon(label, if (clear) onClear else onPaste) {
                                SearchTrailingIcon(clear, label)
                            }
                        }
                    }
                },
            )
            AnimatedVisibility(
                visible = indicatorVisible && cells.size > 1,
                enter = (fadeIn(tween(150)) + expandVertically(tween(190), expandFrom = Alignment.Top)).orFade(),
                exit = (fadeOut(tween(110)) + shrinkVertically(tween(160), shrinkTowards = Alignment.Top)).orFade(),
            ) {
                // Keep the last row on screen while it shrinks away.
                val shown = remember { arrayOf(cells) }
                if (cells.size > 1) shown[0] = cells
                Column {
                    HorizontalDivider(color = palette.border)
                    SectionRow(shown[0], countsShown, selectedCell, onCell)
                }
            }
        }
    }
}

@Composable
private fun ControlIcon(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    WithTooltip(label) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            Surface(onClick = onClick, shape = CircleShape, color = Color.Transparent, modifier = Modifier.size(40.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    content()
                }
            }
        }
    }
}

/**
 * The section row (SRCH-091): the category chips inside the search box — one per section of the
 * joined list and its categories, in list order, wrap-content pills in a horizontally scrolling
 * row. The chip of the section at the top of the list is drawn selected (accent); tapping a chip
 * scrolls to its section.
 */
@Composable
private fun SectionRow(cells: List<CategoryChip>, countsShown: Boolean, selected: Int, onCell: (Int) -> Unit) {
    val row = androidx.compose.foundation.lazy.rememberLazyListState()
    // The selected chip is kept in view as the list scrolls.
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(selected, cells) {
        if (cells.isEmpty()) return@LaunchedEffect
        val item = row.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected }
        val end = row.layoutInfo.viewportEndOffset
        if (item == null || item.offset < 0 || item.offset + item.size > end) row.moveToItem(selected.coerceIn(0, cells.size - 1), reduceMotion)
    }
    androidx.compose.foundation.lazy.LazyRow(
        state = row,
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> { if (selected > 0) onCell(selected - 1); true }
                    Key.DirectionRight -> { if (selected < cells.lastIndex) onCell(selected + 1); true }
                    else -> false
                }
            },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
    ) {
        items(cells.size) { index ->
            CategoryChipView(cells[index], countsShown, selected = index == selected) { onCell(index) }
        }
    }
}

@Composable
private fun CategoryChipView(chip: CategoryChip, countsShown: Boolean, selected: Boolean, onClick: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val name = strings.text(chip.label)
    val count = chip.count.takeIf { countsShown && it >= 0 }
    val spoken = when (count) {
        null -> name
        1 -> strings.text("{0}, 1 result", name)
        else -> strings.text("{0}, {1} results", name, count)
    }
    // The pill renders small; its touch area is 40 dp high (GLB-081).
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(
            onClick = onClick, shape = CircleShape, color = Color.Transparent,
            modifier = Modifier.heightIn(min = 40.dp).semantics { contentDescription = spoken; this.selected = selected },
        ) {
            Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 4.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) palette.accentSoft else palette.bgSoft,
                    border = if (selected) BorderStroke(1.5.dp, palette.accent) else BorderStroke(1.dp, palette.border),
                ) {
                    Text(
                        if (count != null) "$name $count" else name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else null,
                        color = if (selected) palette.accent else palette.fg,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
