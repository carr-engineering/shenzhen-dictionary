package com.szdict.app.feature.english

import com.szdict.app.benchmark.ProbeReady
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import com.szdict.app.ui.kit.LinkedText
import com.szdict.app.feature.entry.EntryShareButton
import com.szdict.core.api.Routes
import com.szdict.core.api.Route
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppPlatform
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.TermSheet
import com.szdict.app.WordSheetRequest
import com.szdict.app.feature.entry.EntryFrame
import com.szdict.app.feature.entry.EntryFrameState
import com.szdict.app.i18n.appStrings
import com.szdict.app.i18n.AppStrings
import com.szdict.app.ui.kit.BandPill
import com.szdict.app.ui.kit.CardAudio
import com.szdict.app.ui.kit.EnglishCardActions
import com.szdict.app.ui.kit.EnglishCardView
import com.szdict.app.feature.conversion.inUserScript
import com.szdict.app.ui.kit.EnglishDefinitions
import com.szdict.app.ui.kit.EnglishTermSizeLarge
import com.szdict.app.ui.kit.EntryCardView
import com.szdict.app.ui.kit.PlayButton
import com.szdict.app.ui.kit.RedirectLine
import com.szdict.app.ui.kit.ExpanderToggle
import com.szdict.app.ui.kit.SectionChip
import com.szdict.app.ui.kit.SectionLabel
import com.szdict.app.ui.kit.SectionNav
import com.szdict.app.ui.kit.TermReadings
import com.szdict.app.ui.kit.bandLabel
import com.szdict.app.ui.kit.englishAudio
import com.szdict.app.ui.kit.ipaText
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.EnglishCard
import com.szdict.core.api.EnglishPart
import com.szdict.core.api.EntryCard
import com.szdict.core.api.SectionKind
import com.szdict.core.api.SegmentationMode
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the English page shows (ENT-150…155). */
private class EnglishPage(
    val card: EnglishCard?,
    /** The other cards of the same lookup (a form that is also a headword: `banked` → bank). */
    val others: List<EnglishCard>,
    val within: List<EnglishCard>,
    /** IN CHINESE DEFINITIONS: Chinese entries whose glosses use the word, by source (SRCH-035). */
    val glossSections: List<Pair<SectionKind, List<EntryCard>>>,
) {
    /** Appears in: the phrases the word is a word of, a page at a time. */
    var appearsTotal by mutableIntStateOf(0)
    val appears = mutableStateListOf<EnglishCard>()
    var loadingMore by mutableStateOf(false)
}

private const val GLOSS_ROWS = 30

/** How long a page waits for the English pack before it says there is no entry (it still updates later). */
private const val PACK_PATIENCE_MS = 20_000L
private const val APPEARS_PAGE = 25

/** A section of the page: a label item, then [items] more list items. */
private class PageSection(val key: String, val title: String, val count: Int?, val items: Int, val chip: Boolean = true)

/** List positions before the sections: the head and the chip row. */
private const val NAV_INDEX = 1

/**
 * The English page (ENT-154): one page, no tabs — headword, IPA, play, frequency badge, redirect
 * line, numbered definitions with markers and Chinese terms (each opens the term sheet, ENT-155),
 * then the sections FORMS, ALSO, WORDS WITHIN (phrases), APPEARS IN and IN CHINESE DEFINITIONS under the
 * sticky section chips of the Chinese entry page.
 */
@Composable
fun EnglishEntryScreen(
    session: AppSession,
    route: DetailRoute.English,
    twoPane: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    var showBack by remember(route.key) { mutableStateOf(session.showsBack(route, twoPane)) }
    if (session.routes.any { it.key == route.key }) showBack = session.showsBack(route, twoPane)
    val frame = EntryFrameState(twoPane, showBack, onBack, onClose)
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val script = settings.script(route.mode)
    var page by remember(route.key) { mutableStateOf<EnglishPage?>(null) }
    var error by remember(route.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(route.key, script) {
        try {
            val dictionary = session.dictionary(route.mode)
            var cards: List<EnglishCard>
            while (true) {
                val seen = dictionary.companionGeneration.value
                val ready = session.env.appPlatform != AppPlatform.WEB || dictionary.englishAvailable()
                cards = dictionary.englishLookup(route.headword)
                if (cards.isNotEmpty() || ready) break
                // Web fetches the pack on first need (ARCH-143): a page opened by its link waits for it.
                val arrival = dictionary.companionGeneration
                if (withTimeoutOrNull(PACK_PATIENCE_MS) { arrival.first { it != seen } } == null) {
                    page = EnglishPage(null, emptyList(), emptyList(), emptyList())
                    arrival.first { it != seen }
                }
            }
            val main = cards.firstOrNull { it.headword.equals(route.headword, ignoreCase = false) } ?: cards.firstOrNull()
            val within = main?.wordsWithin.orEmpty().mapNotNull { w -> dictionary.englishLookup(w).firstOrNull() }
            val result = dictionary.search(main?.headword ?: route.headword, script)
            val gloss = result.english.sections.mapNotNull { section ->
                val rows = if (section.refs.isNotEmpty()) dictionary.cards(section.refs.take(GLOSS_ROWS), script) else section.cards.take(GLOSS_ROWS)
                if (rows.isEmpty()) null else section.kind to rows
            }
            val containing = main?.let { dictionary.englishContaining(it.headword, 0, APPEARS_PAGE) }
            page = EnglishPage(main, cards.filter { it !== main }, within, gloss).apply {
                appearsTotal = containing?.total ?: 0
                appears += containing?.cards.orEmpty()
            }
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = strings.text("Unable to load entry") + (e.message?.let { ": $it" } ?: "")
        }
    }
    val playing by session.playing.collectAsState()
    val sheetTerm = session.wordSheet?.term
    // ENT-155: a term opens the term sheet over the page; Back from a page opened there returns to it.
    val openTerm: (EnglishCard, Int) -> Unit = { card, index ->
        session.openWordSheet(
            WordSheetRequest(
                owner = route, passage = emptyPassage(route), offset = 0, mode = route.mode, nested = true,
                term = TermSheet(card, index), restoreOnBack = true,
            ),
        )
    }
    val readings = TermReadings(session, route.mode)
    val actions = EnglishCardActions(
        readings = readings,
        onOpen = { session.openEnglish(it.headword, nested = true, mode = route.mode) },
        onTerm = { card, part -> openTerm(card, part.index) },
        onWord = { session.openEnglish(it, nested = true, mode = route.mode) },
        audio = { englishAudio(session, it.headword, playing) },
        highlighted = { card -> sheetTerm?.takeIf { it.cardId == card.id }?.index },
        within = { word -> session.dictionary(route.mode).englishLookup(word).firstOrNull() },
    )
    // ENT-154: like a Chinese entry, the app bar shows the headword only once the page's own
    // headword has scrolled out of view.
    val list = rememberLazyListState()
    val density = LocalDensity.current
    val headwordPx = with(density) { 56.dp.toPx() }
    val titleVisible by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > headwordPx } }
    ProbeReady("english", page != null)
    val headword = page?.card?.headword ?: route.headword
    val shareUrl = remember(headword) { Routes.url(Route.EnglishWord(headword)) }
    EntryFrame(
        title = headword,
        frame = frame,
        titleVisible = titleVisible,
        action = page?.card?.let { card -> { EntryShareButton(shareUrl, headword, englishShareText(inUserScript(card, route.mode), strings)) } },
    ) {
        val current = page
        when {
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error.orEmpty(), color = palette.muted, modifier = Modifier.padding(24.dp))
            }
            current == null -> Box(Modifier.fillMaxSize())
            current.card == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(strings.text("No dictionary entry"), color = palette.muted, modifier = Modifier.padding(24.dp))
            }
            else -> {
                val card = inUserScript(current.card, route.mode)
                val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val side = Modifier.padding(horizontal = 16.dp)
                val glossCount = current.glossSections.sumOf { it.second.size }
                val moreAppears = current.appearsTotal > current.appears.size
                val sections = buildList {
                    if (card.forms.isNotEmpty()) add(PageSection("forms", "Forms", null, 0))
                    if (current.others.isNotEmpty()) add(PageSection("also", "Also", current.others.size, current.others.size))
                    if (current.within.isNotEmpty()) add(PageSection("within", "Words within", current.within.size, current.within.size))
                    if (current.appears.isNotEmpty()) add(PageSection("appears", "Appears in phrases", current.appearsTotal, current.appears.size + if (moreAppears) 1 else 0))
                    val sources = if (current.glossSections.size > 1) current.glossSections.size else 0
                    add(PageSection("gloss", "In Chinese definitions", glossCount, glossCount + sources, chip = glossCount > 0))
                }
                // One chip would have nowhere to jump to: no row at all.
                val nav = sections.count { it.chip } >= 2
                @Composable
                fun Label(key: String) {
                    val section = sections.first { it.key == key }
                    SectionLabel(section.title, section.count, side.padding(top = if (nav && section === sections.first()) 4.dp else 20.dp, bottom = 4.dp))
                }
                LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
                    item(key = "head") {
                        // The chip row brings almost no space of its own; the definitions need room above it.
                        Column(side.padding(top = 8.dp, bottom = if (nav) 16.dp else 0.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(card.headword, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = palette.fg, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
                                englishAudio(session, card.headword, playing)?.let { PlayButton(enabled = true, playing = it.playing, onClick = it.onPlay) }
                            }
                            val ipa = ipaText(card.ipa)
                            if (ipa.isNotEmpty()) Text(ipa, style = MaterialTheme.typography.titleMedium, color = palette.accent)
                            bandLabel(card.band)?.let {
                                Spacer(Modifier.height(8.dp))
                                BandPill(strings.text(it))
                            }
                            card.redirect?.let { r ->
                                Spacer(Modifier.height(8.dp))
                                RedirectLine(r, { session.openEnglish(it, nested = true, mode = route.mode) }, MaterialTheme.typography.bodyLarge)
                            }
                            Spacer(Modifier.height(12.dp))
                            EnglishDefinitions(
                                card, EnglishTermSizeLarge, sheetTerm?.takeIf { it.cardId == card.id }?.index,
                                { openTerm(card, it.index) }, stacked = true, readings = readings,
                            )
                        }
                    }
                    if (nav) stickyHeader(key = "nav") {
                        val chips = sections.filter { it.chip }
                        var next = NAV_INDEX + 1
                        val starts = sections.associate { s -> s.key to next.also { next += 1 + s.items } }
                        SectionNav(
                            chips.map { SectionChip(it.key, strings.text(it.title), it.count) },
                            remember(starts) { IntArray(chips.size) { starts.getValue(chips[it].key) } },
                            list, NAV_INDEX,
                        )
                    }
                    if (card.forms.isNotEmpty()) item(key = "forms") {
                        Column {
                            Label("forms")
                            Box(side) { FormsLine(card) { session.openEnglish(it, nested = true, mode = route.mode) } }
                        }
                    }
                    if (current.others.isNotEmpty()) {
                        item(key = "others-h") { Label("also") }
                        items(current.others, key = { "o:" + it.id }) { EnglishCardView(it, actions, side) }
                    }
                    if (current.within.isNotEmpty()) {
                        item(key = "within-h") { Label("within") }
                        items(current.within, key = { "w:" + it.id }) { EnglishCardView(it, actions, side) }
                    }
                    if (current.appears.isNotEmpty()) {
                        item(key = "appears-h") { Label("appears") }
                        items(current.appears.toList(), key = { "a:" + it.id }) { EnglishCardView(it, actions, side) }
                        if (moreAppears) item(key = "appears-more") {
                            Box(side.fillMaxWidth().padding(top = 4.dp).alpha(if (current.loadingMore) 0.5f else 1f)) {
                                ExpanderToggle(
                                    strings.text("Show {0} more", minOf(current.appearsTotal - current.appears.size, APPEARS_PAGE)),
                                    expanded = false,
                                    onToggle = { current.loadMore(session, route) },
                                )
                            }
                        }
                    }
                    item(key = "gloss-h") {
                        Column {
                            Label("gloss")
                            if (current.glossSections.isEmpty()) {
                                Text(
                                    strings.text("No Chinese definitions use “{0}”.", card.headword),
                                    style = MaterialTheme.typography.bodyMedium, color = palette.muted,
                                    modifier = side.padding(vertical = 8.dp),
                                )
                            }
                        }
                    }
                    current.glossSections.forEach { (kind, rows) ->
                        if (current.glossSections.size > 1) {
                            item(key = "gs:" + kind.name) {
                                Text(
                                    strings.text(sourceLabel(kind)),
                                    style = MaterialTheme.typography.labelLarge, color = palette.muted,
                                    modifier = side.padding(top = 10.dp, bottom = 2.dp),
                                )
                            }
                        }
                        items(rows, key = { "g:" + kind.name + ":" + it.id }) { row ->
                            EntryCardView(
                                card = row,
                                modifier = side,
                                onClick = { session.openEntry(row.id, route.mode, nested = true) },
                                audio = CardAudio(playing == row.id) { session.play(row.id, row.audio, route.mode) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Fetches the next phrases; a failure leaves the button to be tapped again (GLB-034). */
private fun EnglishPage.loadMore(session: AppSession, route: DetailRoute.English) {
    val word = card?.headword ?: return
    if (loadingMore) return
    loadingMore = true
    session.scope.launch {
        try {
            appears += session.dictionary(route.mode).englishContaining(word, appears.size, APPEARS_PAGE).cards
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        } finally {
            loadingMore = false
        }
    }
}

private fun sourceLabel(kind: SectionKind): String = when (kind) {
    SectionKind.ENGLISH_CC_CANTO -> "Cantonese (CC-Canto)"
    SectionKind.ENGLISH_CC_CEDICT -> "Mandarin (CC-CEDICT)"
    SectionKind.ENGLISH_UNIHAN -> "Unicode (Unihan)"
    else -> "Matches"
}

/** One bullet per form (`• Past tense  banked`), each form a link to its own lookup. */
@Composable
private fun FormsLine(card: EnglishCard, onWord: (String) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        card.forms.forEachIndexed { i, (form, word) ->
            val text = remember(form, word, palette, strings) {
                buildAnnotatedString {
                    append(strings.text(form.label))
                    append("  ")
                    val start = length
                    append(word)
                    addLink(
                        LinkAnnotation.Clickable("form-$i", TextLinkStyles(SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))) { onWord(word) },
                        start, length,
                    )
                }
            }
            Row(verticalAlignment = Alignment.Top) {
                Text("•", style = MaterialTheme.typography.bodyLarge, color = palette.muted, modifier = Modifier.padding(end = 10.dp))
                LinkedText(text, MaterialTheme.typography.bodyLarge, palette.muted)
            }
        }
    }
}

/** The term sheet has no passage of its own; this stands in so the request type stays one. */
private fun emptyPassage(route: DetailRoute.English): AnalysedPassage =
    AnalysedPassage(route.headword, route.mode, SegmentationMode.HANZI, 0, emptyList(), emptyList())

/**
 * The message shared with an English word's link: the headword and its IPA, then each numbered
 * definition with its markers in the interface language (`1. Noun 银行、堤、岸`).
 */
internal fun englishShareText(card: EnglishCard, strings: AppStrings): String = buildString {
    append(card.headword)
    card.ipa?.takeIf { it.isNotBlank() }?.let { append(" /").append(it).append('/') }
    card.lines.forEachIndexed { i, line ->
        val body = line.parts.joinToString("") {
            when (it) {
                is EnglishPart.Marker -> strings.text(it.key) + " "
                is EnglishPart.Term -> it.text
                is EnglishPart.Separator -> it.text
                is EnglishPart.Plain -> it.text
            }
        }.trim()
        if (body.isNotEmpty()) append('\n').append(if (card.lines.size > 1) "${i + 1}. " else "").append(body)
    }
}
