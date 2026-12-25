package com.szdict.app.feature.books.format

/** The text of [bytes] in [charset] (`gb18030`, `big5`, `windows-1252`…), or null where the platform cannot. */
internal expect fun decodeCharset(bytes: ByteArray, charset: String): String?

private fun String.withoutBom() = removePrefix("\uFEFF")

/** Whether [bytes] are well-formed UTF-8; a character cut off at the very end is allowed. */
internal fun isUtf8(bytes: ByteArray): Boolean {
    var i = 0
    while (i < bytes.size) {
        val b = bytes[i].toInt() and 0xFF
        val more = when {
            b < 0x80 -> 0
            b in 0xC2..0xDF -> 1
            b in 0xE0..0xEF -> 2
            b in 0xF0..0xF4 -> 3
            else -> return false
        }
        for (k in 1..more) {
            if (i + k >= bytes.size) return true
            if (bytes[i + k].toInt() and 0xC0 != 0x80) return false
        }
        i += more + 1
    }
    return true
}

private val COMMON = "的一是不了人我在有他这中大来上个国到说们为子和你地出道也时年得就那要下以生会自着去之过家学对可她里后小么心多天而能好都然没日于起还发成事只作当想看文无开手用主行方又如前所本见经头面公同三已老从动两长這個來說們為時過對裡後麼還發當無開見經頭長兩動從會學國沒於與"

/**
 * The text of a plain-text file (TXT-111): its byte-order mark, then UTF-8, then of the two older Chinese
 * encodings the one that gives more everyday characters.
 */
internal fun decodeText(bytes: ByteArray): String {
    fun at(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
    if (at(0) == 0xFF && at(1) == 0xFE) return utf16(bytes, bigEndian = false)
    if (at(0) == 0xFE && at(1) == 0xFF) return utf16(bytes, bigEndian = true)
    if (isUtf8(bytes)) return bytes.decodeToString().withoutBom()
    val sample = bytes.copyOf(minOf(bytes.size, 60_000))
    val best = listOf("gb18030", "big5").mapNotNull { name ->
        val text = decodeCharset(sample, name) ?: return@mapNotNull null
        name to (text.count { it in COMMON } - 5 * text.count { it == '\uFFFD' || it in '\uE000'..'\uF8FF' })
    }.maxByOrNull { it.second }
    val name = if (best == null || best.second < sample.size / 200) "windows-1252" else best.first
    return (decodeCharset(bytes, name) ?: bytes.decodeToString()).withoutBom()
}

private fun utf16(bytes: ByteArray, bigEndian: Boolean): String {
    val out = CharArray((bytes.size - 2) / 2) { i ->
        val a = bytes[2 + 2 * i].toInt() and 0xFF
        val b = bytes[3 + 2 * i].toInt() and 0xFF
        (if (bigEndian) (a shl 8) or b else (b shl 8) or a).toChar()
    }
    return out.concatToString()
}

/** XML and HTML name their encoding in the first lines; UTF-8 without that. */
internal fun decodeMarkup(bytes: ByteArray): String {
    if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) >= 0xFE) return decodeText(bytes)
    val head = bytes.copyOf(minOf(bytes.size, 400)).decodeToString()
    val name = Regex("(?:encoding|charset)\\s*=\\s*[\"']?([A-Za-z0-9_-]+)").find(head)?.groupValues?.get(1)?.lowercase()
    if (name == null || name == "utf-8" || name == "utf8" || isUtf8(bytes)) return bytes.decodeToString().withoutBom()
    return (decodeCharset(bytes, if (name == "gb2312" || name == "gbk") "gb18030" else name) ?: bytes.decodeToString()).withoutBom()
}
