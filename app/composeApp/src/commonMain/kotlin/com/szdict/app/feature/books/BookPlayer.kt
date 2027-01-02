package com.szdict.app.feature.books

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.core.api.DictMode
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A text that is read aloud: an open book, or what a photo says. */
interface SpokenText {
    val chinese: Boolean
    /** Whether the Chinese voice reads [sentence]: a photo may have both languages (MED-112). */
    fun chinese(sentence: SentenceRef): Boolean = chinese
    /** The script of the text; null when it is not known. */
    val shownScript: ScriptVariant?
    /** Which text it is now: another one has other sentences. */
    val page: Any?
    fun sentences(): List<SentenceRef>
    /** The characters of [key] as the voice gets them, each in its place; null when there is no such text. */
    fun voiceText(key: TextKey): String?
    /** The pinyin the screen shows for the characters of [voiceText], for a voice that can be told (ARCH-211). */
    suspend fun readings(key: TextKey): SpokenReadings? = null
    /** The voice is at [offset] of [sentence]. */
    fun heard(sentence: SentenceRef, offset: Int, atEnd: Boolean = false) {}
    /** Goes on to the next part; false at the end. */
    suspend fun advance(): Boolean = false
    /** What the system's media controls say; null for no controls. */
    fun card(current: SentenceRef?, playing: Boolean): NowPlaying.Info? = null
}

/** A pause of [ms] milliseconds between two sentences, from the moment this was made. */
class Waiting(val ms: Int)

/**
 * Reads a text aloud (MED-100…MED-105), a sentence at a time: which sentence is heard is always known,
 * where in it the voice is only about. It goes on into the next chapter and while the app is in the background.
 */
class BookPlayer(private val session: AppSession, private val reader: SpokenText) : NowPlaying.Commands {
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
    /** The silence after [current], while it lasts. */
    var waiting by mutableStateOf<Waiting?>(null)
        private set
    /** Whether reading aloud goes on from [current] after a pause; a photo also shows the place meanwhile. */
    var marked by mutableStateOf(false)
    /** The reader chose the place by tapping a word, perhaps before anything was read aloud. */
    private var chosen = false
    /** Whether [current] is a place to go on from. */
    val hasPlace: Boolean get() = current != null && (marked || chosen)
    /** Where in [current] reading starts: the word the user tapped. */
    private var from = 0
    private var job: Job? = null
    private val turns = session.voiceTurns
    private val mine: () -> Unit = { pause() }
    private var resumeAfterSheet = false

    val available: Boolean get() = speech != null

    /** Voices for [chinese] books, or none when the platform's own voice reads them. */
    fun voices(chinese: Boolean): List<BookVoice> = session.voices(chinese)

    fun voice(chinese: Boolean): BookVoice? = session.voice(chinese)

    /** Starts at [start] unless there is a place to go on from. */
    fun start(start: SentenceRef?, at: Int = start?.start ?: 0) {
        val target = start ?: current ?: return
        if (start != null) moveTo(start, at)
        resumeAfterSheet = false
        if (speech == null) return
        if (session.env.audio.isOutputMuted()) session.showNotice("Turn up the volume to hear this")
        session.interruptBook?.takeIf { it !== mine }?.invoke()
        session.stopPlayback()
        session.interruptBook = mine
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
            // Between two sentences it goes on with the next one.
            val next = if (waiting != null) reader.sentences().let { list -> list.getOrNull(list.indexOf(it) + 1) } else null
            if (next != null) moveTo(next, next.start) else from = position.toInt().coerceIn(it.start, maxOf(it.start, it.end - 1))
            if (playing) reader.heard(next ?: it, from)
        }
        waiting = null
        playing = false
        val own = job ?: return   // without one the voice is somebody else's
        own.cancel()
        job = null
        speech?.stop()
    }

    /** The book is closed: the media controls go too. */
    override fun stop() {
        halt()
        resumeAfterSheet = false
        if (reader.card(current, false) != null) controls?.clear()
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
        sentence?.let { moveTo(it, offset); chosen = true }
        resumeAfterSheet = was
        if (was) show()
    }

    /** The word sheet went on to another word: reading goes on from there. */
    fun moved(sentence: SentenceRef?, offset: Int) { if (!playing && sentence != null) { moveTo(sentence, offset); chosen = true } }

    fun sheetClosed() { if (resumeAfterSheet) start(null) }

    /** Forgets the place: another chapter or script was opened. */
    fun reset() {
        halt()
        current = null
        marked = false
        chosen = false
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
                if (!reader.advance()) { reader.heard(sentence, sentence.start, atEnd = true); break }
                val first = reader.sentences().firstOrNull() ?: break
                moveTo(first, first.start)
            }
            speech?.stop()
            playing = false
            marked = false
            chosen = false
            show()
        } finally {
            if (!kotlin.coroutines.coroutineContext.isActive) speech?.stop()
            // The sound broke off by itself: never "playing" without a voice.
            else if (playing) { playing = false; show() }
            waiting = null
        }
    }

    private suspend fun speak(sentence: SentenceRef, list: List<SentenceRef>, index: Int): Boolean {
        val engine = speech ?: return false
        val chinese = reader.chinese(sentence)
        val offset = from.coerceIn(sentence.start, sentence.end - 1)
        val spoken = spokenText(sentence, offset) ?: return true
        val coming = coming(list, index)
        from = sentence.start
        var ranges = 0
        val speed = session.settings.value.voiceSpeed / 100f
        waiting = null
        // Some voices do not say where they are: then the place moves on at the usual pace.
        val guess = session.scope.launch {
            delay(700)
            val mark = TimeSource.Monotonic.markNow()
            val pace = pace(chinese) * speed
            while (ranges == 0) {
                position = (offset + mark.elapsedNow().inWholeMilliseconds / 1000f * pace).coerceAtMost(sentence.end - 1f)
                delay(120)
            }
        }
        val began = TimeSource.Monotonic.markNow()
        return try {
            val heard = engine.speak(spoken, coming, voice(chinese), languageTag(chinese), speed, pauseAfter(list, index), { waiting = Waiting(it) }) { r ->
                ranges++
                position = (offset + (r.start + maxOf(r.start, r.end - 1)) / 2f).coerceIn(sentence.start.toFloat(), sentence.end - 1f)
            }
            // A browser without sound says at once that it has spoken: nobody heard that.
            val length = spoken.withoutReadings().length
            heard && (length < 4 || began.elapsedNow().inWholeMilliseconds > length * 25L)
        } finally {
            guess.cancel()
        }
    }

    /** A learner gets time to follow: more after a paragraph than after a sentence. */
    private fun pauseAfter(list: List<SentenceRef>, i: Int): Silence =
        session.silence(paragraph = list.getOrNull(i + 1)?.key != list.getOrNull(i)?.key)

    private var preparedFor: Any? = null
    private val prepared = HashMap<SentenceRef, String?>()

    /** The sentences behind [index], about [AHEAD] seconds of them: however short they are, the voice stays ahead. */
    private suspend fun coming(list: List<SentenceRef>, index: Int): List<SpokenPiece> {
        if (preparedFor !== reader.page || prepared.size > 200) { prepared.clear(); preparedFor = reader.page }
        val out = ArrayList<SpokenPiece>()
        var seconds = 0f
        for (i in index + 1..list.lastIndex) {
            if (out.size >= 2 && seconds >= AHEAD || out.size >= 12) break
            val s = list[i]
            val text = prepared.getOrPut(s) { spokenText(s, s.start) } ?: continue
            val chinese = reader.chinese(s)
            out += SpokenPiece(text, pauseAfter(list, i), voice(chinese))
            seconds += text.withoutReadings().length / pace(chinese)
        }
        return out
    }

    /** Characters a second at normal speed, about. */
    private fun pace(chinese: Boolean) = if (chinese) 3.6f else 12f

    /** What the voice gets from [start] on: the same characters, without the numbers of notes, in Simplified where that changes no length,
     *  and the readings of the screen in braces where the voice takes them. */
    private suspend fun spokenText(sentence: SentenceRef, start: Int): String? {
        val part = reader.voiceText(sentence.key)?.substring(start, sentence.end) ?: return null
        if (part.isBlank()) return null
        val script = reader.shownScript
        val chinese = reader.chinese(sentence)
        val plain = if (!chinese || script == null || script.isSimplified) part.forVoice() else session.simplifiedForVoice(part, script)
        // The system's voice reads by itself.
        return if (!chinese || voice(true) == null) plain else reader.readings(sentence.key)?.mark(plain, start) ?: plain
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
            session.sample(voice)
        }
    }

    /** The list of voices was closed: its sample ends, a book that is read goes on. */
    fun sampleEnds() { if (!playing) { job?.cancel(); job = null; speech?.stop() } }

    /** Brings the media controls up to date. */
    private fun show() {
        val controls = controls ?: return
        controls.show(reader.card(current, playing) ?: return, this)
    }

    private companion object {
        const val AHEAD = 42f
    }
}
