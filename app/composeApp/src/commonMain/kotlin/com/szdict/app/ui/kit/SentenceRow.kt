package com.szdict.app.ui.kit

import com.szdict.app.feature.pronunciation.practiceOf
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.books.BookLibrary
import com.szdict.app.SheetSentence
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode

/**
 * TXT-136: hear, translate or copy the sentence of the character the word sheet shows. The last item of the
 * sheet's list: it scrolls with the cards above it and takes no room of its own.
 */
@Composable
internal fun SentenceRow(session: AppSession, sentence: SheetSentence, mode: DictMode) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val playing by session.playing.collectAsState()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(strings.text("This sentence"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1)
        SentenceActionButtons(
            enabled = true,
            playing = playing == sentence,
            onPlay = { session.speak(sentence, sentence.text, mode, sentence.languageTag) },
            onTranslate = { session.env.translator.translate(sentence.text, sentence.languageTag) },
            onCopy = { session.env.clipboard.writeText(sentence.text) },
            plain = true,
            onPractise = if (sentence.languageTag == "en") null else session.practiceOf(sentence.text, mode),
            saving = if (sentence.languageTag == "en") null else sentenceToSave(sentence.text, mode, session.sentenceSource()),
        )
    }
}

/** Where a sentence on screen is from, for the list it is saved to: the title of the open book. */
private fun AppSession.sentenceSource(): String =
    (routes.lastOrNull { it is DetailRoute.Book } as? DetailRoute.Book)?.let { BookLibrary.of(this).find(it.file)?.title }.orEmpty()
