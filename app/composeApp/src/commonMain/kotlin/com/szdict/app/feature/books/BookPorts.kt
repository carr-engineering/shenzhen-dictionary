package com.szdict.app.feature.books

import com.szdict.app.feature.voice.VoiceModelPack
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A file the user picked, dropped or sent to the app. */
class PickedFile(val name: String, val bytes: ByteArray)

/** A folder with the books and `library.json` (TXT-125). */
interface BookFolder {
    /** The folder's name for the user, or null for the space inside the app. */
    val label: String?
    /** False when the folder was deleted or the permission for it withdrawn. */
    suspend fun reachable(): Boolean
    suspend fun list(): List<String>
    suspend fun read(name: String): ByteArray?
    suspend fun write(name: String, bytes: ByteArray): Boolean
    suspend fun delete(name: String): Boolean
    /** Changes when the file does, by its size and date; null when that cannot be told. Costs far less than reading it. */
    suspend fun stamp(name: String): String? = null
}

/** What the library needs from the platform; service key [KEY]. */
interface BookPlatform {
    /** Whether the user can keep the books in a folder of their own (not on Web). */
    val hasUserFolders: Boolean
    /** Whether books are seen in the system's own file app without choosing a folder. */
    suspend fun folder(): BookFolder
    /** Space for what can be made again from the books (TXT-114); the system may clear it at any time. */
    suspend fun spare(): BookFolder? = null
    /** Asks for a folder; null when the user turned back. */
    suspend fun pickFolder(): BookFolder?
    /** Uses [folder] from now on, also after a restart; null goes back to the space inside the app. */
    suspend fun useFolder(folder: BookFolder?)
    suspend fun pickBooks(): List<PickedFile>
    suspend fun pickPicture(): ByteArray?
    /** A file this app exported (USER-011); null when the user turned back. */
    suspend fun pickData(): PickedFile? = null
    suspend fun share(name: String, bytes: ByteArray)

    companion object { const val KEY = "books" }
}

/** Files that reach the app from outside: shared, opened with it, or dropped on it. */
object BookInbox {
    val files = Channel<List<PickedFile>>(Channel.UNLIMITED)
    /** Set by the platform entry points before the reading page is on screen. */
    fun offer(list: List<PickedFile>) { if (list.isNotEmpty()) files.trySend(list) }
}

/** A voice for books. [name] is a name, never a description of the speaker. */
data class BookVoice(val id: String, val name: String, val chinese: Boolean)

internal fun sampleText(voice: BookVoice): String = if (voice.chinese) "你好，我来给你读这本书。" else "Hello, I will read this book to you."

/** What of the spoken sentence is heard now, in characters. Exact to about a word. */
data class SpokenRange(val start: Int, val end: Int)

/**
 * The silence behind a sentence (MED-109): [own] milliseconds of the voice's own time, or [fixed] milliseconds as the
 * listener's clock counts them, or as long as the sentence took ([match]). Never less than [own].
 */
data class Silence(val own: Int, val fixed: Int = 0, val match: Boolean = false) {
    /** In the voice's own time, after a sentence of [spoken] milliseconds of it, played [speed] times as fast. */
    fun own(speed: Float, spoken: Int): Int = when {
        match -> spoken + own
        else -> maxOf(own, (fixed * speed).toInt())
    }

    /** As the listener's clock counts, after a sentence that took [spoken] milliseconds. */
    fun real(speed: Float, spoken: Int): Int = (own(speed, (spoken * speed).toInt()) / speed).toInt()

    companion object { val NONE = Silence(0) }
}

/** A sentence that comes next, with the silence behind it and the voice of its language; null for the system's. */
data class SpokenPiece(val text: String, val pause: Silence, val voice: BookVoice?)

/** Reads books aloud (MED-100); service key [KEY]. */
interface BookSpeech {
    /** Voices ready for use; empty means the platform's own voice, which has no choice here. */
    val voices: StateFlow<List<BookVoice>>

    /** How the voices reach this device when they are not part of the app (ARCH-210); null where there is nothing to fetch. */
    val pack: VoiceModelPack? get() = null

    /**
     * Speaks [sentence], which may carry readings ([SpokenReadings.mark]), and returns when it was heard, false when nothing could be played. [following] is
     * prepared meanwhile and may already be on its way to the sound card, so the next call goes on without a gap. [speed] 1 is the app's normal speed: every engine
     * slows its own to it ([NEUTTS_NORMAL], [SYSTEM_NORMAL]). [pause] is the silence after the sentence; [onSilence] tells
     * when it begins and how many milliseconds it lasts.
     */
    suspend fun speak(sentence: String, following: List<SpokenPiece>, voice: BookVoice?, languageTag: String, speed: Float, pause: Silence, onSilence: (Int) -> Unit, onRange: (SpokenRange) -> Unit): Boolean

    /** Silences at once and forgets what was prepared. */
    fun stop()

    companion object {
        const val KEY = "bookSpeech"
        /** NeuTTS reads too fast for somebody who follows the characters (MED-103). */
        const val NEUTTS_NORMAL = 0.7f
        /** The voices of the system are slower to begin with. */
        const val SYSTEM_NORMAL = 0.85f
    }
}

/** The system's media controls while a book is read aloud (MED-104); service key [KEY]. */
interface NowPlaying {
    data class Info(val book: String, val title: String, val subtitle: String, val cover: androidx.compose.ui.graphics.ImageBitmap?, val color: Int, val playing: Boolean, val progress: Float)
    interface Commands { fun play(); fun pause(); fun next(); fun previous(); fun stop() }

    fun show(info: Info, commands: Commands)
    fun clear()

    /** Whether the system lets the controls be seen (MED-106). */
    val allowed: StateFlow<Boolean> get() = AlwaysAllowed

    /** Puts the system's question the first time a book is read aloud; returns at once when there is nothing to ask. */
    suspend fun ask() {}

    /** The user wants them after all: the system's question, or its settings when it does not ask any more. */
    suspend fun allow() {}

    companion object {
        const val KEY = "nowPlaying"
        private val AlwaysAllowed = MutableStateFlow(true)
    }
}
