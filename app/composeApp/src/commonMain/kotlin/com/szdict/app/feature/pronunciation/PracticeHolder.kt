package com.szdict.app.feature.pronunciation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.szdict.app.AppSession
import com.szdict.app.feature.voice.MicPermissionStatus
import com.szdict.app.feature.voice.VoiceStateHolder
import com.szdict.core.api.AudioClip
import com.szdict.core.api.AudioClipKind
import com.szdict.core.api.DictMode
import com.szdict.recognition.pronunciation.PracticeRecording
import com.szdict.recognition.pronunciation.PronunciationResult
import com.szdict.recognition.pronunciation.PronunciationScorer
import kotlin.coroutines.CoroutineContext
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class PracticePhase { IDLE, RECORDING, SCORING }

/** Why there is no score; [title] and [text] are English string keys. */
enum class PracticeProblem(val title: String, val text: String) {
    NOTHING_HEARD("We didn't hear you", "Try again closer to the microphone."),
    TOO_SHORT("That was too short", "Say the whole text in one go."),
    OTHER_TEXT("That didn't sound like this text", "Say it again, close to the microphone."),
    MIC_UNAVAILABLE("The microphone is unavailable right now.", "Another app may be using it."),
    DENIED("The microphone is off for this app", "Allow it to hear how you say a word. Audio never leaves your device."),
    UNAVAILABLE("Pronunciation practice is unavailable.", ""),
}

/** One reading of [text]: what was heard and the voice itself, which lives only as long as this (VOICE-070). */
class PracticeTake(val text: PracticeText, val result: PronunciationResult, val voice: FloatArray, val hint: PracticeRecording.Problem?)

/**
 * Records and scores the learner (VOICE-100…VOICE-105); one for the whole app, because there is one microphone. A page that
 * offers practice asks with the key of its route and shows what is under that key only. Call it from the main thread.
 */
class PracticeHolder(private val session: AppSession, private val scoring: CoroutineContext = Dispatchers.Default) {
    private val services: PronunciationServices? = session.env.service(PronunciationServices.KEY)
    private val loading = Mutex()
    private var scorer: PronunciationScorer? = null
    private var job: Job? = null
    private var stopSignal: CompletableDeferred<Unit>? = null

    val available: Boolean get() = services != null

    /** The page that records, or did so last. */
    private var where: Long? by mutableStateOf(null)
    private val takes = mutableStateMapOf<Long, PracticeTake>()
    var phase: PracticePhase by mutableStateOf(PracticePhase.IDLE)
        private set
    /** How loud it is while recording, 0 to 1. */
    var level: Float by mutableFloatStateOf(0f)
        private set
    var problem: PracticeProblem? by mutableStateOf(null)
        private set
    /** The system asks no more: only its settings can allow the microphone. */
    var deniedForGood: Boolean by mutableStateOf(false)
        private set

    init {
        // Recording and playback are exclusive (VOICE-063), and nothing is recorded in the background (VOICE-062).
        session.scope.launch { session.playing.collect { if (it != null) cancel() } }
        // A recording lives as long as its page (VOICE-070).
        session.scope.launch {
            snapshotFlow { session.routes.map { it.key } + listOfNotNull(SHEET.takeIf { session.wordSheet?.practice != null }) }.collect { open -> takes.keys.toList().forEach { if (it !in open) takes.remove(it) } }
        }
        services?.let { v -> session.scope.launch { v.foreground.foreground.drop(1).collect { if (!it) cancel() } } }
    }

    fun phaseAt(where: Long): PracticePhase = if (this.where == where) phase else PracticePhase.IDLE
    /** The last reading at [where], if it was of [text]. */
    fun takeAt(where: Long, text: PracticeText): PracticeTake? = takes[where]?.takeIf { it.text == text }
    fun lastAt(where: Long): PracticeTake? = takes[where]
    fun problemAt(where: Long): PracticeProblem? = problem.takeIf { this.where == where }

    /** What a microphone outside of the sheet has asked for: the sheet records it as soon as it is there. */
    internal var recordNext: com.szdict.app.PracticeRequest? = null

    /** Starts recording [text]; while recording, a second tap ends it. */
    fun toggle(where: Long, text: PracticeText) {
        if (phaseAt(where) == PracticePhase.RECORDING) finish() else start(where, text)
    }

    fun start(where: Long, text: PracticeText) {
        val v = services ?: return
        if (text.spoken.isEmpty()) return
        cancel()
        session.interruptBook?.invoke()
        session.stopPlayback()
        this.where = where
        problem = null
        job = session.scope.launch {
            try {
                var status = v.permission.status()
                if (status != MicPermissionStatus.GRANTED) status = v.permission.request()
                deniedForGood = status == MicPermissionStatus.DENIED_PERMANENTLY
                if (status != MicPermissionStatus.GRANTED) { fail(PracticeProblem.DENIED); return@launch }
                VoiceStateHolder.of(session).pause()
                record(v, text, where)
            } finally {
                if (this@PracticeHolder.job === coroutineContext[Job]) {
                    phase = PracticePhase.IDLE
                    level = 0f
                    stopSignal = null
                }
            }
        }
    }

    /** The learner is done: score what there is. */
    fun finish() { stopSignal?.complete(Unit) }

    fun cancel() {
        job?.cancel()
        job = null
        phase = PracticePhase.IDLE
        level = 0f
    }

    /** The page is covered or gone: nobody sees that it records. */
    fun hidden(where: Long) { if (this.where == where) cancel() }

    fun openPermissionSettings() { services?.permission?.openSettings() }

    private fun fail(why: PracticeProblem) {
        where?.let { takes.remove(it) }
        problem = why
    }

    private suspend fun record(v: PronunciationServices, text: PracticeText, where: Long) = coroutineScope {
        val stop = CompletableDeferred<Unit>()
        stopSignal = stop
        val readings = text.spoken.map { it.readings }
        val recording = PracticeRecording(readings.size)
        // Loaded while the learner speaks: it takes a moment the first time.
        val ready = launch { runCatching { scorer() } }
        phase = PracticePhase.RECORDING
        val capture = launch {
            try {
                v.capture.frames().collect { frame ->
                    when (recording.add(frame)) {
                        PracticeRecording.Next.STOP -> stop.complete(Unit)
                        // A pause: over if the text was read to its end, else the learner is thinking.
                        PracticeRecording.Next.ASK -> recording.cut().let { heard -> launch { if (score(heard, readings)?.finished == true) stop.complete(Unit) } }
                        PracticeRecording.Next.GO_ON -> Unit
                    }
                    level = maxOf(recording.level, level * .8f)
                }
                stop.complete(Unit)   // the system took the microphone away
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fail(PracticeProblem.MIC_UNAVAILABLE)
                stop.complete(Unit)
            }
        }
        stop.await()
        capture.cancel()
        capture.join()
        level = 0f
        if (problem != null) return@coroutineScope
        phase = PracticePhase.SCORING
        ready.join()
        val (sound, hint) = recording.finish()
        if (sound == null) { fail(PracticeProblem.NOTHING_HEARD); return@coroutineScope }
        val result = try {
            score(sound, readings)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail(PracticeProblem.UNAVAILABLE)
            return@coroutineScope
        }
        when {
            result == null -> fail(PracticeProblem.TOO_SHORT)
            result.syllables.all { it.missing } -> fail(PracticeProblem.NOTHING_HEARD)
            result.otherText -> fail(PracticeProblem.OTHER_TEXT)
            else -> {
                takes[where] = PracticeTake(text, result, sound, hint)
                session.updateSettings { it.copy(practiceResults = PracticeProgress.decode(it.practiceResults).with(result).encode()) }
            }
        }
    }

    private suspend fun scorer(): PronunciationScorer = loading.withLock {
        scorer ?: withContext(scoring) { services!!.scorer() }.also { scorer = it }
    }

    private suspend fun score(audio: FloatArray, readings: List<List<String>>): PronunciationResult? {
        val s = scorer()
        return withContext(scoring) { s.score(audio, readings) }
    }

    // ------------------------------------------------------------------ listening

    /**
     * What is played for the timeline at [where], which moves with it: [map] tells which of its moments go with which of the sound, and
     * [position] where the sound is, in its own ms; null while nothing sounds. [voice]: a voice that only tells which character it says.
     */
    internal class PlayingClip(val where: Long, val speed: Float, val voice: Boolean, val map: (SayTrack) -> SoundMap, val position: (SayTrack) -> Float?)

    /** What was played last, unless it was stopped: the timeline follows it to its end. */
    internal var clip: PlayingClip? by mutableStateOf(null)
        private set

    /** The timeline has followed [clip] to its end: it does not start again when the page comes back. */
    internal fun clipShown(clip: PlayingClip) { if (this.clip === clip) this.clip = null }

    internal fun sounds(): Boolean = session.playing.value != null

    /** Plays the recording of [syllable], alone; [where]: shown there as syllable [index]. */
    internal fun playSyllable(syllable: String, where: Long, index: Int, timing: ClipTiming) {
        val path = session.clipPath(AudioClip(AudioClipKind.SYLLABLE, syllable), DictMode.MANDARIN) ?: return
        play(SoundKey(syllable, where, index), PracticeSound.Clip(path), 1f, where) { SoundMap.one(it, index, timing.open.toFloat(), timing.end.toFloat()) }
    }

    /**
     * [text] as a native speaker says it: its recording, or else the voice of the app. [lead]: how long the mouth of the timeline at
     * [where] needs to get into place before the sound, in ms.
     */
    internal fun playExample(text: PracticeText, simplified: String = text.text, where: Long? = null, lead: Float = 0f, slow: Boolean = false) {
        val key = ExampleKey(text, slow)
        val speed = if (slow) SLOW else 1f
        for (syllables in listOf(text.written, text.spoken.map { it.readings.first() })) {
            if (syllables.isEmpty()) continue
            val path = session.clipPath(AudioClip(if (syllables.size == 1) AudioClipKind.SYLLABLE else AudioClipKind.WORD, syllables.joinToString("_")), DictMode.MANDARIN) ?: continue
            return play(key, PracticeSound.Clip(path), speed, where, lead, SoundMap::whole)
        }
        if (session.playing.value == key) { session.stopPlayback(); return }
        val follower = VoiceFollower()
        session.speak(key, simplified, DictMode.MANDARIN, pace = speed) { follower.heard = it }
        clip = if (where == null || session.playing.value != key) null else PlayingClip(where, speed, true, SoundMap::whole, follower::position)
    }

    /** The learner's own voice: all of [take], or what was said for syllable [index]. */
    internal fun playVoice(take: PracticeTake, where: Long, index: Int? = null) {
        val said = take.result.syllables.map { s -> if (s.missing) null else s.from * 10f..s.till * 10f }
        if (index == null) return play(VoiceKey(take, null), PracticeSound.Voice(take.voice), 1f, where) { SoundMap.own(it, said) }
        val (a, b) = said[index]?.let { it.start to it.endInclusive } ?: return
        val from = ((a - 30) * 16).toInt().coerceIn(0, take.voice.size)
        val sound = take.voice.copyOfRange(from, ((b + 50) * 16).toInt().coerceIn(from, take.voice.size))
        play(VoiceKey(take, index), PracticeSound.Voice(sound), 1f, where) { SoundMap.one(it, index, a - from / 16f, b - from / 16f) }
    }

    private fun play(key: Any, sound: PracticeSound, speed: Float, where: Long?, lead: Float = 0f, map: (SayTrack) -> SoundMap) {
        val player = services?.player ?: return
        session.perform(key) {
            clip = where?.let { PlayingClip(it, speed, false, map) { player.position() } }
            try {
                delay((lead / speed).toLong())
                player.play(sound, speed)
            } catch (e: CancellationException) {
                clip = null
                throw e
            }
        }
    }

    /** Where a voice is on the clock of a track, from the characters it says it has come to. */
    private class VoiceFollower {
        var heard: Int? = null
        private var index = -1
        private var since = TimeSource.Monotonic.markNow()
        /** How many ms of the track go by in one: it learns this from the voice. */
        private var rate = .8f

        fun position(track: SayTrack): Float? {
            val i = track.syllableAt(heard ?: return null)
            if (i != index) {
                val took = since.elapsedNow().inWholeMilliseconds
                if (index in 0 until i && took > 40) rate = (rate + (track.spans[i].start - track.spans[index].start) / took) / 2
                index = i
                since = TimeSource.Monotonic.markNow()
            }
            return (track.spans[i].start + since.elapsedNow().inWholeMilliseconds * rate.coerceIn(.25f, 1.6f)).coerceAtMost(track.spans[i].endInclusive)
        }
    }

    data class SoundKey(val syllable: String, val where: Long, val index: Int)
    data class ExampleKey(val text: PracticeText, val slow: Boolean = false)
    data class VoiceKey(val take: PracticeTake, val index: Int?)

    companion object {
        const val SLOW = .5f

        /** Stands for the practice sheet where a page gives the key of its route. */
        const val SHEET = -2L
        private var current: PracticeHolder? = null

        fun of(session: AppSession): PracticeHolder = current?.takeIf { it.session === session } ?: PracticeHolder(session).also { current = it }
    }
}

/** Opens the practice sheet of a sentence, already recording; null where there is no practice for it: not Mandarin, no Hanzi, or too long to say in one go. */
internal fun AppSession.practiceOf(text: String, mode: DictMode = this.mode): (() -> Unit)? {
    if (!practiceAvailable(mode)) return null
    val hanzi = text.count { it in '\u3400'..'\u9fff' }
    return if (hanzi in 1..MOST_CHARACTERS) ({
        val request = com.szdict.app.PracticeRequest(text.trim())
        PracticeHolder.of(this).recordNext = request
        openPractice(request)
    }) else null
}

private const val MOST_CHARACTERS = 40

/** Whether to offer practice at all: this platform has it, and the dictionary is the Mandarin one (VOICE-100). */
internal fun AppSession.practiceAvailable(mode: DictMode = this.mode): Boolean = mode == DictMode.MANDARIN && PracticeHolder.of(this).available
