package com.szdict.app.feature.books

import com.szdict.app.AppSession
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.app.feature.conversion.analyseChunked
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import kotlin.coroutines.cancellation.CancellationException

// What every voice that reads sentences has in common (MED-111): the voice, the speed and the pauses of the settings.

/** Voices of the app for this language, or none where the platform's own voice reads. NeuTTS knows no Cantonese. */
internal fun AppSession.voices(chinese: Boolean, mode: DictMode = this.mode): List<BookVoice> =
    if (chinese && mode == DictMode.CANTONESE) emptyList() else env.service<BookSpeech>(BookSpeech.KEY)?.voices?.value.orEmpty().filter { it.chinese == chinese }

internal fun AppSession.voice(chinese: Boolean, mode: DictMode = this.mode): BookVoice? {
    val list = voices(chinese, mode)
    val wanted = settings.value.let { if (chinese) it.bookVoiceChinese else it.bookVoiceEnglish }
    return list.firstOrNull { it.id == wanted } ?: list.firstOrNull()
}

/** The silence after a sentence, longer at the end of a paragraph, or as the user set it (MED-109). */
internal fun AppSession.silence(paragraph: Boolean): Silence {
    val s = settings.value
    return Silence(if (paragraph) PhrasePauses.PARAGRAPH else PhrasePauses.SENTENCE, s.sentencePause * 500, s.matchSentenceLength)
}

/** One line, and no sign the voice would take for a reading. Every character keeps its place. */
internal fun String.forVoice(): String = withoutPinyinMarks().replace('\n', ' ')

/** [text] of [script] for a voice that reads Simplified best; as it is where that would move its characters. */
internal suspend fun AppSession.simplifiedForVoice(text: String, script: ScriptVariant): String {
    val plain = text.forVoice()
    if (voice(true) == null) return plain
    val source = if (script in ScriptVariant.sources) script else ScriptVariant.TRADITIONAL
    val simplified = runCatching { ScriptConverters.get(env).convert(plain, source, ScriptVariant.SIMPLIFIED).text }.getOrNull()
    return simplified?.takeIf { it.length == plain.length } ?: plain
}

/**
 * Speaks [text], a sentence or a passage, and returns when it was heard (MED-020). Every sentence gets the voice of its
 * language (MED-112), unless [languageTag] says that all of it is English.
 */
internal suspend fun AppSession.readSentences(text: String, mode: DictMode, languageTag: String, pace: Float = 1f, onHeard: (Int) -> Unit = {}): Boolean {
    val english = languageTag.startsWith("en")
    val speech = env.service<BookSpeech>(BookSpeech.KEY) ?: return env.speaker.speak(text, if (english) "en-US" else languageTag)
    val traditional = languageTag == "zh-TW" || mode == DictMode.CANTONESE && settings.value.script(mode) == Script.TRADITIONAL
    val parts = if (english) sentencesOf(text, false).map { SpokenPart(it, false) } else spokenParts(text)
    // The readings of the whole text, as the screen shows them.
    val readings = if (parts.any { it.chinese } && voice(true, mode) != null) spokenReadings(text, mode) else null
    val pieces = parts.map { (r, chinese) ->
        val part = text.substring(r.first, r.last + 1)
        val last = r.last >= text.trimEnd().lastIndex
        val plain = if (chinese && traditional) simplifiedForVoice(part, ScriptVariant.TRADITIONAL) else part.forVoice()
        SpokenPiece(if (chinese) readings?.mark(plain, r.first) ?: plain else plain, if (last) Silence.NONE else silence(paragraph = text.getOrNull(r.last + 1) == '\n'), voice(chinese, mode))
    }
    var heard = false
    pieces.forEachIndexed { i, piece ->
        val following = pieces.subList(i + 1, minOf(pieces.size, i + 4))
        if (speech.speak(piece.text, following, piece.voice, if (parts[i].chinese) languageTag else "en-US", settings.value.voiceSpeed / 100f * pace, piece.pause, {}) { onHeard(parts[i].range.first + it.start) }) heard = true
        else if (!heard) return false
    }
    return heard
}

private suspend fun AppSession.spokenReadings(text: String, mode: DictMode): SpokenReadings? = try {
    SpokenReadings.of(dictionary(mode).analyseChunked(text))
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null   // The voice reads by itself.
}

/** Speaks a short sample with [voice] (MED-103). */
internal suspend fun AppSession.sample(voice: BookVoice) {
    val text = sampleText(voice)
    val spoken = if (voice.chinese) spokenReadings(text, DictMode.MANDARIN)?.mark(text, 0) ?: text else text
    env.service<BookSpeech>(BookSpeech.KEY)?.speak(spoken, emptyList(), voice, if (voice.chinese) "zh-CN" else "en-US", settings.value.voiceSpeed / 100f, Silence.NONE, {}) {}
}
