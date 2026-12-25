@file:OptIn(ExperimentalWasmJsInterop::class)

package com.szdict.app.feature.books.format

import com.szdict.app.platform.toJsBytes

private fun jsDecode(bytes: JsAny, charset: String): String? =
    js("(function () { try { return new TextDecoder(charset).decode(bytes); } catch (e) { return null; } })()")

internal actual fun decodeCharset(bytes: ByteArray, charset: String): String? = jsDecode(bytes.toJsBytes(), charset)
