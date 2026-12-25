package com.szdict.app.feature.entry

import com.szdict.app.ui.kit.focusReturnsHere
import com.szdict.app.ui.kit.AppMenu
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.theme.LocalIsDark
import com.szdict.core.api.*
import engineering.carr.strokes.core.StrokeOrder
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Ink & brick (ENT-122): ink, brick, stone, rose, sepia, indigo-grey, then five accents for complex forms. */
private val LightStrokePartColors = listOf(
    Color(0xFF221F1A), Color(0xFFA53A2B), Color(0xFF7D766A), Color(0xFFC77B6A), Color(0xFF7A5A24), Color(0xFF5A6478),
    Color(0xFF286A64), Color(0xFF834975), Color(0xFF395991), Color(0xFF96611C), Color(0xFF536B32),
)

/** Ink & brick for dark surfaces, in the same part order. */
private val DarkStrokePartColors = listOf(
    Color(0xFFEAE4D8), Color(0xFFD46A58), Color(0xFFA69E8F), Color(0xFFE8A091), Color(0xFFC49A4E), Color(0xFF97A0B4),
    Color(0xFF67BFB2), Color(0xFFD798C7), Color(0xFF90B4F5), Color(0xFFE8B56A), Color(0xFFB2C985),
)

/** Scoped to one headword route so lazy disposal and trips to a definition preserve the zoom. */
internal class ExplorerState(val original: String) {
    var form by mutableStateOf(original)
    var trail by mutableStateOf(emptyList<FocusPart>())
    val info = mutableStateMapOf<String, CharacterInfo>()
    val extra = mutableStateMapOf<String, StrokeOrder?>()
    private val reads = Mutex()

    suspend fun ensureInfo(actions: EntryActions, glyphs: List<String>) = reads.withLock {
        val missing = glyphs.distinct().filter { it !in info }
        if (missing.isNotEmpty()) {
            try {
                info.putAll(actions.session.dictionary(actions.route.mode).characterInfo(missing, actions.script))
            } catch (_: DictException) {
                // A missing optional pack must not disable the standalone drawing.
            }
        }
    }
}

@Composable
internal fun FocusCard(
    state: ExplorerState, word: EntryCard, orders: Map<String, StrokeOrder>, actions: EntryActions,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val provider = rememberStrokeProvider()
    val form = state.form
    val root = orders[form] ?: state.extra[form]
    val trail = state.trail
    val part = trail.lastOrNull() ?: FocusPart(form, root?.strokes?.indices?.toList().orEmpty())
    val model = orders[part.glyph] ?: state.extra[part.glyph]
    val data = state.info[part.glyph]
    val kids = remember(root, part, model, data) {
        if (root == null) emptyList() else focusChildren(root, part, model, data)
    }
    var hovered by remember(root, part, kids) { mutableStateOf<FocusPart?>(null) }
    // For entries without a stroke partition, keep dictionary links within the card.
    val links = if (trail.isEmpty() && kids.isEmpty() && (root?.componentCount ?: 0) < 2)
        data?.parts.orEmpty().filter { it != form && FocusPart(it, emptyList()).hasGlyph } else emptyList()
    LaunchedEffect(state, form, part.glyph, root, model, kids, links) {
        val glyphs = (kids + part).filter { it.hasGlyph }.map { it.glyph }.distinct()
        val drawings = glyphs.filter { it !in orders && it !in state.extra }
        state.ensureInfo(actions, glyphs + links)
        // Preload only the next drawing level.
        if (drawings.isNotEmpty()) {
            val loaded = loadStrokeOrders(provider, drawings)
            drawings.forEach { state.extra[it] = loaded[it] }
        }
    }
    val inks = if (LocalIsDark.current) DarkStrokePartColors else LightStrokePartColors
    val drill: (FocusPart) -> Unit = { state.trail = trail + it }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.panel,
        border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (part.hasGlyph) LookupGlyph(part.glyph, data?.entries.orEmpty(), actions)
                else if (root != null) PartThumbnail(root, part, palette.fg, Modifier.size(44.dp))
                Column(Modifier.weight(1f)) {
                    val readings = data?.readingText().orEmpty()
                    if (readings.isNotBlank()) Text(readings, color = palette.fg, style = MaterialTheme.typography.titleMedium)
                    val facts = buildList {
                        (part.ids.size.takeIf { it > 0 } ?: data?.strokes)?.let {
                            add(strings.text(if (it == 1) "1 stroke" else "{0} strokes", it))
                        }
                        data?.radical?.let { add(strings.text("radical {0}", it)) }
                    }
                    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = palette.muted, style = MaterialTheme.typography.bodySmall)
                }
                if (trail.isNotEmpty()) {
                    val parent = trail.dropLast(1).lastOrNull()?.glyph ?: form
                    TextButton(onClick = { state.trail = trail.dropLast(1) }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, strings.text("Back"), modifier = Modifier.size(18.dp))
                        Text(parent, fontSize = 18.sp)
                    }
                } else {
                    FormPicker(state, word, orders, actions)
                }
            }
            data?.definition?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.fg) }
            if (root != null) BoxWithConstraints(Modifier.fillMaxWidth()) {
                val height = (maxWidth * .55f).coerceIn(154.dp, 232.dp)
                val cols = if (maxWidth >= 458.dp && kids.size > 2) 3 else 2
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusDrawing(root, part, kids, inks, hovered, { hovered = it },
                        Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(12.dp))
                            .background(palette.bg).semantics { contentDescription = if (part.hasGlyph) part.glyph else strings.text("Strokes {0}", strokeRanges(part.ids)) }, drill)
                    kids.chunked(cols).forEach { row ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (child in row) {
                                FocusTile(root, child, state.info[child.glyph], inks[child.slot % inks.size],
                                    Modifier.weight(1f).fillMaxHeight(), { active ->
                                        if (active) hovered = child else if (hovered == child) hovered = null
                                    }) { drill(child) }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (kids.isEmpty() && trail.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth().background(palette.bgSoft, RoundedCornerShape(12.dp)).padding(top = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(strings.text("Strokes {0} in {1}", strokeRanges(part.ids), form),
                                style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            TextButton(onClick = { state.trail = emptyList() }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(16.dp))
                                Text(strings.text("Whole {0}", form))
                            }
                        }
                    }
                }
            }
            for (row in links.chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (glyph in row) {
                        val info = state.info[glyph]
                        Row(Modifier.weight(1f).background(palette.bgSoft, RoundedCornerShape(12.dp)).padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            LookupGlyph(glyph, info?.entries.orEmpty(), actions)
                            info?.definition?.let { Text(it.substringBefore(';'), style = MaterialTheme.typography.bodySmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, color = palette.fg) }
                        }
                    }
                }
            }
        }
    }
}

internal fun CharacterInfo.readingText() = entries.filterNot { it.noReading || it.reading.isEmpty }
    .distinctBy { it.reading.canonical.lowercase() }.joinToString(" · ") { it.reading.display.lowercase() }

@Composable
private fun LookupGlyph(glyph: String, entries: List<EntryCard>, actions: EntryActions) {
    val palette = LocalDictionaryPalette.current
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val active = hover || pressed || focused
    val title = appStrings().text("Words at 「{0}」", glyph)
    val button = if (entries.none { it.id != actions.route.entryId }) Modifier else
        Modifier.clickable(source, indication = null, role = Role.Button, onClickLabel = title) {
            if (entries.size == 1) actions.openEntry(entries.single().id) else actions.openCards(title, glyph, entries)
        }
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(12.dp))
        .background(if (active) palette.accentSoft else Color.Transparent).then(button)
        .semantics { heading() }, contentAlignment = Alignment.Center) {
        Text(glyph, fontSize = 32.sp, lineHeight = 40.sp, color = if (active) palette.accent else palette.fg)
    }
}

/** Both tabs share the selected root form. A successful provider read is required for every option. */
@Composable
internal fun FormPicker(state: ExplorerState, word: EntryCard, orders: Map<String, StrokeOrder>, actions: EntryActions) {
    val provider = rememberStrokeProvider()
    val script = actions.script
    val context = remember(word, state) { contextualForms(state.original, word) }
    val alternatives = otherForms(context, state.info)
    LaunchedEffect(state, context, orders, alternatives) {
        state.ensureInfo(actions, context)
        val candidates = alternatives.filter { it !in orders && it !in state.extra }
        if (candidates.isNotEmpty()) {
            val loaded = loadStrokeOrders(provider, candidates)
            candidates.forEach { state.extra[it] = loaded[it] }
        }
    }
    val options = formOptions(context, alternatives) { orders[it] != null || state.extra[it] != null }
    if (!options.canChoose) return
    val (forms, others) = options
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.focusReturnsHere(expanded).clip(RoundedCornerShape(12.dp)).border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = strings.text("Character form")) { expanded = true }
            .heightIn(min = 48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(state.form, fontSize = 18.sp, color = palette.fg)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp), tint = palette.muted)
        }
        AppMenu(expanded, onDismissRequest = { expanded = false }, shape = RoundedCornerShape(12.dp), tonalElevation = 0.dp) {
            for ((heading, choices) in listOf("In this word" to forms, "Other forms" to others)) {
                if (choices.isEmpty()) continue
                if (choices === others && forms.isNotEmpty()) HorizontalDivider(color = palette.border)
                Text(strings.text(heading), Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium, color = palette.muted)
                for (glyph in choices) {
                    val traditional = when {
                        glyph == state.original -> script == Script.TRADITIONAL
                        glyph in forms -> script == Script.SIMPLIFIED
                        context.any { glyph in state.info[it]?.traditional.orEmpty() } -> true
                        else -> false
                    }
                    DropdownMenuItem(text = {
                        Text(glyph + "  " + strings.text(if (traditional) "Traditional" else "Simplified"),
                            color = if (glyph == state.form) palette.accent else palette.fg)
                    }, modifier = Modifier.semantics { selected = glyph == state.form }, onClick = {
                        state.form = glyph
                        state.trail = emptyList()
                        expanded = false
                    })
                }
            }
        }
    }
}

@Composable
private fun FocusTile(root: StrokeOrder, part: FocusPart, info: CharacterInfo?, ink: Color, modifier: Modifier,
                      onHover: (Boolean) -> Unit, select: () -> Unit) {
    val interactions = remember(part) { MutableInteractionSource() }
    val hover by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    LaunchedEffect(hover, focused, part) { onHover(hover || focused) }
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val where = positionLabel(part.position, strings)
    val numbers = strokeRanges(part.ids)
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(palette.bgSoft)
        .clickable(interactionSource = interactions, indication = androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClickLabel = strings.text("Explore {0}", if (part.hasGlyph) part.glyph else where), onClick = select)
        .semantics { stateDescription = strings.text("Strokes {0}", numbers) }
        .heightIn(min = 82.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (part.hasGlyph) Text(part.glyph, color = ink, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium)
            else PartThumbnail(root, part, ink, Modifier.size(26.dp))
            if (part.radical) Text(strings.text("Radical"), color = palette.muted, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = palette.muted)
        }
        info?.definition?.substringBefore(';')?.substringBefore(',')?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = palette.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text("$where · $numbers", color = palette.muted, style = MaterialTheme.typography.bodySmall)
    }
}
