package com.szdict.core.api

import com.szdict.core.engine.inflateRaw

/** Raw DEFLATE decompression, for the zip container of an EPUB (TXT-110). Throws on damaged data. */
fun inflate(bytes: ByteArray): ByteArray = inflateRaw(bytes)
