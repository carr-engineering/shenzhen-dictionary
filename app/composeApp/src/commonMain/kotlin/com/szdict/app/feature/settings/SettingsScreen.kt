package com.szdict.app.feature.settings

import com.szdict.app.benchmark.ProbeScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import com.szdict.app.ui.kit.focusReturnsHere
import com.szdict.app.ui.kit.bleedHorizontally
import com.szdict.app.ui.kit.WithTooltip
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.AppPlatform
import com.szdict.app.AppSession
import com.szdict.app.feature.books.BookSpeech
import com.szdict.app.feature.books.ReadAloudSettings
import com.szdict.app.feature.voice.DownloadedModelsSection
import com.szdict.app.feature.voice.voiceModels
import com.szdict.app.feature.books.BoundariesToggle
import com.szdict.app.feature.books.PronunciationSettings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.theme.LocalAppearanceFade
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import com.szdict.core.api.Settings
import com.szdict.core.api.StrokeSpeed
import com.szdict.core.api.ThemeMode
import com.szdict.core.api.UiLanguageSetting

/** Whether this platform can save captured photos to a gallery (SET-084: absent on Web). */
internal const val SETTINGS_SERVICE_NO_GALLERY = "settings.noGallery"

/**
 * Settings (SET-001…005): a pushed route over Search. Every control applies and persists at once
 * (SET-003); there is no Save button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(session: AppSession, onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val mode = settings.dictionaryMode
    // GLB-069: a new theme or language fades in; the tapped option changes with the rest of the screen.
    val fade = LocalAppearanceFade.current
    val updateSoftly: ((Settings) -> Settings) -> Unit = { transform ->
        if (transform(settings) != settings) {
            if (fade == null) session.updateSettings(transform = transform) else fade.change { session.updateSettings(transform = transform) }
        }
    }
    var showLicences by rememberSaveable { mutableStateOf(false) }
    val datasetVersion by produceState<String?>(null, mode, session.dataGeneration) {
        value = runCatching { session.dictionary(mode).info().datasetVersion }.getOrNull()
    }
    val bottomInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    val gallery = session.env.services[SETTINGS_SERVICE_NO_GALLERY] != true
    val widgetShelf = session.env.services[SETTINGS_SERVICE_WIDGETS] as? WidgetShelf
    val widgetModel = widgetShelf?.let { rememberWidgetCardModel(it, mode) }

    val example by rememberPreviewPassage(session, mode, settings.script)
    val readsAloud = remember(session) { session.env.service<BookSpeech>(BookSpeech.KEY) != null }
    val dictionaries = remember(session) { session.env.service<DictionaryDownloads>(DictionaryDownloads.KEY) }
    val hasVoiceModels = remember(session) { session.voiceModels().isNotEmpty() }

    RouteScaffold(strings.text("Settings"), onBack, modifier) { side ->
        val list = rememberLazyListState()
        ProbeScroll("settings", list)
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = side, end = side, top = 20.dp, bottom = 20.dp + bottomInset),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            if (widgetModel != null) {
                item("widgets") { WidgetCard(widgetModel, settings, ios = session.env.appPlatform == AppPlatform.IOS) }
            }
            section("language", strings.text("Language")) {
                SettingBlock(strings.text("Dictionary")) {
                    SegmentedPillRow(
                        modifier = Modifier.fillMaxWidth(),
                        equalWidth = true,
                        minHeight = 48.dp,
                        options = listOf("中文 Mandarin", "粵語 Cantonese"),
                        selectedIndex = if (mode == DictMode.MANDARIN) 0 else 1,
                        onSelect = { index ->
                            val target = if (index == 0) DictMode.MANDARIN else DictMode.CANTONESE
                            session.updateSettings { it.withDictionaryModePreference(target) }
                        },
                    )
                }
                // SET-011: the script is stored per dictionary mode; this control edits the active mode's.
                SettingBlock(strings.text("Default script")) {
                    SegmentedPillRow(
                        modifier = Modifier.fillMaxWidth(),
                        equalWidth = true,
                        minHeight = 48.dp,
                        options = listOf("简体 Simplified", "繁體 Traditional"),
                        selectedIndex = if (settings.script == Script.SIMPLIFIED) 0 else 1,
                        onSelect = { index ->
                            val target = if (index == 0) Script.SIMPLIFIED else Script.TRADITIONAL
                            session.updateSettings { it.withScript(it.dictionaryMode, target) }
                        },
                    )
                }
                SettingBlock(strings.text("App language")) {
                    // SET-018: each language is named in itself, whatever the current UI language.
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Chips size to their label and wrap onto another row where they do not fit, so no name is clipped.
                        UiLanguageSetting.entries.forEach { option ->
                            ChoiceChip(
                                label = uiLanguageLabel(option, strings.text("System")),
                                selected = settings.uiLanguage == option,
                                onClick = { updateSoftly { it.copy(uiLanguage = option) } },
                            )
                        }
                    }
                }
            }
            section("appearance", strings.text("Appearance")) {
                SettingBlock(strings.text("Theme")) {
                    val order = listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM)
                    SegmentedPillRow(
                        modifier = Modifier.fillMaxWidth(),
                        equalWidth = true,
                        minHeight = 48.dp,
                        options = listOf(strings.text("Light"), strings.text("Dark"), strings.text("Auto")),
                        selectedIndex = order.indexOf(settings.themeMode),
                        onSelect = { index -> updateSoftly { it.copy(themeMode = order[index]) } },
                    )
                }
                SettingBlock(strings.text("Text size")) {
                    TextSizeRow(settings.textSize) { size -> updateSoftly { it.copy(textSize = size) } }
                }
            }
            // SET-025: how characters look, under a live preview of the controls.
            section("characters", strings.text("Characters and tones")) {
                StrokePreviewCard(settings)
                SettingToggle(
                    strings.text("Tone coloring"), settings.toneColors,
                    description = strings.text("Readings and characters colored by tone, everywhere in the app"),
                ) { on -> session.updateSettings { it.copy(toneColors = on) } }
                SettingBlock(strings.text("Stroke order speed")) {
                    val speeds = StrokeSpeed.entries
                    SegmentedPillRow(
                        modifier = Modifier.fillMaxWidth(),
                        equalWidth = true,
                        minHeight = 48.dp,
                        options = listOf(strings.text("Slow"), strings.text("Normal"), strings.text("Fast")),
                        selectedIndex = speeds.indexOf(settings.strokeSpeed),
                        onSelect = { index -> session.updateSettings { it.copy(strokeSpeed = speeds[index]) } },
                    )
                }
            }
            section("known", strings.text("Words you know")) { KnownWordsSettings(session) }
            section("history", strings.text("Search history")) { com.szdict.app.feature.history.KeepHistoryToggle(session); DeleteHistoryRow(session) }
            section("texts", strings.text("Sentences and texts")) {
                example?.let { SentencePreviewCard(session, it, mode) }
                // SET-017: the same key as the inline toggle buttons; it is about passages only.
                PronunciationSettings(
                    session, settings.passages,
                    onShow = { on -> session.updateSettings { it.copy(showPronunciation = on) } },
                    onUnknown = { on -> session.updateSettings { it.copy(onlyUnknown = on) } },
                    onCharacters = { on -> session.updateSettings { it.copy(byCharacters = on) } },
                    description = strings.text("Readings above the characters of sentences and passages: Search, OCR text, Reading, books and Subtitles. Word cards and entries always show theirs."),
                )
                BoundariesToggle(settings.showBoundaries) { on -> session.updateSettings { it.copy(showBoundaries = on) } }
            }
            if (readsAloud) section("read-aloud", strings.text("Reading aloud")) { ReadAloudSettings(session) }
            val voice = session.env.voiceAvailable
            if (gallery || voice) section("input", strings.text(if (gallery && voice) "Camera and subtitles" else if (gallery) "Camera" else "Subtitles")) {
                if (gallery) SettingToggle(strings.text("Save photos to gallery"), settings.cameraAutoSave) { on ->
                    session.updateSettings { it.copy(cameraAutoSave = on) }
                }
                if (voice) SettingToggle(strings.text("Start listening when Subtitles opens"), settings.voiceAutoStart) { on ->
                    session.updateSettings { it.copy(voiceAutoStart = on) }
                }
            }
            if (dictionaries != null) item("dictionaries") { DictionariesSection(dictionaries) }
            if (hasVoiceModels) item("models") { DownloadedModelsSection(session) }
            if (session.desk.keepsLearning) section("data", strings.text("Your data")) { YourDataSettings(session) }
            section("about", strings.text("About & Attribution")) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.text("Version {0}", session.env.appVersion.ifBlank { "—" }),
                        style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                    Text(strings.text("Dataset {0}", datasetVersion?.ifBlank { null } ?: "—"),
                        style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                    FeedbackNote(session)
                    Text(strings.text(AttributionIntro), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                }
                Column {
                    LinkRow(strings.text("Open-source library licenses"), Modifier.focusReturnsHere(showLicences)) { showLicences = true }
                    LinkRow(strings.text("Data sources"), onClick = session::openAttribution)
                    LinkRow(strings.text("Privacy policy"), onClick = session::openPrivacy)
                }
                if (showLicences) {
                    val platform = session.env.appPlatform
                    LibraryLicencesDialog(remember(platform) { LibraryCredits.filter { platform in it.platforms } }, onDismiss = { showLicences = false }, onOpen = session.env.links::open)
                }
            }
        }
    }
}

/** SET-047: the HSK level, which marks whole levels as known, and how often a word is read before it counts as known (KNOW-010). */
@Composable
private fun KnownWordsSettings(session: AppSession) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    SettingBlock(strings.text("Your HSK level")) {
        SegmentedPillRow(
            listOf(strings.text("None"), "1", "2", "3", "4", "5", "6", "7–9"), settings.hskLevel.coerceIn(0, 7),
            { level -> session.updateSettings { it.copy(hskLevel = level) } }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp,
        )
        Text(
            strings.text(if (session.desk.keepsLearning) "Words up to this level count as known. What you marked yourself stays as you marked it." else "Words up to this level count as known."),
            style = MaterialTheme.typography.bodySmall, color = palette.muted,
        )
    }
    if (session.desk.keepsLearning) SettingBlock(strings.text("Known from reading after")) {
        val choices = com.szdict.core.user.Knowledge.ENOUGH_CHOICES
        SegmentedPillRow(
            choices.map { if (it == 0) strings.text("Never") else strings.text("{0} times", "$it") }, choices.indexOf(settings.pointsToKnow).coerceAtLeast(0),
            { i -> session.updateSettings { it.copy(pointsToKnow = choices[i]) } }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp,
        )
        Text(strings.text("A word counts once for every chapter you finish."), style = MaterialTheme.typography.bodySmall, color = palette.muted)
    }
}

/** HIST-003: "Delete all" without going to the page. */
@Composable
private fun DeleteHistoryRow(session: AppSession) {
    val history = session.desk.history
    if (history.searches.isEmpty() && history.opened.isEmpty()) return
    var asking by remember { mutableStateOf(false) }
    LinkRow(appStrings().text("Delete all")) { asking = true }
    if (asking) com.szdict.app.feature.history.DeleteHistoryDialog(
        "Delete the search history?", "Every search and every opened word is removed from this device.", "Delete", onDismiss = { asking = false },
    ) { history.clear(); asking = false }
}

private fun LazyListScope.section(key: String, title: String, content: @Composable ColumnScope.() -> Unit) = item(key) { SettingsSection(title, content = content) }

/** A part of Settings (SET-002): its title, and everything that belongs to it on one card. */
@Composable
internal fun SettingsSection(title: String, note: String? = null, padded: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
            Column(if (padded) Modifier.padding(16.dp) else Modifier, verticalArrangement = if (padded) Arrangement.spacedBy(16.dp) else Arrangement.Top, content = content)
        }
    }
}

/** Option labels of the App language selector (GLB-102): only `System` is translated. */
internal fun uiLanguageLabel(option: UiLanguageSetting, system: String): String = when (option) {
    UiLanguageSetting.SYSTEM -> system
    UiLanguageSetting.EN -> "English"
    UiLanguageSetting.ZH_HANS -> "简体中文"
    UiLanguageSetting.ZH_HANT -> "繁體中文"
}

@Composable
internal fun SettingBlock(label: String, content: @Composable () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, color = palette.fg)
        content()
    }
}

/** Inner horizontal padding of the clickable rows: the ripple's rounded shape stands clear of the text. */
private val RowInset = 12.dp

@Composable
internal fun SettingToggle(label: String, checked: Boolean, description: String? = null, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalDictionaryPalette.current
    Row(
        Modifier.bleedHorizontally(RowInset).fillMaxWidth().clip(MaterialTheme.shapes.medium).heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = RowInset, vertical = if (description != null) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = palette.fg)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = palette.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.muted, uncheckedTrackColor = palette.bgSoft, uncheckedBorderColor = palette.border,
            ),
        )
    }
}

@Composable
internal fun LinkRow(label: String, modifier: Modifier = Modifier, value: String? = null, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Row(
        modifier.bleedHorizontally(RowInset).fillMaxWidth().clip(MaterialTheme.shapes.medium).heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = RowInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = palette.fg, modifier = Modifier.weight(1f))
        if (value != null) Text(value, style = MaterialTheme.typography.bodyLarge, color = palette.muted)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.muted)
    }
}

@Composable
internal fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(
            selected = selected,
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp).widthIn(min = 72.dp),
            shape = CircleShape,
            color = if (selected) palette.accent else palette.bgSoft,
            contentColor = if (selected) palette.onAccent else palette.muted,
            border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}
