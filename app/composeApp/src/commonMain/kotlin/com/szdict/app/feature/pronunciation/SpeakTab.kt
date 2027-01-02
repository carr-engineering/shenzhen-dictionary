package com.szdict.app.feature.pronunciation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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

/** VOICE-120: the tab of the word page to say its word in; the microphone stands at the foot of the page: [SayDock]. */
@Composable
internal fun SpeakTab(say: Saying, meaning: String?, low: Boolean, room: Dp, modifier: Modifier = Modifier) =
    SayBody(say, if (low) 190.dp else 228.dp, if (low) 80.dp else 128.dp, LocalDictionaryPalette.current.bg, modifier, meaning, low, room = room)
