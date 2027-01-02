package com.szdict.app.feature.settings

import com.szdict.core.user.wordCount
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.history.DeleteHistoryDialog
import com.szdict.app.feature.search.localEpochDay
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppAlertDialog
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.user.DataFile
import com.szdict.app.user.isoDay
import com.szdict.core.user.UserFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "Your data" in Settings (USER-010…012): a file with everything, back from a file, and nothing left. */
@Composable
internal fun YourDataSettings(session: AppSession) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val file = remember(session) { DataFile(session) }
    var found by remember { mutableStateOf<UserFile?>(null) }
    var deleting by remember { mutableStateOf(false) }
    fun run(failed: String, act: suspend () -> Unit) {
        session.scope.launch { try { act() } catch (e: CancellationException) { throw e } catch (e: Exception) { session.showNotice(failed) } }
    }
    Text(
        strings.text("Your lists, known words, reading points, flashcards and your place in each book are kept on this device. Export them to keep a copy or to move to another device."),
        style = MaterialTheme.typography.bodyMedium, color = palette.muted,
    )
    Column {
        if (file.available) {
            LinkRow(strings.text("Export")) { run("The file could not be written") { file.export() } }
            LinkRow(strings.text("Import")) { run("This file holds no data of this app") { found = file.pick() } }
        }
        LinkRow(strings.text("Delete everything")) { deleting = true }
    }
    found?.let { f -> ImportDialog(session, f, { found = null }) { found = null; run("The file could not be read") { file.import(f); session.showNotice("Imported") } } }
    if (deleting) DeleteHistoryDialog(
        "Delete everything you made?", "Your lists, known words, reading points, flashcards and history are removed from this device. This cannot be undone.", "Delete", onDismiss = { deleting = false },
    ) { session.desk.deleteEverything(); deleting = false }
}

/** What is in the file, before any of it is added. */
@Composable
private fun ImportDialog(session: AppSession, file: UserFile, onDismiss: () -> Unit, onImport: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val data = file.data
    val lines = listOfNotNull(
        (data.items.wordCount(session.settings.value::script) + data.items.count { it.sentence != null } to "{0} saved words and sentences").takeIf { it.first > 0 },
        (data.marks.size to "{0} words marked as known or not known").takeIf { it.first > 0 },
        (data.points.size to "{0} words met while reading").takeIf { it.first > 0 },
        (data.cards.count { it.memory != null } to "{0} flashcards").takeIf { it.first > 0 },
        (file.books.size to "Your place in {0} books").takeIf { it.first > 0 },
    )
    AppAlertDialog(
        onDismiss, title = { Text(strings.text("Import the file of {0}?", isoDay(localEpochDay(file.exportedAt)))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((n, text) in lines) Text(strings.text(text, grouped(n)))
                Text(strings.text("This is added to what you have. Nothing is deleted."))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(strings.text("Cancel"), color = palette.accent) } },
        confirmButton = { TextButton(onImport) { Text(strings.text("Import"), color = palette.accent, fontWeight = FontWeight.SemiBold) } },
    )
}
