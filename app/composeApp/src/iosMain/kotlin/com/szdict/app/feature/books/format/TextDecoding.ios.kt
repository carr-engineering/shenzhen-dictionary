@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.szdict.app.feature.books.format

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFStringConvertEncodingToNSStringEncoding
import platform.CoreFoundation.CFStringConvertIANACharSetNameToEncoding
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFStringEncodingInvalidId
import platform.Foundation.CFBridgingRetain
import platform.Foundation.CFBridgingRelease
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.create

internal actual fun decodeCharset(bytes: ByteArray, charset: String): String? {
    if (bytes.isEmpty()) return ""
    val name = CFBridgingRetain(charset)
    @Suppress("UNCHECKED_CAST")
    val encoding = CFStringConvertIANACharSetNameToEncoding(name as CFStringRef?)
    CFBridgingRelease(name)
    if (encoding == kCFStringEncodingInvalidId) return null
    val native = CFStringConvertEncodingToNSStringEncoding(encoding)
    // Foundation refuses a text with one bad byte: a sample cut inside a character loses its last bytes.
    for (cut in 0..3) {
        if (bytes.size <= cut) return null
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = (bytes.size - cut).toULong()) }
        NSString.create(data = data, encoding = native)?.let { return it.toString() }
    }
    return null
}
