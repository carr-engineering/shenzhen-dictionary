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
import com.szdict.recognition.pronunciation.SoundPart
import kotlin.coroutines.CoroutineContext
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
class PracticeTake(val text: PracticeText, val result: PronunciationResult, val voice: FloatArray, val hint: PracticeRecording.Problem?) {
    /** The syllable to talk about: the worst at first; null when all were clear. */
    var picked: Int? by mutableStateOf(result.first())
        private set

    /** The part of it that was tapped; null: the worst. */
    var part: SoundPart? by mutableStateOf(null)
        private set

    fun pick(syllable: Int, part: SoundPart? = null) { picked = syllable; this.part = part }
}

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

    /** One playing of a [recording], `qi1` or `xing1_qi1`, for the drawn mouth called [mouth]. */
    class PlayingClip(val recording: String, val speed: Float, val mouth: Any?)

    /** What was played last, unless it was stopped: the mouth follows it to its end. */
    var clip: PlayingClip? by mutableStateOf(null)
        private set

    /** The mouth has followed [clip] to its end: it does not start again when the page comes back. */
    fun clipShown(clip: PlayingClip) { if (this.clip === clip) this.clip = null }

    /** Where the sound is, in ms of the recording; null while nothing sounds. */
    fun position(): Float? = services?.player?.position()

    /** Plays the recording of [syllable]. [mouth] moves with it by [plan], and gets into place first. */
    fun playSyllable(syllable: String, slow: Boolean = false, mouth: Any? = null, plan: MouthPlan? = null) {
        val path = session.clipPath(AudioClip(AudioClipKind.SYLLABLE, syllable), DictMode.MANDARIN) ?: return
        playClip(SoundKey(syllable, slow, mouth), path, syllable, if (slow) SLOW else 1f, mouth, plan)
    }

    /** [text] as a native speaker says it: its recording, or else the voice of the app. */
    fun playExample(text: PracticeText, simplified: String = text.text, mouth: Any? = null, plan: MouthPlan? = null, slow: Boolean = false) {
        val key = ExampleKey(text, slow)
        for (syllables in listOf(text.written, text.spoken.map { it.readings.first() })) {
            if (syllables.isEmpty()) continue
            val name = syllables.joinToString("_")
            val path = session.clipPath(AudioClip(if (syllables.size == 1) AudioClipKind.SYLLABLE else AudioClipKind.WORD, name), DictMode.MANDARIN) ?: continue
            return playClip(key, path, name, if (slow) SLOW else 1f, mouth, plan)
        }
        session.speak(key, simplified, DictMode.MANDARIN)
    }

    private fun playClip(key: Any, path: String, recording: String, speed: Float, mouth: Any?, plan: MouthPlan?) {
        val player = services?.player ?: return
        session.perform(key) {
            clip = PlayingClip(recording, speed, mouth)
            try {
                delay((-(plan?.from ?: 0f)).coerceAtLeast(0f).div(speed).toLong())
                player.play(PracticeSound.Clip(path), speed)
            } catch (e: CancellationException) {
                clip = null
                throw e
            }
        }
    }

    /** The learner's own voice. */
    fun playVoice(take: PracticeTake) {
        val player = services?.player ?: return
        session.perform(VoiceKey(take)) { player.play(PracticeSound.Voice(take.voice)) }
    }

    data class SoundKey(val syllable: String, val slow: Boolean, val mouth: Any?)
    data class ExampleKey(val text: PracticeText, val slow: Boolean = false)
    data class VoiceKey(val take: PracticeTake)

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
