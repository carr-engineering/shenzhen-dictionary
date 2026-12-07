@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class, kotlin.wasm.unsafe.UnsafeWasmMemoryApi::class)

import com.szdict.recognition.OcrImage
import com.szdict.recognition.OcrResult
import com.szdict.recognition.Quad
import com.szdict.recognition.WebRecognizers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.await
import kotlin.js.Promise
import kotlin.time.TimeSource
import kotlin.wasm.unsafe.withScopedMemoryAllocator

private fun config(): Promise<JsAny> = js("fetch('/benchmark-config.json', {cache:'no-store'}).then(r => {if(!r.ok) throw Error('Config '+r.status); return r.json();})")
private fun count(c: JsAny): Int = js("c.cases.length")
private fun file(c: JsAny, i: Int): String = js("c.cases[i].file")
private fun url(c: JsAny, i: Int): String = js("c.cases[i].url")
private fun target(c: JsAny, i: Int): String = js("c.cases[i].result")
private fun status(text: String): Unit = js("{ document.getElementById('status').textContent = text; }")
private fun quote(text: String): String = js("JSON.stringify(text)")
private fun post(url: String, json: String): Promise<JsAny> = js("fetch(url, {method:'POST',headers:{'Content-Type':'application/json'},body:json}).then(r => {if(!r.ok) throw Error('Result '+r.status);return r.json();})")
private fun width(image: JsAny): Int = js("image.width")
private fun height(image: JsAny): Int = js("image.height")
private fun copy(image: JsAny, address: Int): Unit = js("{ new Uint8Array(wasmExports.memory.buffer,address,image.rgba.length).set(image.rgba); }")

// The same browser decode contract as WebImages.kt: apply EXIF, cap the longest
// side at 2560, composite on white and use high-quality canvas downsampling.
private fun decode(url: String): Promise<JsAny> = js("""(async () => {
    const response = await fetch(url);
    if (!response.ok) throw Error('Image '+response.status);
    const bitmap = await createImageBitmap(await response.blob(), {imageOrientation:'from-image'});
    try {
        const scale = Math.min(1, 2560 / Math.max(bitmap.width, bitmap.height));
        const width = Math.max(1, Math.round(bitmap.width*scale));
        const height = Math.max(1, Math.round(bitmap.height*scale));
        const canvas = new OffscreenCanvas(width,height);
        const context = canvas.getContext('2d',{willReadFrequently:true});
        context.fillStyle='#ffffff';context.fillRect(0,0,width,height);
        context.imageSmoothingEnabled=scale!==1;context.imageSmoothingQuality='high';
        context.drawImage(bitmap,0,0,width,height);
        return {width,height,rgba:context.getImageData(0,0,width,height).data};
    } finally {bitmap.close();}
})()""")

private fun pixels(image: JsAny): OcrImage {
    val w = width(image); val h = height(image)
    val argb = IntArray(w * h)
    withScopedMemoryAllocator { allocator ->
        val base = allocator.allocate(w * h * 4)
        copy(image, base.address.toInt())
        for (i in argb.indices) {
            val p = base + i * 4
            argb[i] = ((p + 3).loadByte().toInt() shl 24) or
                ((p.loadByte().toInt() and 255) shl 16) or
                (((p + 1).loadByte().toInt() and 255) shl 8) or ((p + 2).loadByte().toInt() and 255)
        }
    }
    return OcrImage(w, h, argb)
}

private fun box(q: Quad): String = q.points.flatMap { listOf(it.x, it.y) }.joinToString(",", "[", "]")
private fun serialize(file: String, result: OcrResult, ms: Double): String = buildString {
    append("{\"file\":${quote(file)},\"width\":${result.width},\"height\":${result.height},\"ours\":{\"ms\":$ms,\"lines\":[")
    append(result.lines.joinToString(",") { line ->
        check(line.text == line.chars.joinToString("") { it.text })
        val chars = line.chars.joinToString(",") { c ->
            check(c.alternatives.first().text == c.text)
            val alts = c.alternatives.joinToString(",", "[", "]") { "[${quote(it.text)},${it.score}]" }
            "{\"text\":${quote(c.text)},\"box\":${box(c.box)},\"conf\":${c.confidence},\"alts\":$alts}"
        }
        "{\"text\":${quote(line.text)},\"box\":${box(line.box)},\"vertical\":${line.vertical},\"chars\":[$chars]}"
    })
    append("]},\"stages\":{")
    append(WebRecognizers.lastTextTimings.entries.joinToString(",") { "${quote(it.key)}:${it.value}" })
    append("}}")
}

fun main() {
    CoroutineScope(Dispatchers.Default).launch {
        try {
            val c = config().await<JsAny>()
            val recognizer = WebRecognizers.text(alternatives = 8)
            // First real inference is a warmup and does not enter the scored results.
            val warm = pixels(decode(url(c, 0)).await())
            status("Loading models and warming up…")
            recognizer.recognize(warm)
            for (i in 0 until count(c)) {
                val name = file(c, i)
                status("${i + 1}/${count(c)}: $name")
                val image = pixels(decode(url(c, i)).await())
                val mark = TimeSource.Monotonic.markNow()
                val result = recognizer.recognize(image)
                val ms = mark.elapsedNow().inWholeMicroseconds / 1000.0
                post(target(c, i), serialize(name, result, ms)).await<JsAny>()
            }
            recognizer.close()
            status("DONE: ${count(c)} images")
            post("/done", "{}").await<JsAny>()
        } catch (e: Throwable) {
            status("FAILED: ${e.message}")
            post("/failed", "{\"error\":${quote(e.message ?: e.toString())}}").await<JsAny>()
        }
    }
}
