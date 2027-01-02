package com.szdict.app.feature.books

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.ui.theme.LocalIsDark
import com.szdict.app.ui.theme.DarkDictionaryPalette
import com.szdict.app.ui.theme.LightDictionaryPalette
import com.szdict.app.ui.theme.onPage
import com.szdict.core.api.BookLook
import com.szdict.core.api.BookPage
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.theme.DictionaryPalette
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import com.szdict.app.ui.kit.LocalPageLayers
import com.szdict.app.ui.theme.BlendSpec
import com.szdict.app.ui.theme.blended
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.feature.books.format.BookText
import com.szdict.app.feature.books.format.Sections
import com.szdict.app.feature.books.format.looksChinese
import com.szdict.app.feature.conversion.analyseChunked
import com.szdict.app.feature.settings.LetterScale
import com.szdict.app.feature.settings.LinkRow
import com.szdict.app.feature.settings.SettingToggle
import com.szdict.app.feature.voice.VoicePackState
import com.szdict.app.feature.voice.formatSize
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.bleedHorizontally
import com.szdict.app.ui.kit.BookTextLook
import com.szdict.app.ui.kit.PassageText
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.fadeAtTop
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.LocalAppearanceFade
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.BOOK_TEXT_SIZES
import com.szdict.core.api.DictMode
import com.szdict.core.api.PassageSettings
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.Settings
import com.szdict.core.api.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A text of a note, with its words. */
@Composable
internal fun NoteText(session: AppSession, reader: BookReader, text: BookText) {
    val chinese = remember(text) { looksChinese(text.text) }
    val empty = remember(text) { AnalysedPassage.empty(text.text, session.mode, SegmentationMode.HANZI, -1) }
    val arrivals by session.companionArrivals.collectAsState()
    val passage by produceState(empty, text, session.dataGeneration, arrivals) {
        value = runCatching { session.dictionary().analyseChunked(text.text, SegmentationMode.HANZI) }.getOrDefault(empty)
    }
    val look = remember { BookTextLook() }
    PassageText(
        passage, session.selectionFor(reader, passage),
        onTap = { offset ->
            if (passage.isCovered(offset)) session.toggleWordSheet(WordSheetRequest(reader, passage, passage.normaliseOffset(offset), passage.mode, nested = true, restoreOnBack = true, sentence = { at ->
                val parts = sentencesOf(text.text, chinese)
                reader.sheetSentence(text.text, parts.firstOrNull { at <= it.last } ?: parts.lastOrNull())
            }))
        },
        style = MaterialTheme.typography.bodyLarge.merge(TextStyle(fontSize = 20.sp, lineHeight = if (chinese) 29.sp else 30.sp, letterSpacing = 0.sp)),
        ruby = chinese, book = look,
    )
}

/** The table of contents (TXT-138): sections open and close, and stay as they were left in each book. */
@Composable
internal fun ContentsSheet(library: BookLibrary, reader: BookReader, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val tree = reader.contents
    val here = remember(tree) { tree.at(reader.shown?.index ?: 0, reader.place.block) }
    // Until something was opened or closed, only the way to the current chapter is open.
    val first = remember(tree, here) { tree.above(here).toSet() }
    val open = reader.book.openSections ?: first
    fun set(sections: Set<Int>) = library.update(reader.file) { it.copy(openSections = sections) }
    val visible = remember(tree, open) { tree.visible(open) }
    // Inside a closed section the section stands for the current chapter.
    val marked = if (here in visible) here else tree.above(here).firstOrNull { it in visible } ?: here
    AppSheet(onDismiss, wide, strings.text("Contents"), scrolls = false) { close ->
        val allOpen = open.containsAll(tree.sections)
        SheetTitle(
            strings.text("Contents"),
            action = if (tree.sections.isEmpty()) null else {
                {
                    val label = strings.text(if (allOpen) "Collapse all" else "Expand all")
                    WithTooltip(label) {
                        IconButton(onClick = { set(if (allOpen) emptySet() else tree.sections) }) {
                            Icon(if (allOpen) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore, label, tint = palette.fg)
                        }
                    }
                }
            },
        ) { close() }
        val list = rememberLazyListState((visible.indexOf(marked) - 2).coerceAtLeast(0))
        LazyColumn(
            Modifier.weight(1f, fill = false).heightIn(max = 520.dp).fadeAtTop(palette.panel) { if (list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat() }.selectableGroup(),
            state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = sheetBottom(wide)),
        ) {
            items(visible, key = { it }) { i ->
                val entry = tree.entries[i]
                val selected = i == marked
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) palette.accentSoft else palette.panel)
                        .selectable(selected, role = Role.Button) { if (i != here) { reader.player.pause(); reader.open(BookPlace(entry.chapter, entry.block)) }; close() }
                        // Deep levels keep room for their titles on a phone.
                        .heightIn(min = 48.dp).padding(start = (14 + 18 * entry.level.coerceAtMost(5)).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        chapterName(strings, entry.title, entry.chapter), Modifier.weight(1f).padding(top = 10.dp, bottom = 10.dp, end = 14.dp),
                        style = if (entry.level == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                        color = if (selected) palette.accent else palette.fg, fontWeight = if (selected) FontWeight.SemiBold else null,
                    )
                    if (i in tree.sections) {
                        val isOpen = i in open
                        val label = strings.text(if (isOpen) "Collapse" else "Expand")
                        val state = strings.text(if (isOpen) "Expanded" else "Collapsed")
                        IconButton(onClick = { set(if (isOpen) open - i else open + i) }, Modifier.semantics { stateDescription = state }) {
                            Icon(if (isOpen) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight, "$label: ${entry.title}", tint = palette.muted)
                        }
                    }
                }
            }
        }
    }
}

internal fun chapterName(strings: com.szdict.app.i18n.AppStrings, title: String, index: Int): String =
    Sections.numberOf(title)?.let { strings.text("Section {0}", it) } ?: title.ifBlank { if (index == 0) strings.text("Beginning") else strings.text("Chapter {0}", index + 1) }

/** Everything there is to set while reading, and how far the book is read (TXT-134). */
@Composable
internal fun ReaderMenu(session: AppSession, library: BookLibrary, reader: BookReader, wide: Boolean, onVoices: () -> Unit, onPageColor: () -> Unit, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val book = reader.book
    val chapter = reader.shown ?: return
    val fade = LocalAppearanceFade.current
    AppSheet(onDismiss, wide, strings.text("Reading options")) { close ->
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(reader.displayTitle, book.color, rememberCover(library, book), Modifier.size(44.dp, 60.dp).clip(RoundedCornerShape(6.dp)), titled = book.untitledPicture)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(reader.displayTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, color = palette.fg)
                if (reader.displayAuthor.isNotBlank()) Text(reader.displayAuthor, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = { close { session.openBookDetails(book.file) } }, colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.fg)) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                Text(strings.text("Edit"), Modifier.padding(start = 8.dp))
            }
            WithTooltip(strings.text("Close")) { IconButton(onClick = { close() }) { Icon(Icons.Rounded.Close, strings.text("Close"), tint = palette.fg) } }
        }
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.padding(top = 14.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    if (reader.titles.size > 1) Hint(strings.text(if (Sections.numberOf(chapter.title) != null) "Section {0} of {1}" else "Chapter {0} of {1}", chapter.index + 1, reader.titles.size), Modifier.weight(1f))
                    Hint(strings.text("{0} of the book", percent(book.progress)))
                }
                Spacer(Modifier.height(6.dp))
                ProgressLine(book.progress, palette.accent, palette.border)
            }
            if (book.chinese) Box(Modifier.bleedHorizontally(24.dp)) {
                ActionRow(Icons.Outlined.School, strings.text("Words to study"), palette.fg) { reader.player.pause(); close { session.openBookWords(book.file, chapter.index) } }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(strings.text("Theme"))
                val themes = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
                SegmentedPillRow(
                    listOf(strings.text("Auto"), strings.text("Light"), strings.text("Dark")), themes.indexOf(settings.themeMode),
                    { i -> if (themes[i] != settings.themeMode) { val set = { session.updateSettings { it.copy(themeMode = themes[i]) } }; if (fade == null) set() else fade.change { set() } } },
                    Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp,
                )
                LittlePages(settings.bookLook, onCustom = { close(onPageColor) }) { page ->
                    val set = { session.updateSettings { it.copy(bookPage = page) } }
                    if (page != settings.bookPage) { if (fade == null) set() else fade.change { set() } }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(strings.text("Text size"))
                LetterScale(
                    ReaderGlyphs, BOOK_TEXT_SIZES.indices.map { "${it + 1} / ${BOOK_TEXT_SIZES.size}" }, settings.bookTextSize.coerceIn(BOOK_TEXT_SIZES.indices),
                    { step -> session.updateSettings { it.copy(bookTextSize = step) } },
                )
            }
            if (book.source != null || book.chinese) ScriptChoice(session, book) { source, target ->
                library.update(book.file) { it.copy(source = source, target = target) }
                reader.refresh()
            }
            if (book.chinese) {
                // SET-039: a change here is the books' own from then on.
                val passages = settings.bookPassages
                PronunciationSettings(
                    session, passages,
                    onShow = { on -> session.updateSettings { it.copy(bookShowPronunciation = on) } },
                    onUnknown = { on -> session.updateSettings { it.copy(bookOnlyUnknown = on) } },
                    onCharacters = { on -> session.updateSettings { it.copy(bookByCharacters = on) } },
                )
                LaunchedEffect(chapter, passages, session.desk.knowledge(DictMode.MANDARIN)) { reader.countWords() }
                val counted = reader.wordCount
                Unfolding(counted.takeIf { passages.showPronunciation }) { Hint(strings.text("Shown for {0} of {1} words in this chapter", it.first, it.second)) }
                BoundariesToggle(passages.showBoundaries) { on -> session.updateSettings { it.copy(bookShowBoundaries = on) } }
                SettingToggle(strings.text("Tone coloring"), passages.toneColors) { on -> session.updateSettings { it.copy(bookToneColors = on) } }
            }
            if (reader.player.available) {
                HorizontalDivider(color = palette.border)
                VoiceSpeedAndPause(session) { reader.player.settingsChanged() }
                VoiceDownload(session)
                val voice = reader.player.voice(book.chinese)
                if (voice != null) VoiceRow(strings.text("Voice"), voice) { close(onVoices) }
                AllowControls(session)
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** The page colours (SET-040): each a small book page with its ink and accent; the chosen one is lifted. The custom one opens the choice of its colour. */
@Composable
private fun LittlePages(look: BookLook, onCustom: () -> Unit, onSelect: (BookPage) -> Unit) {
    val selected = look.page
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val dark = LocalIsDark.current
    val app = if (dark) DarkDictionaryPalette else LightDictionaryPalette
    val still = LocalReduceMotion.current
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        for (page in BookPage.entries) {
            val custom = page == BookPage.CUSTOM
            val colors = remember(page, dark, look.custom) { app.onPage(BookLook(page, look.custom), dark) }.blended(still || LocalPageLayers.current != null)
            val chosen = page == selected
            // How far the page is chosen: its outline, shadow and lift come and go together.
            val part by animateFloatAsState(if (chosen) 1f else 0f, if (still) snap() else BlendSpec)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).selectable(chosen, role = if (custom) Role.Button else Role.RadioButton) { if (custom) onCustom() else onSelect(page) }.padding(start = 4.dp, top = 10.dp, end = 4.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(contentAlignment = Alignment.BottomCenter) {
                    LittlePage(colors, palette.accent) { part }
                    // It is the one that asks before it is taken.
                    if (custom) Icon(Icons.Outlined.Palette, null, Modifier.graphicsLayer { translationY = -5.dp.toPx() * part }.padding(bottom = 7.dp).size(20.dp), tint = colors.accent)
                }
                Text(
                    strings.text(pageName(page, dark)), style = MaterialTheme.typography.bodySmall, color = lerp(palette.muted, palette.fg, part),
                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A page with a heading and three lines, darker towards its spine; [ring] is the outline of the chosen one, as strong as it is [chosen]. */
@Composable
private fun LittlePage(colors: DictionaryPalette, ring: Color, chosen: () -> Float) {
    val shape = RoundedCornerShape(topStart = 5.dp, topEnd = 9.dp, bottomEnd = 9.dp, bottomStart = 5.dp)
    Box(
        Modifier.widthIn(max = 62.dp).fillMaxWidth().aspectRatio(0.75f)
            .graphicsLayer {
                translationY = -5.dp.toPx() * chosen()
                shadowElevation = (2f + 3f * chosen()).dp.toPx()
                this.shape = shape
                clip = true
            }
            .background(colors.bg)
            .drawBehind {
                drawRect(Brush.horizontalGradient(listOf(colors.fg.copy(alpha = 0.16f), Color.Transparent), endX = size.width * 0.13f))
                val left = size.width * 0.22f
                val room = size.width * 0.64f
                fun line(top: Float, width: Float, height: Float, color: Color) =
                    drawRoundRect(color, Offset(left, size.height * top), Size(room * width, height), CornerRadius(height / 2))
                line(0.14f, 0.6f, 6.dp.toPx(), colors.accent)
                val ink = colors.fg.copy(alpha = 0.55f)
                line(0.30f, 1f, 3.dp.toPx(), ink)
                line(0.41f, 1f, 3.dp.toPx(), ink)
                line(0.52f, 0.65f, 3.dp.toPx(), ink)
                // Twice as wide as it shows: the outer half is clipped away.
                val outline = shape.createOutline(size, layoutDirection, this)
                drawOutline(outline, colors.border, style = Stroke(2.dp.toPx()))
                drawOutline(outline, ring, alpha = chosen(), style = Stroke(5.dp.toPx()))
            },
    )
}

private fun pageName(page: BookPage, dark: Boolean): String = when (page) {
    BookPage.PAPER -> "Paper"
    BookPage.WHITE -> if (dark) "Black" else "White"
    BookPage.SEPIA -> "Sepia"
    BookPage.GREEN -> "Green"
    BookPage.CUSTOM -> "Custom"
}

/** The letters of the reader's text sizes: a scale, not the sizes themselves. */
private val ReaderGlyphs = listOf(12.dp, 14.dp, 16.dp, 18.dp, 20.dp, 23.dp, 26.dp, 29.dp)

/** MED-106: what notifications are for, while they are off. The system's own question has no room for it. */
@Composable
private fun AllowControls(session: AppSession) {
    val controls = remember(session) { session.env.service<NowPlaying>(NowPlaying.KEY) } ?: return
    val allowed by controls.allowed.collectAsState()
    if (allowed) return
    val strings = appStrings()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Hint(strings.text("Allow notifications to pause the voice from the lock screen and the notification shade."), Modifier.weight(1f))
        OutlinedButton(onClick = { session.scope.launch { controls.allow() } }, colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalDictionaryPalette.current.fg)) { Text(strings.text("Allow")) }
    }
}

/** The pronunciation settings (SET-017, SET-030), for the app in Settings and for books in the reader. */
@Composable
internal fun PronunciationSettings(
    session: AppSession, passages: PassageSettings, onShow: (Boolean) -> Unit, onUnknown: (Boolean) -> Unit, onCharacters: (Boolean) -> Unit, description: String? = null,
) {
    val strings = appStrings()
    Column {
        SettingToggle(strings.text(if (description == null) "Show pronunciation" else "Show pronunciation above sentences"), passages.showPronunciation, description, onShow)
        Unfolding(passages.takeIf { it.showPronunciation }) { shown ->
            Column {
                val marks = session.desk.keepsLearning
                SettingToggle(
                    strings.text("Only for words I don't know"), shown.onlyUnknown,
                    strings.text(if (marks) "Words of your HSK level, words you marked as known and words you know from reading or flashcards go without" else "Words of your HSK level go without"), onUnknown,
                )
                Unfolding(shown.takeIf { it.onlyUnknown }) { s ->
                    SettingToggle(
                        strings.text("Not for words made of characters from my HSK level"), s.byCharacters,
                        strings.text("Words outside HSK, such as 一个, go without when you know all their characters"), onCharacters,
                    )
                }
            }
        }
    }
}

/** Word segmentation made visible (`show_boundaries`): the same in Settings and in the reader. */
@Composable
internal fun BoundariesToggle(shown: Boolean, onChange: (Boolean) -> Unit) {
    val strings = appStrings()
    SettingToggle(strings.text("Reading boundaries"), shown, strings.text("A line under each word shows where it begins and ends"), onChange)
}

/** The voices for one language (MED-103): a tap chooses one and lets it be heard. */
@Composable
internal fun VoiceSheet(session: AppSession, player: BookPlayer, chinese: Boolean, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val title = strings.text(if (chinese) "Chinese voice" else "English voice")
    session.settings.collectAsState().value   // the chosen voice
    DisposableEffect(Unit) { onDispose { player.sampleEnds() } }
    AppSheet(onDismiss, wide, title) { close ->
        SheetTitle(title) { close() }
        VoiceList(player.voices(chinese), player.voice(chinese)) { voice ->
            session.updateSettings { it.withVoice(voice) }
            player.sample(voice)
        }
    }
}

@Composable
private fun VoiceList(voices: List<BookVoice>, chosen: BookVoice?, onPick: (BookVoice) -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column(Modifier.padding(horizontal = 12.dp).padding(top = 8.dp).selectableGroup()) {
        for (voice in voices) {
            val selected = voice.id == chosen?.id
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (selected) palette.accentSoft else palette.panel)
                    .selectable(selected, role = Role.RadioButton) { onPick(voice) }.heightIn(min = 60.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                RadioButton(selected, null, colors = RadioButtonDefaults.colors(selectedColor = palette.accent, unselectedColor = palette.muted))
                Text(voice.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = palette.fg)
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = palette.muted)
            }
        }
    }
}

private fun Settings.withVoice(voice: BookVoice): Settings = if (voice.chinese) copy(bookVoiceChinese = voice.id) else copy(bookVoiceEnglish = voice.id)

/** The chosen voice, as wide as the switches above it; a tap opens the list. */
@Composable
internal fun VoiceRow(label: String, voice: BookVoice, onClick: () -> Unit) = LinkRow(label, value = voice.name, onClick = onClick)

/** Where the voices are fetched separately (Google Play, ARCH-210): the download. Until then the system's voice reads. */
@Composable
internal fun VoiceDownload(session: AppSession) {
    val pack = remember(session) { session.env.service<BookSpeech>(BookSpeech.KEY)?.pack } ?: return
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val state by pack.state.collectAsState()
    val now = state
    if (now is VoicePackState.Present || now is VoicePackState.Checking || (now is VoicePackState.Failed && !now.retryable)) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (now) {
            is VoicePackState.Missing -> Hint(now.sizeBytes?.let { strings.text("Natural voices need a one-time download of {0}.", formatSize(it)) } ?: strings.text("Natural voices need a one-time download."))
            is VoicePackState.Downloading -> {
                val progress = now.progress
                Hint(
                    when {
                        now.waitingForWifi -> strings.text("Waiting for Wi-Fi")
                        progress != null -> strings.text("Downloading the voices… {0}%", (progress * 100).toInt())
                        else -> strings.text("Downloading the voices…")
                    },
                )
                if (progress != null) ProgressLine(progress, palette.accent, palette.border)
            }
            else -> Hint(strings.text("Could not download the voices."))
        }
        val action = when {
            now is VoicePackState.Missing -> "Download the voices"
            now is VoicePackState.Failed -> "Retry"
            now is VoicePackState.Downloading && now.waitingForWifi -> "Download now"
            else -> null
        }
        if (action != null) OutlinedButton(onClick = session.voiceOffers::download, colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.fg)) { Text(strings.text(action)) }
    }
}

/** Speed, pauses and voices of everything the app reads aloud (SET-031…035), in Settings; the download is in [com.szdict.app.feature.voice.VoiceModelsPanel]. */
@Composable
internal fun ReadAloudSettings(session: AppSession) {
    val speech = remember(session) { session.env.service<BookSpeech>(BookSpeech.KEY) } ?: return
    val strings = appStrings()
    session.settings.collectAsState().value   // the chosen voices
    val voices by speech.voices.collectAsState()
    var open by remember { mutableStateOf<Boolean?>(null) }
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
    var sample by remember { mutableStateOf<Job?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VoiceSpeedAndPause(session) {}
        // Cantonese is read by the system's voice, which has no choice here.
        if (voices.isNotEmpty()) for (chinese in listOf(true, false)) {
            session.voice(chinese)?.let { VoiceRow(strings.text(if (chinese) "Chinese voice" else "English voice"), it) { open = chinese } }
        }
    }
    open?.let { chinese ->
        val title = strings.text(if (chinese) "Chinese voice" else "English voice")
        val closed = { open = null; sample?.cancel(); sample = null; speech.stop() }
        AppSheet(closed, wide, title) { close ->
            SheetTitle(title) { close() }
            VoiceList(session.voices(chinese), session.voice(chinese)) { voice ->
                session.updateSettings { it.withVoice(voice) }
                sample?.cancel()
                session.interruptBook?.invoke()
                session.stopPlayback()
                speech.stop()
                sample = session.voiceTurns.start { session.sample(voice) }
            }
        }
    }
}
