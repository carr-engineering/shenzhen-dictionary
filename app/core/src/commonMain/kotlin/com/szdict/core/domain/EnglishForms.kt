package com.szdict.core.domain

/**
 * Regular English inflections (SCHEMA `packs/english.db`, Inflections). The pack stores them as a code
 * and a rule number instead of a spelling; the pipeline has the same functions (`packs/english.py`).
 */
internal object EnglishForms {
    /** Codes in the order forms are shown: past, past participle, present participle, 3rd person, comparative, superlative, plural. */
    const val CODES = "pdi3rts"

    private fun ending(code: Char): String = when (code) {
        'p', 'd' -> "ed"
        'i' -> "ing"
        'r' -> "er"
        't' -> "est"
        else -> "s"
    }

    /** The regular spelling of [word]'s form [code] by [rule]: 0 plain, 1 silent e or -es, 2 y → i, 3 doubled consonant. */
    fun regular(word: String, code: Char, rule: Int): String {
        val end = ending(code)
        val y = if (word.endsWith('y')) word.dropLast(1) + "i" else word
        if (end == "s") return when (rule) { 0 -> word + "s"; 1 -> word + "es"; else -> y + "es" }
        return when (rule) {
            0 -> word + end
            1 -> if (code == 'i' && word.endsWith('e')) word.dropLast(1) + "ing" else word + end.substring(1)
            2 -> y + end
            else -> word + word.takeLast(1) + end
        }
    }

    /** `en.forms` → (code, form), in the order of [CODES]: `p0d0i030s0/r:better`. */
    fun decode(word: String, forms: String?): List<Pair<Char, String>> {
        if (forms.isNullOrEmpty()) return emptyList()
        val parts = forms.split('/')
        val out = ArrayList<Pair<Char, String>>()
        for (i in 0 until parts[0].length - 1 step 2) out.add(parts[0][i] to regular(word, parts[0][i], parts[0][i + 1] - '0'))
        for (p in parts.drop(1)) if (p.length > 2 && p[1] == ':') out.add(p[0] to p.substring(2))
        return out.sortedBy { CODES.indexOf(it.first) }
    }

    /** Every key a regular form spelled [key] can belong to. */
    fun stems(key: String): List<String> {
        val out = ArrayList<String>(4)
        fun add(stem: String) {
            if (stem.length > 1 && stem != key && stem !in out) out.add(stem)
        }
        for (end in ENDINGS) {
            if (!key.endsWith(end)) continue
            val base = key.dropLast(end.length)
            add(base)
            if (end == "s") continue
            if (end != "es") {
                add(base + "e")
                if (base.length > 2 && base[base.length - 1] == base[base.length - 2]) add(base.dropLast(1))
            }
            if (base.endsWith('i')) add(base.dropLast(1) + "y")
        }
        return out
    }

    private val ENDINGS = listOf("ed", "ing", "er", "est", "es", "s")

    /** [codes] without repeats, in the order of [CODES]. */
    fun ordered(codes: String): String = CODES.filter { it in codes }
}
