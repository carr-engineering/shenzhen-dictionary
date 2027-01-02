package com.szdict.app.feature.pronunciation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Script

/** What to say on the page of a word; [meaning] only of another word than the one of the page. */
internal class WordToSay(val text: PracticeText, val meaning: String?)

/** The word to say on the page of [card], or null: a character alone is said in a common word that has it (VOICE-103). */
internal fun PronunciationData.wordToSay(card: EntryCard, script: Script): WordToSay? {
    val pinyin = card.reading.syllables.mapIndexed { i, s -> s.lowercase().replace("u:", "v").replace('ü', 'v') + card.reading.tones.getOrElse(i) { 0 } }
    if (!card.toneColourable || pinyin.size > 8) return null
    if (pinyin.size == 1) {
        val word = words(pinyin.first()).firstOrNull { it.text(script).getOrNull(it.index)?.toString() == card.headword } ?: return null
        return WordToSay(practiceText(word.text(script), word.pinyin), word.meaning)
    }
    return practiceText(card.headword, pinyin).takeIf { it.spoken.size == it.pieces.size }?.let { WordToSay(it, null) }
}

/** VOICE-120: say the word of this page. It opens where it is: no other page, and the definitions stay in place. */
@Composable
internal fun SayItCard(session: AppSession, where: Long, card: EntryCard, script: Script, modifier: Modifier = Modifier) {
    val data = rememberPronunciationData() ?: return
    val word = remember(card, script) { data.wordToSay(card, script) } ?: return
    val say = rememberSaying(session, data, where, word.text)
    PracticeCard(modifier) {
        Column {
            SayPicture(say, 158.dp)
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp), Arrangement.spacedBy(6.dp)) {
                if (word.meaning != null || say.take != null || say.problem != null) SayTalk(say, 24.dp) { word.meaning?.let { InAWord(it) } }
                SayRibbon(say)
            }
            SayDock(say)
        }
    }
}

/** Over a word that has the sound of the page: what it means. */
@Composable
internal fun InAWord(meaning: String) {
    val palette = LocalDictionaryPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(appStrings().text("Say it in a word"), Modifier.alignByBaseline(), fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
        Text(meaning, Modifier.weight(1f).alignByBaseline(), fontSize = 16.sp, lineHeight = 24.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
