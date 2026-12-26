package com.szdict.app.ui.kit

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.SheetSentence
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode

/**
 * TXT-136: hear, translate or copy the sentence of the character the word sheet shows. One slim row at the foot
 * of the sheet; the rows of words scroll above it, so the sheet is no taller for it.
 */
@Composable
internal fun SentenceRow(session: AppSession, sentence: SheetSentence, mode: DictMode, floating: Boolean) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val playing by session.playing.collectAsState()
    HorizontalDivider(color = palette.border)
    Row(
        Modifier.fillMaxWidth()
            .padding(bottom = if (floating) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
            .height(48.dp).padding(start = 16.dp, end = 4.dp),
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
        )
    }
}
