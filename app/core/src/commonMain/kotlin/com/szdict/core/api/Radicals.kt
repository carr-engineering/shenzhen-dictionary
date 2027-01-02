package com.szdict.core.api

/** One of the 214 radicals the dictionary files characters under (RAD-001…). */
data class Radical(
    /** 1–214, its number in Unicode and in every dictionary since Kangxi. */
    val number: Int,
    /** As it stands inside other characters in the script asked for: 氵 for 水, 讠 or 言. */
    val form: String,
    /** Its other forms: 水 and 氺. */
    val otherForms: List<String>,
    /** Strokes of [form]. */
    val strokes: Int,
    /** What it is called in English: `water`. */
    val name: String,
    /** How the dictionary of this mode reads it; empty for one it does not read. */
    val reading: Reading,
    /** Recording or voice of [reading]; null without one. */
    val audio: AudioPlan?,
    /** The entry of the radical as a character of its own; null without one. */
    val entryId: Int?,
    /** How many characters [Dictionary.radicalCharacters] lists. */
    val count: Int,
)

/** A character filed under a radical (RAD-010). */
data class RadicalCharacter(
    /** In the script asked for; one that is written in the other script only stays as it is. */
    val character: String,
    /** The other script's form, where it differs. */
    val other: String?,
    /** Strokes beside the radical; 0: the radical itself or a form of it. */
    val strokes: Int,
    val entryId: Int,
)
