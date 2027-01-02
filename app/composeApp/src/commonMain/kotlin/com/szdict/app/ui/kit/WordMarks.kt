package com.szdict.app.ui.kit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.books.isWideWindow
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.user.Marked
import com.szdict.app.user.Saving
import com.szdict.app.user.takes
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Script
import com.szdict.core.user.KnownBy
import com.szdict.core.user.SENTENCES_LIST
import com.szdict.core.user.SavedList
import com.szdict.core.user.WORDS_LIST

/** The tick and the star of a word card (KNOW-002, LIST-002): one place for both, wherever a card is shown. */
@Composable
internal fun CardMarks(card: EntryCard, modifier: Modifier = Modifier, size: Int = 44) {
    val session = LocalSession.current
    if (!session.desk.keepsLearning) return
    Row(modifier) {
        KnownTick(session, card.marked(), size)
        SaveStar(session, card.saving(), size)
    }
}

internal fun EntryCard.marked() = Marked(dictionaryMode, memberIds.ifEmpty { listOf(id) }, wordIds.ifEmpty { listOf(id) }, hskLevels.minOrNull(), headword)
internal fun EntryCard.saving() = Saving(dictionaryMode, headword, entries = memberIds.ifEmpty { listOf(id) })

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun KnownTick(session: AppSession, word: Marked, size: Int = 44) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val known = session.desk.knowledge(word.mode).verdict(word.words, word.level).known
    val label = strings.text(if (known) "Known" else "Mark as known")
    WithTooltip(label, longPress = true) {
        Box(
            Modifier.size(size.dp).clip(CircleShape)
                .combinedClickable(
                    role = Role.Checkbox, onLongClickLabel = strings.text("Why"), onLongClick = { session.desk.lists.explaining = word },
                    onClick = { session.desk.lists.toggleKnown(word) },
                )
                .semantics { contentDescription = label; stateDescription = strings.text(if (known) "On" else "Off") },
            Alignment.Center,
        ) { Tick(known, 24) }
    }
}

/** A ring that fills with the accent when it is [on]. [emptyWhenOff]: in a choice, where a pale tick would look chosen. */
@Composable
internal fun Tick(on: Boolean, size: Int, modifier: Modifier = Modifier, emptyWhenOff: Boolean = false) {
    val palette = LocalDictionaryPalette.current
    Box(
        modifier.size(size.dp).background(if (on) palette.accent else Color.Transparent, CircleShape).border(1.5.dp, if (on) palette.accent else palette.muted, CircleShape),
        Alignment.Center,
    ) { if (on || !emptyWhenOff) Icon(Icons.Rounded.Check, null, Modifier.size((size * 0.62f).dp), tint = if (on) palette.onAccent else palette.muted) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SaveStar(session: AppSession, what: Saving, size: Int = 44) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val saved = session.desk.lists.listsWith(what).isNotEmpty()
    val label = strings.text(if (saved) "Saved" else if (what.sentence != null) "Save sentence" else "Save word")
    WithTooltip(label, longPress = true) {
        Box(
            Modifier.size(size.dp).clip(CircleShape)
                .combinedClickable(
                    role = Role.Checkbox, onLongClickLabel = strings.text("Choose a list"), onLongClick = { session.desk.lists.choosing = what },
                    onClick = { session.desk.lists.toggleSaved(what) { listName(it, strings) } },
                )
                .semantics { contentDescription = label; stateDescription = strings.text(if (saved) "On" else "Off") },
            Alignment.Center,
        ) { Icon(if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, Modifier.size(27.dp), tint = if (saved) palette.accent else palette.muted) }
    }
}

/** The two lists everybody has are named in the language of the app until the user names them. */
internal fun listName(list: SavedList, strings: AppStrings): String = list.name.ifBlank {
    when (list.id) {
        WORDS_LIST -> strings.text("My words")
        SENTENCES_LIST -> strings.text("My sentences")
        else -> strings.text("List")
    }
}

/** The sheets of the tick and the star, over whatever page they were asked for on. */
@Composable
internal fun WordMarkSheets(session: AppSession) {
    val lists = session.desk.lists
    lists.choosing?.let { what -> ListChoiceSheet(session, what) { lists.choosing = null } }
    lists.explaining?.let { word -> KnownSheet(session, word) { lists.explaining = null } }
}

/** LIST-002: which lists it is in; every row turns one on or off at once. */
@Composable
private fun ListChoiceSheet(session: AppSession, what: Saving, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val desk = session.desk.lists
    AppSheet(onDismiss, isWideWindow(), strings.text("Save to")) { close ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            SheetTitle(strings.text("Save to"), what.sentence ?: what.name)
            val sentence = what.sentence != null
            val within = desk.listsWith(what)
            val standard = desk.standard(sentence)
            for (list in desk.all) if (list.takes(sentence)) {
                val on = list.id in within
                ListRow(listName(list, strings), if (list.id == standard?.id) strings.text("The star saves here") else null, on, Role.Checkbox) { desk.put(what, list.id, it) }
            }
            // "Done" makes the list whose name was typed, as "Create" does.
            var typed by remember { mutableStateOf("") }
            fun make(name: String) { typed = ""; desk.put(what, desk.create(name).id, true) }
            NewListRow({ typed = it }, ::make)
            Button({ typed.trim().takeIf { it.isNotEmpty() }?.let(::make); close { } }, Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(palette.accent, palette.onAccent)) { Text(strings.text("Done")) }
        }
    }
}

@Composable
internal fun ListRow(name: String, note: String?, on: Boolean, role: Role, onChange: (Boolean) -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column {
        Row(Modifier.fillMaxWidth().toggleable(on, role = role, onValueChange = onChange).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = palette.muted)
            }
            Tick(on, 24, emptyWhenOff = true)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
    }
}

/** "New list", which turns into the field for its name. */
@Composable
internal fun NewListRow(onText: (String) -> Unit = {}, onCreate: (String) -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var naming by remember { mutableStateOf(false) }
    if (!naming) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { naming = true }.heightIn(min = 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.Add, null, tint = palette.accent)
            Text(strings.text("New list"), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = palette.accent)
        }
    } else NameField("", strings.text("Create"), onText) { name -> if (name != null) onCreate(name); naming = false }
}

/** A name to type; [onDone] gets null when nothing was typed. */
@Composable
internal fun NameField(name: String, action: String, onText: (String) -> Unit = {}, onDone: (String?) -> Unit) {
    val palette = LocalDictionaryPalette.current
    var text by remember { mutableStateOf(name) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun done() = onDone(text.trim().takeIf { it.isNotEmpty() })
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        OutlinedTextField(
            text, { text = it.take(60); onText(text) }, Modifier.weight(1f).focusRequester(focus), singleLine = true, placeholder = { Text(appStrings().text("Name of the list")) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { done() },
        )
        TextButton(::done) { Text(action, color = palette.accent, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
internal fun SheetTitle(title: String, note: String? = null) {
    val palette = LocalDictionaryPalette.current
    Column(Modifier.padding(top = 8.dp, bottom = 8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg)
        if (note != null) Text(note, style = MaterialTheme.typography.bodyLarge, color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** KNOW-003: why a word counts as known or not, and the way back to what the app works out itself. */
@Composable
private fun KnownSheet(session: AppSession, word: Marked, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val desk = session.desk
    val knowledge = desk.knowledge(word.mode)
    val verdict = knowledge.verdict(word.words, word.level)
    val settings = session.settings.value
    AppSheet(onDismiss, isWideWindow(), word.name) { close ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetTitle(word.name)
            val points = word.words.minOfOrNull(knowledge::points) ?: 0
            val why = when (verdict.by) {
                KnownBy.MARK -> strings.text(if (verdict.known) "You marked it as known." else "You marked it as not known.")
                KnownBy.FLASHCARDS -> strings.text(if (verdict.known) "Known from your flashcards." else "Your last flashcard answer was wrong.")
                KnownBy.LEVEL -> strings.text("Known from {0}, your level in Settings.", hskLevelLabel(word.level ?: 1))
                KnownBy.READING -> strings.text("Known from reading: you read it in {0} chapters.", "$points")
                null -> if (points > 0 && settings.pointsToKnow > points) readingProgress(points, settings.pointsToKnow, strings) else strings.text("Not known yet.")
            }
            Text(why, style = MaterialTheme.typography.bodyLarge, color = palette.fg)
            // KNOW-005: several words are written alike, and one of them is still missing.
            val missing = word.words.filter { !knowledge.knows(it, word.level) }
            if (word.words.size > 1 && missing.isNotEmpty() && missing.size < word.words.size) {
                var names by remember(missing) { mutableStateOf<List<String>>(emptyList()) }
                LaunchedEffect(missing) {
                    names = runCatching { session.dictionary(word.mode).entryCards(missing, Script.TRADITIONAL).map { "${it.headword} ${it.definitions.firstOrNull().orEmpty()}" } }.getOrDefault(emptyList())
                }
                Text(strings.text("Words written the same way that you do not know yet:"), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                for (name in names) Text(name, style = MaterialTheme.typography.bodyLarge, color = palette.fg)
            }
            Button(
                { close { desk.lists.toggleKnown(word) } }, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(palette.accent, palette.onAccent),
            ) { Text(strings.text(if (verdict.known) "Mark as not known" else "Mark as known")) }
            if (word.entries.any { knowledge.mark(it) != null }) androidx.compose.material3.OutlinedButton(
                { close { desk.lists.forgetMark(word) } }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.fg), border = BorderStroke(1.dp, palette.border),
            ) { Text(strings.text("Let the app decide")) }
        }
    }
}

/** "Read 4 times, 6 to go" */
internal fun readingProgress(points: Int, enough: Int, strings: AppStrings): String =
    if (enough > points) strings.text(if (points == 1) "Read once, {1} to go" else "Read {0} times, {1} to go", "$points", "${enough - points}")
    else strings.text(if (points == 1) "Read once" else "Read {0} times", "$points")

/** The star for a sentence (LIST-003), where sentences can be heard and copied. */
internal fun sentenceToSave(text: String, mode: DictMode, source: String = ""): Saving? =
    text.trim().takeIf { it.isNotEmpty() && it.length <= LongestSentence }?.let { Saving(mode, it, sentence = it, source = source) }

private const val LongestSentence = 300
