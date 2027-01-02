package com.szdict.app.feature.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The end of an utterance for the streaming Paraformer (VOICE-025). The model weighs every moment of
 * sound and writes a character when the weights add up to one. The last character of an utterance
 * mostly stops just short of it, and silence adds nothing: without help it is lost, in more than half
 * of the sentences measured. FunASR closes an utterance by writing that remainder out; sherpa-onnx does not.
 *
 * [SOUND], a short quiet hum followed by silence, adds the missing weight. When nothing was waiting,
 * the model may hear the hum itself as an interjection: [text] leaves that out.
 */
internal object UtteranceEnd {
    /** Before [SOUND] when the speaker was cut off (`Stop`): what was said last still has to pass through the model. */
    val PAUSE = FloatArray(VOICE_SAMPLE_RATE * 7 / 10)

    val SOUND: FloatArray = run {
        val hum = VOICE_SAMPLE_RATE / 5
        val wave = FloatArray(hum) { i ->
            var sum = 0.0
            for (k in 1..19) sum += sin(2 * PI * 140 * k * i / VOICE_SAMPLE_RATE) / k * if (k * 140 < 900) 1.0 else 0.4
            (sum * (0.5 - 0.5 * cos(2 * PI * i / (hum - 1)))).toFloat()
        }
        val peak = wave.maxOf { kotlin.math.abs(it) }
        FloatArray(hum + VOICE_SAMPLE_RATE * 9 / 10) { i -> if (i < hum) wave[i] / peak * 0.07f else 0f }
    }

    private const val INTERJECTIONS = "啊嗯呃哦额"

    /** The utterance, from the text [before] and [after] the model heard [SOUND]. */
    fun text(before: String, after: String): String {
        if (!after.startsWith(before)) return after
        val added = after.substring(before.length)
        val first = added.indexOfFirst { !it.isWhitespace() }
        return when {
            first < 0 || added[first] in INTERJECTIONS -> before
            // One character was waiting; a second one is the hum.
            added[first] in '一'..'鿿' -> before + added.substring(0, first + 1)
            else -> before + added.trimEnd { it in INTERJECTIONS || it.isWhitespace() }
        }
    }
}

/**
 * Where to divide speech that goes on and on (VOICE-025): from [from] seconds on at the next short
 * pause, so that the cut does not fall into a word. The recogniser's own limit is later.
 */
internal class LongUtterance(private val from: Float = 15f, private val pause: Float = 0.2f) {
    private var seconds = 0f
    private var quiet = 0f
    private var loudest = 0f

    /** Adds what was heard and answers whether to divide here. */
    fun hear(frame: FloatArray): Boolean {
        if (frame.isEmpty()) return false
        val length = frame.size.toFloat() / VOICE_SAMPLE_RATE
        var sum = 0.0
        for (s in frame) sum += s * s
        val level = sqrt(sum / frame.size).toFloat()
        loudest = maxOf(loudest * 0.999f, level)
        seconds += length
        quiet = if (level < maxOf(loudest * 0.12f, 0.002f)) quiet + length else 0f
        return seconds >= from && quiet >= pause - 0.001f
    }

    fun reset() {
        seconds = 0f
        quiet = 0f
    }
}
