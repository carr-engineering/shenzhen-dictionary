package com.szdict.recognition.pronunciation

/** A syllable taken apart: places in [Syllables.INITIALS] (-1: none) and [Syllables.FINALS], and the tone 1–5. */
data class Sounds(val initial: Int, val final: Int, val er: Boolean, val tone: Int) {
    val initialName: String get() = if (initial < 0) "" else Syllables.INITIALS[initial]
    val finalName: String get() = Syllables.FINALS[final]
}

/** Pinyin syllables as the scorer knows them: numbered and in lower case, `v` for `ü` (`zhuang3`, `lv4`). */
object Syllables {
    val INITIALS: List<String> = "b p m f d t n l g k h j q x zh ch sh r z c s".split(' ')
    /** `ir` and `iz` are the vowels of `zhi` and `zi`. */
    val FINALS: List<String> = "a o e eh ai ei ao ou an en ang eng er i iz ir ia ie iao iu ian in iang ing iong io u ua uo uai ui uan un uang ueng ong v ve van vn".split(' ')
    private val ALONE = "yi i ya ia ye ie yao iao you iu yan ian yin in yang iang ying ing yong iong yo io yu v yue ve yuan van yun vn wu u wa ua wo uo wai uai wei ui wan uan wen un wang uang weng ueng yai ai ê eh"
        .split(' ').chunked(2).associate { (written, sound) -> written to sound }

    /** `zhuang3` → zh, uang, 3; null if it is not a syllable. */
    fun split(syllable: String): Sounds? {
        val s = syllable.lowercase().replace("u:", "v").replace('ü', 'v')
        if (s.length < 2 || s.last() !in '1'..'5') return null
        var body = s.dropLast(1)
        val er = body != "er" && body.endsWith("r")
        if (er) body = body.dropLast(1)
        var initial = -1
        val rest = ALONE[body] ?: run {
            var name = if (body.startsWith("zh") || body.startsWith("ch") || body.startsWith("sh")) body.take(2) else body.take(1)
            initial = INITIALS.indexOf(name)
            if (initial < 0) name = ""
            var r = body.removePrefix(name)
            if (name == "j" || name == "q" || name == "x") if (r.startsWith("u")) r = "v" + r.drop(1)
            if ((name == "n" || name == "l") && r == "ue") r = "ve"
            when {
                r == "i" && (name == "z" || name == "c" || name == "s") -> "iz"
                r == "i" && (name.length == 2 || name == "r") -> "ir"
                r == "uei" -> "ui"
                r == "uen" -> "un"
                r == "iou" -> "iu"
                else -> r
            }
        }
        val final = FINALS.indexOf(rest)
        return if (final < 0) null else Sounds(initial, final, er, s.last() - '0')
    }

    /** How a consonant and a vowel are written together: `q` + `v` → `qu`, nothing + `ian` → `yan`. */
    fun spell(initial: String, final: String): String = when {
        initial.isEmpty() -> ALONE.entries.firstOrNull { it.value == final && it.key != "yai" }?.key ?: final
        final == "iz" || final == "ir" -> initial + "i"
        final.startsWith("v") && initial in "jqx" -> initial + "u" + final.drop(1)
        else -> initial + final
    }
}
