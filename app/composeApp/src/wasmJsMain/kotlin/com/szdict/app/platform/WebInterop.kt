@file:OptIn(ExperimentalWasmJsInterop::class)

package com.szdict.app.platform

import kotlinx.coroutines.await
import kotlinx.coroutines.yield
import org.jetbrains.skia.Data
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.set
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.Promise

private fun jsFetchText(url: String, revalidate: Boolean): Promise<JsString?> = js(
    "fetch(url, revalidate ? { cache: 'no-cache' } : {}).then(function (r) { return r.ok ? r.text() : null; }).catch(function () { return null; })"
)

private fun jsFetchBytes(url: String): Promise<Uint8Array?> = js(
    "fetch(url).then(function (r) { return r.ok ? r.arrayBuffer().then(function (b) { return new Uint8Array(b); }) : null; }).catch(function () { return null; })"
)

/** The bytes from [from] to [to] as a string of two bytes a character, the first one low. */
private fun jsPairs(bytes: Uint8Array, from: Int, to: Int): String = js(
    """{
        var units = new Uint16Array((to - from + 1) >> 1), text = '';
        for (var i = from, n = 0; i < to; i += 2) units[n++] = bytes[i] | ((i + 1 < to ? bytes[i + 1] : 0) << 8);
        for (var k = 0; k < units.length; k += 8192) text += String.fromCharCode.apply(null, units.subarray(k, k + 8192));
        return text;
    }"""
)

// An insecure origin has no crypto.subtle: there only the check for a font applies, as in the workers.
private fun jsFetchFont(url: String, sha256: String?): Promise<ArrayBuffer?> = js(
    """fetch(url).then(function (r) { return r.ok ? r.arrayBuffer() : null; }).then(function (b) {
        if (b === null || b.byteLength < 12) return null;
        // OpenType with CFF or TrueType outlines, or a collection: a host may answer a missing file with the app shell.
        var tag = new DataView(b).getUint32(0);
        if (tag !== 0x4F54544F && tag !== 0x00010000 && tag !== 0x74746366 && tag !== 0x74727565) return null;
        if (!sha256 || !(self.crypto && crypto.subtle)) return b;
        return crypto.subtle.digest('SHA-256', b).then(function (d) {
            var hex = Array.prototype.map.call(new Uint8Array(d), function (x) { return (x < 16 ? '0' : '') + x.toString(16); }).join('');
            return hex === sha256 ? b : null;
        });
    }).catch(function () { return null; })"""
)

private fun jsWrite(skia: JsAny, address: Int, bytes: ArrayBuffer): Unit =
    js("{ new Uint8Array(skia.wasmExports.memory.buffer).set(new Uint8Array(bytes), address); }")

/** The text at [url], or null when it cannot be fetched. */
internal suspend fun fetchText(url: String, revalidate: Boolean = false): String? = jsFetchText(url, revalidate).await<JsString?>()?.toString()

/**
 * The bytes at [url], or null when it cannot be fetched. They come over as strings, which WebAssembly
 * reads without leaving it (one call per byte otherwise), in slices so that frames keep rendering.
 */
internal suspend fun fetchBytes(url: String): ByteArray? {
    return copy(jsFetchBytes(url).await<Uint8Array?>() ?: return null)
}

/** [bytes] in Kotlin's memory, two at a time, with a pause for the page after each slice. */
private suspend fun copy(bytes: Uint8Array): ByteArray {
    val out = ByteArray(bytes.length)
    var i = 0
    while (i < out.size) {
        val end = minOf(out.size, i + SLICE)
        val pairs = jsPairs(bytes, i, end)
        for (pair in pairs) {
            out[i++] = pair.code.toByte()
            if (i < end) out[i++] = (pair.code ushr 8).toByte()
        }
        if (i < out.size) yield()
    }
    return out
}

/**
 * The font file at [url] as Skia's data, or null when it cannot be fetched, is no font, or its SHA-256
 * is not [sha256] (lowercase hex; null: unknown). The bytes go to Skia's memory in one piece: through a
 * Kotlin array each of them would be a call out of WebAssembly twice, some 50 ms for the first font.
 */
internal suspend fun fetchFont(url: String, sha256: String?): Data? {
    val bytes = jsFetchFont(url, sha256).await<ArrayBuffer?>() ?: return null
    val skia = awaitSkiko.await<JsAny>()
    return Data.makeUninitialized(bytes.byteLength).also { jsWrite(skia, it.writableData(), bytes) }
}

private const val SLICE = 1 shl 20

/** [bytes] as a JavaScript array, for a browser interface that takes bytes. */
internal fun ByteArray.toJsBytes(): Int8Array {
    val out = Int8Array(size)
    for (i in indices) out[i] = this[i]
    return out
}

internal suspend fun Int8Array.toBytes(): ByteArray = copy(Uint8Array(buffer, byteOffset, length))

private fun jsServiceWorkerControls(timeoutMs: Int): Promise<JsAny?> = js(
    """new Promise(function (resolve) {
        var sw = navigator.serviceWorker;
        if (!sw || sw.controller) { resolve(null); return; }
        sw.addEventListener('controllerchange', function () { resolve(null); });
        setTimeout(function () { resolve(null); }, timeoutMs);
    })"""
)

/**
 * Returns once the service worker controls the page — at once on every visit after the first, and
 * after [timeoutMs] at the latest — so that what is fetched next is kept by it (ARCH-143).
 */
internal suspend fun awaitServiceWorker(timeoutMs: Int = 3000) {
    jsServiceWorkerControls(timeoutMs).await<JsAny?>()
}

internal fun consoleLog(message: String): Unit = js("console.log(message)")

internal fun consoleWarn(message: String): Unit = js("console.warn(message)")
