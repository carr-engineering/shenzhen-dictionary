package com.szdict.app.feature.pronunciation

import com.szdict.recognition.pronunciation.PartVerdict
import com.szdict.recognition.pronunciation.PronunciationResult
import com.szdict.recognition.pronunciation.SoundPart
import com.szdict.recognition.pronunciation.SoundState
import com.szdict.recognition.pronunciation.Sounds
import com.szdict.recognition.pronunciation.SyllableVerdict
import com.szdict.recognition.pronunciation.Syllables

/** What there is to say about one part of a syllable (VOICE-104): its consonant, its vowel or its tone. */
sealed interface Finding {
    data object Good : Finding

    /** It was not said. */
    data object NotSaid : Finding

    /** A little word that is always light was said with its full weight (VOICE-108): a tip, no mistake. */
    data object Heavy : Finding

    /** [want] was said as [heard]; both are names of [Syllables]. [heardSyllable]: all of it, where it can be written: qi with the i of zhi cannot. */
    data class Mixup(val consonant: Boolean, val want: String, val heard: String, val heardSyllable: String?) : Finding

    data class ToneOff(val want: Int, val heard: Int) : Finding
}

/** A word, where every remark is shown; in a longer text what could be better is only told when asked (VOICE-104). */
internal val PronunciationResult.short: Boolean get() = syllables.size < 5

/**
 * The syllable to talk about first: the surest mistake, else one that was not said, else with [hints] what could be better, else a
 * light word said heavily. Null when there is none.
 */
internal fun PronunciationResult.first(hints: Boolean = short): Int? {
    fun surest(state: SoundState) = syllables.indices.filter { syllables[it].state == state }.maxByOrNull { i -> syllables[i].parts.filter { it.state == state }.maxOf { it.chance } }
    return surest(SoundState.WRONG)
        ?: syllables.indexOfFirst { it.missing }.takeIf { it >= 0 }
        ?: (if (hints) surest(SoundState.BETTER) else null)
        ?: syllables.indexOfFirst { it.heavy }.takeIf { it >= 0 }
}

/** The word for the score of the whole. */
internal val PronunciationResult.grade: SoundState
    get() = points.let { if (it == null) SoundState.MISSING else if (it < 60) SoundState.WRONG else if (it < 80) SoundState.BETTER else SoundState.RIGHT }

/** The part to talk about first: the surest mistake, else the tone of a word that should be light. */
internal fun SyllableVerdict.worst(): SoundPart =
    SoundPart.entries.filter { part(it) != null }.sortedWith(
        compareByDescending<SoundPart> { part(it)!!.state }.thenByDescending { heavy && it == SoundPart.TONE }.thenByDescending { part(it)!!.chance },
    ).first()

/** The parts in the order they are said. */
internal val SyllableVerdict.said: List<SoundPart> get() = listOf(SoundPart.INITIAL, SoundPart.FINAL, SoundPart.TONE).filter { part(it) != null }

internal fun PronunciationData.finding(verdict: SyllableVerdict, kind: SoundPart = verdict.worst()): Finding {
    val part = verdict.part(kind)!!
    return when (part.state) {
        SoundState.MISSING -> Finding.NotSaid
        SoundState.RIGHT -> if (verdict.heavy && kind == SoundPart.TONE) Finding.Heavy else Finding.Good
        SoundState.BETTER, SoundState.WRONG -> if (kind == SoundPart.TONE) Finding.ToneOff(part.want + 1, part.heard + 1) else mixup(verdict, part, consonant = kind == SoundPart.INITIAL)
    }
}

private fun SyllableVerdict.want(kind: SoundPart): String = part(kind)!!.want.let {
    when (kind) {
        SoundPart.TONE -> "${it + 1}"
        SoundPart.INITIAL -> Syllables.INITIALS[it]
        SoundPart.FINAL -> Syllables.FINALS[it]
    }
}

/** A part as it is written: x, ing, or all of `yan`, which has no consonant. Nothing for a tone. */
internal fun SyllableVerdict.letters(kind: SoundPart): String = when {
    kind == SoundPart.TONE -> ""
    kind == SoundPart.FINAL && initial == null -> soundLabel(reading.toneless)
    else -> soundLabel(want(kind))
}

private fun PronunciationData.mixup(verdict: SyllableVerdict, part: PartVerdict, consonant: Boolean): Finding.Mixup {
    val names = if (consonant) Syllables.INITIALS else Syllables.FINALS
    val sounds: Sounds = Syllables.split(verdict.reading)!!
    val initial = if (consonant) names[part.heard] else sounds.initialName
    // zhi and zi have vowels of their own: with another consonant the vowel letter i is another sound.
    val final = when {
        !consonant -> names[part.heard]
        sounds.finalName == "ir" || sounds.finalName == "iz" -> when (initial) {
            "zh", "ch", "sh", "r" -> "ir"
            "z", "c", "s" -> "iz"
            else -> "i"
        }
        sounds.finalName == "i" && initial in listOf("zh", "ch", "sh", "r") -> "ir"
        sounds.finalName == "i" && initial in listOf("z", "c", "s") -> "iz"
        else -> sounds.finalName
    }
    val heard = syllable(initial, final)?.let { it + sounds.tone }?.takeIf { it in clips && Syllables.split(it)!!.finalName == final }
    return Finding.Mixup(consonant, names[part.want], names[part.heard], heard)
}

/** The tip for [finding]; for a mix-up without a text of its own, how the wanted sound is made. */
internal fun SoundTexts.tip(finding: Finding): String? = when (finding) {
    is Finding.Mixup -> mixups["${finding.want}>${finding.heard}"] ?: how[finding.want]
    is Finding.ToneOff -> toneTip(finding.want, finding.heard)
    Finding.Heavy -> tones[4][1]
    else -> null
}

/** [soundLabel], or `the i of zhi` where the two sounds of a mix-up are written alike. */
internal fun Finding.Mixup.label(name: String, strings: com.szdict.app.i18n.AppStrings): String =
    if (soundLabel(want) != soundLabel(heard)) soundLabel(name)
    else strings.text("the {0} of {1}", soundLabel(name), when (name) { "ir" -> "zhi"; "iz" -> "zi"; else -> "yi" })

/** A consonant or vowel as it is written: `ü` for `v`, `i` for the vowels of zhi and zi. */
internal fun soundLabel(name: String): String = when (name) {
    "ir", "iz" -> "i"
    "eh" -> "ê"
    else -> name.replace('v', 'ü')
}
