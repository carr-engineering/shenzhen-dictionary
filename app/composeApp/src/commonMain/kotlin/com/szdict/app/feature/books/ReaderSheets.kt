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
import androidx.compose.material.icons.rounded.Close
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
import com.szdict.app.ui.kit.BookTextLook
import com.szdict.app.ui.kit.PassageText
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.fadeAtTop
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.LocalAppearanceFade
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.BOOK_SPEEDS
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
            if (passage.isCovered(offset)) session.toggleWordSheet(WordSheetRequest(reader, passage, passage.normaliseOffset(offset), passage.mode, nested = true, restoreOnBack = true))
        },
        style = MaterialTheme.typography.bodyLarge.merge(TextStyle(fontSize = 20.sp, lineHeight = if (chinese) 29.sp else 30.sp, letterSpacing = 0.sp)),
        ruby = chinese, book = look,
    )
}

/** The chapters of the book (TXT-130). */
@Composable
internal fun ContentsSheet(reader: BookReader, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val here = reader.shown?.index ?: 0
    AppSheet(onDismiss, wide, strings.text("Contents"), scrolls = false) {
        SheetTitle(strings.text("Contents"), onDismiss)
        val list = rememberLazyListState((here - 2).coerceAtLeast(0))
        LazyColumn(
            Modifier.weight(1f, fill = false).heightIn(max = 520.dp).fadeAtTop(palette.panel) { if (list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat() }.selectableGroup(),
            state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = sheetBottom(wide)),
        ) {
            items(reader.titles.size) { i ->
                val selected = i == here
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) palette.accentSoft else palette.panel)
                        .selectable(selected, role = Role.Button) { onDismiss(); if (!selected) { reader.player.pause(); reader.open(BookPlace(i)) } }
                        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(chapterName(strings, reader.titles[i], i), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = if (selected) palette.accent else palette.fg, fontWeight = if (selected) FontWeight.SemiBold else null)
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
    AppSheet(onDismiss, wide, strings.text("Reading options")) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(reader.displayTitle, book.color, rememberCover(library, book), Modifier.size(44.dp, 60.dp).clip(RoundedCornerShape(6.dp)), titled = book.untitledPicture)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(reader.displayTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, color = palette.fg)
                if (reader.displayAuthor.isNotBlank()) Text(reader.displayAuthor, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = { onDismiss(); session.openBookDetails(book.file) }, colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.fg)) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                Text(strings.text("Edit"), Modifier.padding(start = 8.dp))
            }
            WithTooltip(strings.text("Close")) { IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, strings.text("Close"), tint = palette.fg) } }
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldLabel(strings.text("Voice speed"))
                    VoiceSpeed(session) { reader.player.settingsChanged() }
                }
                VoiceDownload(session)
                val voice = reader.player.voice(book.chinese)
                if (voice != null) VoiceRow(strings.text("Voice"), voice, onVoices)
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

/** 100 is the speed the app calls normal, which is slower than the voices' own (MED-103). */
internal fun speedLabel(percent: Int): String = when {
    percent % 100 == 0 -> "${percent / 100}×"
    percent % 10 == 0 -> "${percent / 100}.${percent % 100 / 10}×"
    else -> "${percent / 100}.${(percent % 100).toString().padStart(2, '0')}×"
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

/** The voices for the book's language (MED-103): a tap chooses one and lets it be heard. */
@Composable
internal fun VoiceSheet(session: AppSession, reader: BookReader, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val chinese = reader.book.chinese
    val title = strings.text(if (chinese) "Voice for Chinese books" else "Voice for English books")
    session.settings.collectAsState().value   // the chosen voice
    DisposableEffect(Unit) { onDispose { reader.player.sampleEnds() } }
    AppSheet(onDismiss, wide, title) {
        SheetTitle(title, onDismiss)
        VoiceList(reader.player.voices(chinese), reader.player.voice(chinese)) { voice ->
            session.updateSettings { it.withVoice(voice) }
            reader.player.sample(voice)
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
private fun VoiceSpeed(session: AppSession, onChanged: () -> Unit) {
    val settings by session.settings.collectAsState()
    SegmentedPillRow(
        BOOK_SPEEDS.map(::speedLabel), BOOK_SPEEDS.indexOf(settings.bookSpeed).coerceAtLeast(0),
        { i -> session.updateSettings { it.copy(bookSpeed = BOOK_SPEEDS[i]) }; onChanged() },
        Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp,
    )
}

@Composable
private fun VoiceRow(label: String, voice: BookVoice, onClick: () -> Unit) {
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
private fun VoiceDownload(session: AppSession) {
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
        if (action != null) OutlinedButton(onClick = pack::request, colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.fg)) { Text(strings.text(action)) }
    }
}

/** Speed and voices for books in Settings (SET-031…033), where no book is open. */
@Composable
internal fun BookVoiceSettings(session: AppSession) {
    val speech = remember(session) { session.env.service<BookSpeech>(BookSpeech.KEY) } ?: return
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    val voices by speech.voices.collectAsState()
    var open by remember { mutableStateOf<Boolean?>(null) }
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
    var sample by remember { mutableStateOf<Job?>(null) }
    fun chosen(chinese: Boolean): BookVoice? {
        val list = voices.filter { it.chinese == chinese }
        return list.firstOrNull { it.id == if (chinese) settings.bookVoiceChinese else settings.bookVoiceEnglish } ?: list.firstOrNull()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(strings.text(if (voices.isEmpty() && speech.pack == null) "Voice speed for books" else "Voices that read books aloud"))
        VoiceSpeed(session) {}
        VoiceDownload(session)
        // Cantonese books are read by the system's voice, which has no choice here.
        for (chinese in listOf(true, false)) {
            if (chinese && session.mode == DictMode.CANTONESE) continue
            chosen(chinese)?.let { VoiceRow(strings.text(if (chinese) "Voice for Chinese books" else "Voice for English books"), it) { open = chinese } }
        }
    }
    open?.let { chinese ->
        val title = strings.text(if (chinese) "Voice for Chinese books" else "Voice for English books")
        val close = { open = null; sample?.cancel(); sample = null; speech.stop() }
        AppSheet(close, wide, title) {
            SheetTitle(title, close)
            VoiceList(voices.filter { it.chinese == chinese }, chosen(chinese)) { voice ->
                session.updateSettings { it.withVoice(voice) }
                sample?.cancel()
                speech.stop()
                session.stopPlayback()
                sample = session.scope.launch { speech.speak(sampleText(voice), emptyList(), voice, if (voice.chinese) "zh-CN" else "en-US", session.settings.value.bookSpeed / 100f, 0) {} }
            }
        }
    }
}
