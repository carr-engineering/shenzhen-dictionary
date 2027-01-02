package com.szdict.app.feature.pronunciation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import com.szdict.recognition.pronunciation.Syllables
import kotlinx.coroutines.launch

@Composable
internal fun rememberPronunciationData(): PronunciationData? {
    var data by remember { mutableStateOf(PronunciationData.loaded) }
    LaunchedEffect(Unit) { if (data == null) data = PronunciationData.load() }
    return data
}

/** A common word to say [syllable] in, or the syllable alone to listen to where there is none (VOICE-103), and the place of the syllable in it. */
internal class SoundWord(val text: PracticeText, val meaning: String?, val index: Int)

internal fun PronunciationData.soundWord(syllable: String, script: Script): SoundWord {
    val word = words(syllable).firstOrNull() ?: return SoundWord(PracticeText(marked(syllable), listOf(SpokenPiece(characters[syllable]?.firstOrNull()?.text(script) ?: marked(syllable), listOf(syllable)))), null, 0)
    return SoundWord(practiceText(word.text(script), word.pinyin), word.meaning, word.index)
}

/**
 * VOICE-112: the open sound in a common word: the mouth, its tones to choose from, and the rest of [SayBody]; below it how to say each
 * part. It is one page that scrolls, with the microphone always in view. [head] is what drags the panel it may stand in, [handle] lies
 * on top of it.
 */
@Composable
internal fun SoundPane(
    session: AppSession, data: PronunciationData, where: Long, syllable: String, onPick: (String) -> Unit, picture: Dp,
    modifier: Modifier = Modifier, head: Modifier = Modifier, handle: (@Composable () -> Unit)? = null,
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    val script = settings.script(DictMode.MANDARIN)
    val word = remember(data, syllable, script) { data.soundWord(syllable, script) }
    val say = rememberSaying(session, data, where, word.text, listen = word.meaning == null, start = word.index)
    Column(modifier) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val room = maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                SayBody(say, picture, 106.dp, palette.panel, meaning = word.meaning ?: strings.text("No common word has this syllable. Listen and say it along."), top = if (handle != null) 22.dp else 12.dp, room = room, choice = 46.dp) {
                    ToneRow(data, syllable, onPick)
                }
                About(session, data, syllable)
            }
            if (handle != null) Box(head) { handle() }
        }
        SayDock(say, Modifier.navigationBarsPadding().align(Alignment.CenterHorizontally))
    }
}

/** The same over the whole window, for a phone held sideways (VOICE-122). */
@Composable
internal fun SoundStage(session: AppSession, data: PronunciationData, where: Long, syllable: String, onPick: (String) -> Unit, onClose: () -> Unit) {
    val settings by session.settings.collectAsState()
    val script = settings.script(DictMode.MANDARIN)
    val word = remember(data, syllable, script) { data.soundWord(syllable, script) }
    SayStage(
        rememberSaying(session, data, where, word.text, listen = word.meaning == null, start = word.index),
        word.meaning ?: appStrings().text("No common word has this syllable. Listen and say it along."), onClose, above = { ToneRow(data, syllable, onPick) },
    ) { About(session, data, syllable) }
}

@Composable
private fun About(session: AppSession, data: PronunciationData, syllable: String) =
    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 20.dp), Arrangement.spacedBy(14.dp)) {
        HowTo(data, syllable)
        Characters(session, data, syllable)
    }

/** The tones of the open syllable in a plain row, the open one underlined; a tap says it. */
@Composable
private fun ToneRow(data: PronunciationData, syllable: String, onPick: (String) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val base = syllable.toneless
    val there = data.tones(base)
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).horizontalScroll(rememberScrollState()), Arrangement.Center) {
        for (tone in 1..5) {
            if (tone == 5 && 5 !in there) continue
            val exists = tone in there
            val on = tone == syllable.toneNumber
            val ink = toneInk(tone)
            val name = marked("$base$tone") + ", " + strings.toneName(tone)
            Box(
                Modifier.clickable(enabled = exists) { onPick("$base$tone") }.clearAndSetSemantics { selected = on; contentDescription = name; role = Role.Tab; if (exists) onClick(null) { onPick("$base$tone"); true } else disabled() }
                    .heightIn(min = 46.dp).padding(horizontal = if (base.length > 4) 7.dp else 13.dp),
                Alignment.Center,
            ) {
                Text(
                    marked("$base$tone"), Modifier.drawBehind { if (on) drawLine(ink, Offset(0f, size.height), Offset(size.width, size.height), 2.dp.toPx()) }.padding(bottom = 1.dp),
                    color = if (on) ink else if (exists) palette.muted else palette.muted.copy(alpha = .4f), fontSize = (if (base.length > 4) 20 else 24).sp, lineHeight = 30.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** One or two common characters with this syllable and tone; a tap opens the sheet of the dictionary, as for a character of a text. */
@Composable
private fun Characters(session: AppSession, data: PronunciationData, syllable: String, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val script = settings.script(DictMode.MANDARIN)
    val scope = rememberCoroutineScope()
    Column(modifier) {
        for (c in data.characters[syllable].orEmpty()) {
            val text = c.text(script)
            Row(
                Modifier.clickable {
                    scope.launch {
                        val passage = session.dictionary(DictMode.MANDARIN).analyse(text)
                        session.openWordSheet(WordSheetRequest("syllable", passage, 0, DictMode.MANDARIN, nested = true))
                    }
                },
                Arrangement.spacedBy(6.dp),
            ) {
                Text(text, Modifier.alignByBaseline(), fontSize = 18.sp, lineHeight = 23.sp, maxLines = 1)
                Text(c.meaning, Modifier.alignByBaseline(), fontSize = 14.5.sp, lineHeight = 23.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The consonant and the vowel in words, with an English word that has the sound where there is one. */
@Composable
private fun HowTo(data: PronunciationData, syllable: String) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val texts = data.texts(strings.lang)
    val sounds = Syllables.split(syllable)!!
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (name in listOf(sounds.initialName, sounds.finalName)) {
            if (name.isEmpty()) continue
            Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp)) {
                Text(soundLabel(name), Modifier.width(40.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f)) {
                    texts.like[name]?.let { Text(starred(strings.text("like {0}", it)), fontSize = 16.sp, lineHeight = 22.sp) }
                    val notes = listOfNotNull(texts.how[name], texts.trap[name], texts.writtenU.takeIf { name == sounds.finalName && name.startsWith("v") && 'u' in syllable })
                    Text(notes.joinToString(if (strings.lang == com.szdict.core.api.UiLang.EN) " " else ""), fontSize = 16.sp, lineHeight = 22.sp, color = palette.muted)
                }
            }
        }
    }
}
