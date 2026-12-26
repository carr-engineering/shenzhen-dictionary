package com.szdict.app.feature.books

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.TextStyleKind
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.core.api.DictMode
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Reads the open book aloud (MED-100…MED-105), a sentence at a time: which sentence is heard is always known,
 * where in it the voice is only about. It goes on into the next chapter and while the app is in the background.
 */
class BookPlayer(private val session: AppSession, private val reader: BookReader) : NowPlaying.Commands {
    private val speech: BookSpeech? = session.env.service(BookSpeech.KEY)
    private val controls: NowPlaying? = session.env.service(NowPlaying.KEY)

    var playing by mutableStateOf(false)
        private set
    /** The sentence being read, or the one where reading stopped; null before the first time. */
    var current by mutableStateOf<SentenceRef?>(null)
        private set
    /** The character of the text that is heard about now. */
    var position by mutableStateOf(0f)
        private set
    /** Whether the place stays marked while nothing plays: after a pause, until the reader goes on by eye. */
    var marked by mutableStateOf(false)
    /** Where in [current] reading starts: the word the user tapped. */
    private var from = 0
    private var job: Job? = null
    private val turns = Turns(session.scope)
    private var resumeAfterSheet = false

    val available: Boolean get() = speech != null

    /** Voices for [chinese] books, or none when the platform's own voice reads them. */
    fun voices(chinese: Boolean): List<BookVoice> =
        if (chinese && session.mode == DictMode.CANTONESE) emptyList() else speech?.voices?.value.orEmpty().filter { it.chinese == chinese }

    fun voice(chinese: Boolean): BookVoice? {
        val wanted = session.settings.value.let { if (chinese) it.bookVoiceChinese else it.bookVoiceEnglish }
        val list = voices(chinese)
        return list.firstOrNull { it.id == wanted } ?: list.firstOrNull()
    }

    /** Starts at [start] unless there is a place to go on from. */
    fun start(start: SentenceRef?, at: Int = start?.start ?: 0) {
        val target = start ?: current ?: return
        if (start != null) moveTo(start, at)
        resumeAfterSheet = false
        if (speech == null) return
        if (session.env.audio.isOutputMuted()) session.showNotice("Turn up the volume to hear this")
        session.stopPlayback()
        session.interruptBook = { pause() }
        job?.cancel()
        playing = true
        marked = true
        current = target
        job = turns.start { run() }
    }

    /** The first time somebody listens is when the question about notifications makes sense (MED-106). */
    suspend fun askForControls() { controls?.ask() }

    override fun play() { if (!playing) start(null) }

    override fun pause() {
        resumeAfterSheet = false
        if (!playing) return
        halt()
        show()
    }

    private fun halt() {
        // Goes on from the word that was heard last.
        current?.let {
            from = position.toInt().coerceIn(it.start, maxOf(it.start, it.end - 1))
            if (playing) reader.heard(it, from)
        }
        playing = false
        job?.cancel()
        job = null
        speech?.stop()
    }

    /** The book is closed: the media controls go too. */
    override fun stop() {
        halt()
        resumeAfterSheet = false
        controls?.clear()
    }

    override fun next() = step(1)
    override fun previous() = step(-1)

    private fun step(by: Int) {
        val list = reader.sentences()
        val i = list.indexOf(current)
        // Back goes to the start of this sentence first, unless it has just begun.
        val here = current
        val target = if (by < 0 && here != null && position - here.start > 8f) here else list.getOrNull(i + by) ?: return
        val was = playing
        if (was) halt()
        moveTo(target, target.start)
        if (was) start(null) else show()
    }

    /** Moves the place to the word at [offset] of [sentence] without starting. */
    fun moveTo(sentence: SentenceRef, offset: Int) {
        current = sentence
        from = offset.coerceIn(sentence.start, sentence.end - 1)
        position = from.toFloat()
    }

    /** A tapped word: reading pauses there and goes on when its sheet is closed. */
    fun tapped(sentence: SentenceRef?, offset: Int) {
        val was = playing || resumeAfterSheet
        if (playing) halt()
        sentence?.let { moveTo(it, offset) }
        resumeAfterSheet = was
        if (was) show()
    }

    fun sheetClosed() { if (resumeAfterSheet) start(null) }

    /** Forgets the place: another chapter or script was opened. */
    fun reset() {
        halt()
        current = null
        marked = false
        resumeAfterSheet = false
    }

    /** New voice or speed: the sentence starts again with it. */
    fun settingsChanged() { if (playing) { halt(); start(null) } }

    private suspend fun run() {
        try {
            var failures = 0
            while (true) {
                val sentence = current ?: break
                val list = reader.sentences()
                val i = list.indexOf(sentence)
                reader.heard(sentence, from)
                show()
                val heard = speak(sentence, list, i)
                failures = if (heard) 0 else failures + 1
                if (failures >= 2) { session.showNotice("There is no voice for this language on this device"); break }
                val next = list.getOrNull(i + 1)
                if (next != null) { moveTo(next, next.start); continue }
                if (!reader.advanceChapter()) { reader.heard(sentence, sentence.start, atEnd = true); break }
                val first = reader.sentences().firstOrNull() ?: break
                moveTo(first, first.start)
            }
            speech?.stop()
            playing = false
            marked = false
            show()
        } finally {
            if (!kotlin.coroutines.coroutineContext.isActive) speech?.stop()
            // The sound broke off by itself: never "playing" without a voice.
            else if (playing) { playing = false; show() }
        }
    }

    private suspend fun speak(sentence: SentenceRef, list: List<SentenceRef>, index: Int): Boolean {
        val engine = speech ?: return false
        val chinese = reader.book.chinese
        val settings = session.settings.value
        val offset = from.coerceIn(sentence.start, sentence.end - 1)
        val spoken = spokenText(sentence.key, offset, sentence.end) ?: return true
        val coming = coming(list, index, if (chinese) 160 else 500)
        from = sentence.start
        var ranges = 0
        val speed = settings.bookSpeed / 100f
        // Some voices do not say where they are: then the place moves on at the usual pace.
        val guess = session.scope.launch {
            delay(700)
            val mark = TimeSource.Monotonic.markNow()
            val pace = (if (chinese) 3.6f else 12f) * speed
            while (ranges == 0) {
                position = (offset + mark.elapsedNow().inWholeMilliseconds / 1000f * pace).coerceAtMost(sentence.end - 1f)
                delay(120)
            }
        }
        val began = TimeSource.Monotonic.markNow()
        return try {
            val heard = engine.speak(spoken, coming, voice(chinese), languageTag(chinese), speed, pauseAfter(list, index)) { r ->
                ranges++
                position = (offset + (r.start + maxOf(r.start, r.end - 1)) / 2f).coerceIn(sentence.start.toFloat(), sentence.end - 1f)
            }
            // A browser without sound says at once that it has spoken: nobody heard that.
            heard && (spoken.length < 4 || began.elapsedNow().inWholeMilliseconds > spoken.length * 25L)
        } finally {
            guess.cancel()
        }
    }

    /** A learner gets time to follow: more after a paragraph than after a sentence. */
    private fun pauseAfter(list: List<SentenceRef>, i: Int): Int =
        if (list.getOrNull(i + 1)?.key == list.getOrNull(i)?.key) PhrasePauses.SENTENCE else PhrasePauses.PARAGRAPH

    private var preparedFor: ShownChapter? = null
    private val prepared = HashMap<SentenceRef, String?>()

    /** The sentences behind [index], about half a minute of them ([characters]): however short they are, the voice stays ahead. */
    private suspend fun coming(list: List<SentenceRef>, index: Int, characters: Int): List<SpokenPiece> {
        if (preparedFor !== reader.shown || prepared.size > 200) { prepared.clear(); preparedFor = reader.shown }
        val out = ArrayList<SpokenPiece>()
        var length = 0
        for (i in index + 1..list.lastIndex) {
            if (out.size >= 2 && length >= characters || out.size >= 12) break
            val s = list[i]
            val text = prepared.getOrPut(s) { spokenText(s.key, s.start, s.end) } ?: continue
            out += SpokenPiece(text, pauseAfter(list, i))
            length += text.length
        }
        return out
    }

    /** What the voice gets: the same characters, without the numbers of notes, in Simplified where that changes no length. */
    private suspend fun spokenText(key: TextKey, start: Int, end: Int): String? {
        val text = reader.text(key) ?: return null
        val chars = text.text.toCharArray()
        for (s in text.spans) if (s.kind == TextStyleKind.NOTE) for (i in s.start until s.end) chars[i] = ' '
        val part = chars.concatToString(start, end).withoutPinyinMarks().replace('\n', ' ')
        if (part.isBlank()) return null
        val script = reader.shownScript
        if (!reader.book.chinese || script == null || script.isSimplified || voice(true) == null) return part
        val source = if (script in ScriptVariant.sources) script else ScriptVariant.TRADITIONAL
        val simplified = runCatching { ScriptConverters.get(session.env).convert(part, source, ScriptVariant.SIMPLIFIED).text }.getOrNull()
        return if (simplified != null && simplified.length == part.length) simplified else part
    }

    private fun languageTag(chinese: Boolean): String = when {
        !chinese -> "en-US"
        session.mode == DictMode.CANTONESE -> "zh-HK"
        reader.shownScript?.isTraditional == true -> "zh-TW"
        else -> "zh-CN"
    }

    /** Speaks a short sample with [voice] (MED-103). */
    fun sample(voice: BookVoice) {
        pause()
        job?.cancel()
        session.stopPlayback()
        job = turns.start {
            speech?.speak(sampleText(voice), emptyList(), voice, if (voice.chinese) "zh-CN" else "en-US", session.settings.value.bookSpeed / 100f, 0) {}
        }
    }

    /** The list of voices was closed: its sample ends, a book that is read goes on. */
    fun sampleEnds() { if (!playing) { job?.cancel(); job = null; speech?.stop() } }

    /** Brings the media controls up to date. */
    private fun show() {
        val controls = controls ?: return
        val book = reader.book
        val chapter = reader.shown
        val list = reader.sentences()
        val i = list.indexOf(current).coerceAtLeast(0)
        val name = reader.displayTitle
        // A short story is a book of one chapter with the same name: said once.
        val part = chapter?.title?.trim()?.takeIf { it.isNotEmpty() && it != name.trim() }
        controls.show(
            NowPlaying.Info(
                book = name,
                title = part ?: name,
                subtitle = listOf(if (part == null) "" else name, reader.displayAuthor).filter { it.isNotBlank() }.joinToString(" · "),
                cover = BookCovers.cached(BookCovers.key(book)),
                color = book.color,
                playing = playing,
                progress = if (list.isEmpty()) 0f else i.toFloat() / list.size,
            ),
            this,
        )
    }
}
