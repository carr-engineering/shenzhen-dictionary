@file:OptIn(ExperimentalWasmJsInterop::class)

package com.szdict.app.feature.books

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.szdict.app.platform.toBytes
import com.szdict.app.platform.toJsBytes
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.Promise
import kotlin.time.TimeSource
import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.khronos.webgl.Int8Array

// ---- the books, in the browser's own database ----

private fun jsStore(database: String, mode: String, act: (JsAny) -> JsAny?): Promise<JsAny?> = js(
    """new Promise(function (resolve, reject) {
        var open = indexedDB.open(database, 1);
        open.onupgradeneeded = function () { open.result.createObjectStore('files'); };
        open.onerror = function () { reject(open.error); };
        open.onsuccess = function () {
            var db = open.result;
            try {
                var tx = db.transaction('files', mode);
                var request = act(tx.objectStore('files'));
                tx.oncomplete = function () { db.close(); resolve(request && request.result !== undefined ? request.result : null); };
                tx.onabort = tx.onerror = function () { db.close(); reject(tx.error); };
            } catch (e) { db.close(); reject(e); }
        };
    })"""
)

private fun jsKeys(store: JsAny): JsAny? = js("store.getAllKeys()")
private fun jsGet(store: JsAny, name: String): JsAny? = js("store.get(name)")
private fun jsPut(store: JsAny, name: String, bytes: Int8Array): JsAny? = js("store.put(bytes, name)")
private fun jsDelete(store: JsAny, name: String): JsAny? = js("store.delete(name)")

private class BrowserFolder(private val database: String) : BookFolder {
    override val label: String? = null
    override suspend fun reachable(): Boolean = true

    @Suppress("UNCHECKED_CAST")
    override suspend fun list(): List<String> = runCatching {
        val keys = jsStore(database, "readonly", ::jsKeys).await<JsAny?>() as? JsArray<JsString> ?: return emptyList()
        (0 until keys.length).mapNotNull { keys[it]?.toString() }
    }.getOrDefault(emptyList())

    override suspend fun read(name: String): ByteArray? =
        runCatching { (jsStore(database, "readonly") { jsGet(it, name) }.await<JsAny?>() as? Int8Array)?.toBytes() }.getOrNull()

    override suspend fun write(name: String, bytes: ByteArray): Boolean {
        val data = bytes.toJsBytes()
        return runCatching { jsStore(database, "readwrite") { jsPut(it, name, data) }.await<JsAny?>() }.isSuccess
    }

    override suspend fun delete(name: String): Boolean = runCatching { jsStore(database, "readwrite") { jsDelete(it, name) }.await<JsAny?>() }.isSuccess

    // Nobody but the app writes here, and it never changes a book.
    override suspend fun stamp(name: String): String? = "kept"
}

private val books = BrowserFolder("szdict-books")
private val spare = BrowserFolder("szdict-books-prepared")

// ---- files ----

private external interface JsFile : JsAny { val name: String; val size: Double }

private fun jsPick(accept: String, multiple: Boolean): Promise<JsArray<JsFile>> = js(
    """new Promise(function (resolve) {
        var input = document.createElement('input');
        input.type = 'file';
        input.accept = accept;
        input.multiple = multiple;
        input.style.display = 'none';
        document.body.appendChild(input);
        function done(files) { input.remove(); resolve(files); }
        input.addEventListener('change', function () { done(Array.prototype.slice.call(input.files || [])); });
        input.addEventListener('cancel', function () { done([]); });
        input.click();
    })"""
)

private fun jsRead(file: JsFile): Promise<Int8Array?> = js("file.arrayBuffer().then(function (b) { return new Int8Array(b); }).catch(function () { return null; })")

private suspend fun read(files: JsArray<JsFile>): List<PickedFile> = (0 until files.length).mapNotNull { i ->
    val file = files[i] ?: return@mapNotNull null
    if (file.size > MAX_BYTES) return@mapNotNull null
    jsRead(file).await<Int8Array?>()?.let { PickedFile(file.name, it.toBytes()) }
}

private const val MAX_BYTES = 200.0 * 1024 * 1024

private fun jsSave(name: String, bytes: Int8Array): Unit = js(
    """{
        var url = URL.createObjectURL(new Blob([bytes], { type: 'application/octet-stream' }));
        var a = document.createElement('a');
        a.href = url;
        a.download = name;
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(function () { URL.revokeObjectURL(url); }, 10000);
    }"""
)

class WebBookPlatform : BookPlatform {
    override val hasUserFolders: Boolean = false
    override suspend fun folder(): BookFolder = books
    override suspend fun spare(): BookFolder = spare
    override suspend fun pickFolder(): BookFolder? = null
    override suspend fun useFolder(folder: BookFolder?) {}
    override suspend fun pickBooks(): List<PickedFile> = read(jsPick(".epub,.md,.markdown,.txt,application/epub+zip,text/plain,text/markdown", true).await<JsArray<JsFile>>())
    override suspend fun pickPicture(): ByteArray? = read(jsPick("image/*", false).await<JsArray<JsFile>>()).firstOrNull()?.bytes
    override suspend fun share(name: String, bytes: ByteArray) = jsSave(name, bytes.toJsBytes())
}

private external interface DropHandle : JsAny

private fun jsWatchDrops(onHover: (Boolean) -> Unit, onDrop: (JsArray<JsFile>) -> Unit): DropHandle = js(
    """{
        var timer = 0;
        function has(e) { return e.dataTransfer && Array.prototype.indexOf.call(e.dataTransfer.types || [], 'Files') >= 0; }
        function over(e) {
            if (!has(e)) return;
            e.preventDefault();
            e.dataTransfer.dropEffect = 'copy';
            onHover(true);
            clearTimeout(timer);
            timer = setTimeout(function () { onHover(false); }, 250);
        }
        function drop(e) {
            if (!has(e)) return;
            e.preventDefault();
            clearTimeout(timer);
            onHover(false);
            onDrop(Array.prototype.slice.call(e.dataTransfer.files));
        }
        window.addEventListener('dragover', over);
        window.addEventListener('drop', drop);
        return { off: function () { clearTimeout(timer); window.removeEventListener('dragover', over); window.removeEventListener('drop', drop); } };
    }"""
)

private fun jsUnwatch(handle: DropHandle): Unit = js("{ handle.off(); }")

/** The whole page takes a dropped file: a browser would otherwise open it in place of the app. */
@Composable
internal actual fun Modifier.bookDropTarget(onHover: (Boolean) -> Unit, onDrop: (List<PickedFile>) -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val hover by rememberUpdatedState(onHover)
    val drop by rememberUpdatedState(onDrop)
    DisposableEffect(Unit) {
        val handle = jsWatchDrops({ hover(it) }) { files -> scope.launch { drop(read(files)) } }
        onDispose { jsUnwatch(handle) }
    }
    return this
}

// ---- the voice ----

private fun jsSpeakBook(text: String, lang: String, rate: Float, range: (Int, Int) -> Unit, done: (Boolean) -> Unit): Boolean = js(
    """{
        var synth = window.speechSynthesis;
        if (!synth || typeof SpeechSynthesisUtterance === 'undefined') return false;
        var u = new SpeechSynthesisUtterance(text);
        u.lang = lang;
        u.rate = rate;
        var base = lang.split('-')[0];
        var voices = (synth.getVoices() || []).filter(function (v) { return v.lang.split(/[-_]/)[0] === base; });
        var exact = voices.filter(function (v) { return v.lang.replace('_', '-') === lang; });
        var pick = exact.filter(function (v) { return v.default; })[0] || exact[0] || voices[0];
        if (pick) u.voice = pick;
        window.szdictUtterance = u;
        u.onboundary = function (e) { range(e.charIndex, e.charLength || 1); };
        u.onend = function () { done(true); };
        u.onerror = function () { done(false); };
        synth.cancel();
        synth.speak(u);
        return true;
    }"""
)

private fun jsStopBook(): Unit = js("{ if (window.speechSynthesis) window.speechSynthesis.cancel(); }")

/** Books read by the browser's voices (MED-100): NeuTTS has no version for the browser. */
class WebBookSpeech : BookSpeech {
    override val voices: StateFlow<List<BookVoice>> = MutableStateFlow(emptyList())

    override suspend fun speak(sentence: String, following: List<SpokenPiece>, voice: BookVoice?, languageTag: String, speed: Float, pause: Silence, onSilence: (Int) -> Unit, onRange: (SpokenRange) -> Unit): Boolean {
        val mark = TimeSource.Monotonic.markNow()
        if (!say(sentence, languageTag, speed, onRange)) return false
        val quiet = pause.real(speed, mark.elapsedNow().inWholeMilliseconds.toInt())
        onSilence(quiet)
        delay(quiet.toLong())
        return true
    }

    private suspend fun say(sentence: String, languageTag: String, speed: Float, onRange: (SpokenRange) -> Unit): Boolean =
        suspendCancellableCoroutine { cont ->
            val started = jsSpeakBook(
                sentence, languageTag, speed * BookSpeech.SYSTEM_NORMAL,
                { at, length -> if (cont.isActive) onRange(SpokenRange(at.coerceAtMost(sentence.length), (at + length).coerceAtMost(sentence.length))) },
            ) { ok -> if (cont.isActive) cont.resume(ok) }
            if (!started && cont.isActive) cont.resume(false)
            cont.invokeOnCancellation { jsStopBook() }
        }

    override fun stop() = jsStopBook()
}

// ---- the browser's media controls ----

/*
 * A page has media controls only while it plays sound of its own, and a speech voice does not count: a silent
 * clip runs along with it.
 */
private fun jsNowPlaying(title: String, artist: String, playing: Boolean, command: (String) -> Unit): Unit = js(
    """{
        var ms = navigator.mediaSession;
        if (!ms || typeof MediaMetadata === 'undefined') return;
        if (!window.szdictSilence) {
            var rate = 8000, n = rate * 10, b = new DataView(new ArrayBuffer(44 + n));
            var put = function (o, s) { for (var i = 0; i < s.length; i++) b.setUint8(o + i, s.charCodeAt(i)); };
            put(0, 'RIFF'); b.setUint32(4, 36 + n, true); put(8, 'WAVEfmt '); b.setUint32(16, 16, true); b.setUint16(20, 1, true); b.setUint16(22, 1, true);
            b.setUint32(24, rate, true); b.setUint32(28, rate, true); b.setUint16(32, 1, true); b.setUint16(34, 8, true); put(36, 'data'); b.setUint32(40, n, true);
            for (var i = 0; i < n; i++) b.setUint8(44 + i, 128);
            window.szdictSilence = new Audio(URL.createObjectURL(new Blob([b.buffer], { type: 'audio/wav' })));
            window.szdictSilence.loop = true;
        }
        ms.metadata = new MediaMetadata({ title: title, artist: artist, album: 'SZ Dict' });
        ms.playbackState = playing ? 'playing' : 'paused';
        [['play', 'play'], ['pause', 'pause'], ['previoustrack', 'previous'], ['nexttrack', 'next']].forEach(function (a) {
            try { ms.setActionHandler(a[0], function () { command(a[1]); }); } catch (e) { }
        });
        if (playing) { var p = window.szdictSilence.play(); if (p && p.catch) p.catch(function () { }); } else window.szdictSilence.pause();
    }"""
)

private fun jsNothingPlaying(): Unit = js(
    """{
        var ms = navigator.mediaSession;
        if (window.szdictSilence) window.szdictSilence.pause();
        if (!ms) return;
        ms.metadata = null;
        ms.playbackState = 'none';
        ['play', 'pause', 'previoustrack', 'nexttrack'].forEach(function (a) { try { ms.setActionHandler(a, null); } catch (e) { } });
    }"""
)

class WebNowPlaying : NowPlaying {
    override fun show(info: NowPlaying.Info, commands: NowPlaying.Commands) = jsNowPlaying(info.title, info.subtitle, info.playing) { command ->
        when (command) {
            "play" -> commands.play()
            "pause" -> commands.pause()
            "previous" -> commands.previous()
            "next" -> commands.next()
        }
    }

    override fun clear() = jsNothingPlaying()
}
