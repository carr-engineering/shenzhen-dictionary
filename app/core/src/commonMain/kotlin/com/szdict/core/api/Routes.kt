package com.szdict.core.api

/** The shared route table (GLB-110). */
sealed interface Route {
    /** `/` ([mode] null: the persisted mode) or `/{mode}`: Search, empty state. */
    data class Home(val mode: DictMode?) : Route

    /** `/{mode}/search?q=…&side=en|zh`. */
    data class Search(val mode: DictMode, val query: String, val side: SearchSide? = null) : Route

    /**
     * `/{mode}-{script}/word/{headword}/{reading}`: a word is its headword in one script plus its
     * reading ([Routes.readingSlug]). It opens the one entry it names, or Search for the headword
     * when several entries share it (GLB-110).
     */
    data class WordRef(val mode: DictMode, val script: Script, val headword: String, val reading: String) : Route

    /** `/{mode}/word/{natural-key}`: the earlier form, still opened (widgets, older links, DATA-212). */
    data class Word(val mode: DictMode, val naturalKey: String) : Route

    /** `/en/word/{headword}`: an English headword (ENT-154), the same in both modes. */
    data class EnglishWord(val headword: String) : Route

    /** `/{mode}/hsk`, `/{mode}/hsk/{level}` (1–7) or `/{mode}/hsk/more` ([Routes.BEYOND_HSK]): the grammar lessons outside HSK. */
    data class Hsk(val mode: DictMode, val level: Int? = null) : Route

    /** `/{mode}/radicals` or `/{mode}/radicals/{number}` (1–214). */
    /** Past searches and opened words (HIST-006). */
    data class History(val mode: DictMode) : Route
    data class Radicals(val mode: DictMode, val number: Int? = null) : Route

    /**
     * `/{mode}/grammar/{slug}-{id}`: a grammar lesson (GLB-117). [id] alone names it; [slug] is for
     * readers, so an address with an old slug still opens the lesson. The lesson is the same in both
     * modes; its words open in [mode].
     */
    data class Lesson(val id: String, val slug: String = "", val mode: DictMode = DictMode.MANDARIN) : Route

    data object Reading : Route
    data object Ocr : Route
    data object Voice : Route
    data object Settings : Route
    data object Privacy : Route
}

/** Route parser/builder (GLB-110…112). Parsing never fails: anything unknown falls back to Search. */
object Routes {
    const val HOST = "szdict.com"

    /** The level of [Route.Hsk] for the grammar lessons that belong to none. */
    const val BEYOND_HSK = 0
    private const val BEYOND_SEGMENT = "more"

    /**
     * Parses a path (`/zh/word/…`), a path with query, or a full URL. Unknown paths under a valid
     * mode fall back to that mode's Search, anything else to `/` (GLB-112). [voiceAvailable] is
     * false on Web, where `/voice` falls back to Search.
     */
    fun parse(url: String, voiceAvailable: Boolean = true): Route {
        var s = url.trim()
        val scheme = s.indexOf("://")
        if (scheme >= 0) {
            val slash = s.indexOf('/', scheme + 3)
            val q = s.indexOf('?', scheme + 3)
            s = when {
                slash >= 0 && (q < 0 || slash < q) -> s.substring(slash)
                q >= 0 -> "/" + s.substring(q)
                else -> "/"
            }
        }
        s = s.substringBefore('#')
        val path = s.substringBefore('?')
        val query = if ('?' in s) s.substringAfter('?') else ""
        val segs = path.split('/').filter { it.isNotEmpty() }.map { decode(it, false) }
        if (segs.isEmpty()) return Route.Home(null)
        if (segs[0] == "en") {
            return if (segs.size == 3 && segs[1] == "word" && segs[2].isNotBlank()) Route.EnglishWord(segs[2]) else Route.Home(null)
        }
        scriptSegment(segs[0])?.let { (mode, script) ->
            return when {
                segs.size == 4 && segs[1] == "word" && segs[2].isNotEmpty() && segs[3].isNotEmpty() ->
                    Route.WordRef(mode, script, segs[2], segs[3])
                // A headword without its reading (typed or shortened by hand): Search for it, where every
                // word written that way is listed (GLB-110).
                segs.size == 3 && segs[1] == "word" && segs[2].isNotBlank() -> Route.Search(mode, segs[2], null)
                else -> Route.Home(mode)
            }
        }
        val mode = DictMode.entries.firstOrNull { it.routeSegment == segs[0] }
        if (mode == null) {
            if (segs.size != 1) return Route.Home(null)
            return when (segs[0]) {
                "reading" -> Route.Reading
                "ocr" -> Route.Ocr
                "voice" -> if (voiceAvailable) Route.Voice else Route.Home(null)
                "settings" -> Route.Settings
                "privacy" -> Route.Privacy
                else -> Route.Home(null)
            }
        }
        if (segs.size == 1) return Route.Home(mode)
        return when (segs[1]) {
            "search" -> {
                if (segs.size != 2) return Route.Home(mode)
                val params = parseQuery(query)
                val q = SettingsCodec.normaliseLineBreaks(params["q"] ?: "")
                if (q.isBlank()) return Route.Home(mode)
                val side = when (params["side"]) {
                    "en" -> SearchSide.ENGLISH
                    "zh" -> SearchSide.CHINESE
                    else -> null
                }
                Route.Search(mode, q, side)
            }
            "word" -> if (segs.size == 3 && isNaturalKey(segs[2])) Route.Word(mode, segs[2]) else Route.Home(mode)
            "hsk" -> when (segs.size) {
                2 -> Route.Hsk(mode, null)
                3 -> if (segs[2] == BEYOND_SEGMENT) Route.Hsk(mode, BEYOND_HSK)
                    else segs[2].toIntOrNull()?.takeIf { it in 1..7 && segs[2].length == 1 }?.let { Route.Hsk(mode, it) } ?: Route.Home(mode)
                else -> Route.Home(mode)
            }
            "radicals" -> when (segs.size) {
                2 -> Route.Radicals(mode)
                3 -> segs[2].toIntOrNull()?.takeIf { it in 1..214 && segs[2] == "$it" }?.let { Route.Radicals(mode, it) } ?: Route.Home(mode)
                else -> Route.Home(mode)
            }
            "history" -> if (segs.size == 2) Route.History(mode) else Route.Home(mode)
            "grammar" -> {
                val id = segs.last().substringAfterLast('-')
                if (segs.size == 3 && isLessonId(id)) {
                    Route.Lesson(id, segs[2].dropLast(id.length).removeSuffix("-"), mode)
                } else Route.Home(mode)
            }
            else -> Route.Home(mode)
        }
    }

    /** Canonical path (with query) for [route]. */
    fun build(route: Route): String = when (route) {
        is Route.Home -> if (route.mode == null) "/" else "/${route.mode.routeSegment}"
        is Route.Search -> buildString {
            append('/').append(route.mode.routeSegment).append("/search?q=").append(encode(route.query))
            if (route.side != null) append("&side=").append(if (route.side == SearchSide.ENGLISH) "en" else "zh")
        }
        is Route.WordRef -> "/${scriptSegment(route.mode, route.script)}/word/${encode(route.headword)}/${encode(route.reading)}"
        is Route.Word -> "/${route.mode.routeSegment}/word/${route.naturalKey}"
        is Route.EnglishWord -> "/en/word/${encode(route.headword)}"
        is Route.Hsk -> "/${route.mode.routeSegment}/hsk" + (route.level?.let { if (it == BEYOND_HSK) "/$BEYOND_SEGMENT" else "/$it" } ?: "")
        is Route.History -> "/${route.mode.routeSegment}/history"
        is Route.Radicals -> "/${route.mode.routeSegment}/radicals" + (route.number?.let { "/$it" } ?: "")
        is Route.Lesson -> "/${route.mode.routeSegment}/grammar/" + (if (route.slug.isEmpty()) "" else encode(route.slug) + "-") + route.id
        Route.Reading -> "/reading"
        Route.Ocr -> "/ocr"
        Route.Voice -> "/voice"
        Route.Settings -> "/settings"
        Route.Privacy -> "/privacy"
    }

    /** Absolute `https://szdict.com/...` URL for sharing and deep links. */
    fun url(route: Route): String = "https://$HOST" + build(route)

    /** The word route of an entry shown in [script]: its headword in that script and its reading. */
    fun word(mode: DictMode, script: Script, simplified: String, traditional: String, canonicalReading: String): Route.WordRef =
        Route.WordRef(mode, script, if (script == Script.SIMPLIFIED) simplified else traditional, readingSlug(canonicalReading))

    /**
     * The reading as a path segment: the canonical reading's syllables joined with `-`, tone numbers
     * kept, `ü` written `v`, punctuation dropped (`dian4-nao3`, `nv3-ren2`, `nei5-hou2`); `_` when
     * there is none. Case is kept, so a proper noun (`Wang2`) and a common word (`wang2`) differ.
     * site/generate.py writes the same segments.
     */
    fun readingSlug(canonical: String): String {
        val syllables = canonical.split(' ', '\t').mapNotNull { token ->
            val plain = token.replace("u:", "v").replace("U:", "V").replace('ü', 'v').replace('Ü', 'V')
                .filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
            plain.ifEmpty { null }
        }
        return if (syllables.isEmpty()) "_" else syllables.joinToString("-")
    }

    /** `zh-hans`, `zh-hant`, `yue-hant`, `yue-hans`: the mode and the script of a word route. */
    fun scriptSegment(mode: DictMode, script: Script): String =
        mode.routeSegment + if (script == Script.SIMPLIFIED) "-hans" else "-hant"

    private fun scriptSegment(segment: String): Pair<DictMode, Script>? {
        val mode = DictMode.entries.firstOrNull { segment.startsWith(it.routeSegment + "-") } ?: return null
        return when (segment.substring(mode.routeSegment.length)) {
            "-hans" -> mode to Script.SIMPLIFIED
            "-hant" -> mode to Script.TRADITIONAL
            else -> null
        }
    }

    /** Natural keys are 16 lowercase hex characters (DATA-014). */
    fun isNaturalKey(s: String): Boolean = s.length == 16 && s.all { it in '0'..'9' || it in 'a'..'f' }

    /** Lesson ids are six lowercase letters or digits (DATA-218). */
    fun isLessonId(s: String): Boolean = s.length == 6 && s.all { it in '0'..'9' || it in 'a'..'z' }

    private fun parseQuery(query: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val k = decode(part.substringBefore('='), true)
            if (k !in out) out[k] = decode(part.substringAfter('=', ""), true)
        }
        return out
    }

    private fun encode(s: String): String {
        val sb = StringBuilder()
        for (b in s.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~') sb.append(c)
            else sb.append('%').append(HEX[(b.toInt() shr 4) and 0xF]).append(HEX[b.toInt() and 0xF])
        }
        return sb.toString()
    }

    private fun decode(s: String, plusAsSpace: Boolean): String {
        if ('%' !in s && !(plusAsSpace && '+' in s)) return s
        val bytes = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val hi = hexVal(s[i + 1])
                val lo = hexVal(s[i + 2])
                if (hi >= 0 && lo >= 0) {
                    bytes.add(((hi shl 4) or lo).toByte())
                    i += 3
                    continue
                }
            }
            if (c == '+' && plusAsSpace) bytes.add(' '.code.toByte())
            else c.toString().encodeToByteArray().forEach { bytes.add(it) }
            i++
        }
        return bytes.toByteArray().decodeToString()
    }

    private fun hexVal(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private const val HEX = "0123456789ABCDEF"
}
