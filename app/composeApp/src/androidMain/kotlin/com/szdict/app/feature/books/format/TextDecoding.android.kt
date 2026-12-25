package com.szdict.app.feature.books.format

import java.nio.charset.Charset

internal actual fun decodeCharset(bytes: ByteArray, charset: String): String? =
    runCatching { String(bytes, Charset.forName(charset)) }.getOrNull()
