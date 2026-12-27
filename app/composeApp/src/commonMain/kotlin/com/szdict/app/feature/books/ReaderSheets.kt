package com.szdict.app.feature.books

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.feature.books.format.BookText
import com.szdict.app.feature.books.format.looksChinese
import com.szdict.app.feature.conversion.analyseChunked
import com.szdict.app.feature.settings.LetterScale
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
    val passage by produceState(empty, text, session.dataGeneration) {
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
    title.ifBlank { if (index == 0) strings.text("Beginning") else strings.text("Chapter {0}", index + 1) }

/** Everything there is to set while reading, and how far the book is read (TXT-134). */
@Composable
internal fun ReaderMenu(session: AppSession, library: BookLibrary, reader: BookReader, wide: Boolean, onVoices: () -> Unit, onDismiss: () -> Unit) {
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
                    if (reader.titles.size > 1) Hint(strings.text("Chapter {0} of {1}", chapter.index + 1, reader.titles.size), Modifier.weight(1f))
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
                PronunciationLevel(session)
                LaunchedEffect(chapter, settings.pronunciationAbove, settings.showPronunciation) { reader.countWords() }
                val counted = reader.wordCount
                Unfolding(counted.takeIf { settings.showPronunciation }) { Hint(strings.text("Shown for {0} of {1} words in this chapter", it.first, it.second)) }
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

/** The two pronunciation settings (SET-017, SET-030): the same in Settings and in the reader. */
@Composable
internal fun PronunciationLevel(session: AppSession, description: String? = null) {
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingToggle(strings.text(if (description == null) "Show pronunciation" else "Show pronunciation above sentences"), settings.showPronunciation, description) { on ->
            session.updateSettings { it.copy(showPronunciation = on) }
        }
        if (settings.showPronunciation) {
            Hint(strings.text("Only for words above HSK level"))
            // Words above 7–9 are the ones outside HSK.
            SegmentedPillRow(
                listOf(strings.text("All"), "1", "2", "3", "4", "5", "6", "7–9"), settings.pronunciationAbove.coerceIn(0, 7),
                { level -> session.updateSettings { it.copy(pronunciationAbove = level) } }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp,
            )
        }
    }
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

@Composable
internal fun VoiceRow(label: String, voice: BookVoice, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FieldLabel(label, Modifier.weight(1f))
        Text(voice.name, style = MaterialTheme.typography.bodyLarge, color = palette.muted)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.muted)
    }
}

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
        Text(strings.text("Reading aloud"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = LocalDictionaryPalette.current.fg)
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
