@file:OptIn(ExperimentalWasmJsInterop::class)

package com.szdict.core.web

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.Worker
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop

/**
 * SQLite in the store worker (ARCH-026), read-only and built for speed: a statement is prepared and
 * run in one request, and all its rows come back as one string that Kotlin reads character by
 * character ([Rows]). The `androidx.sqlite` web driver answers with a JavaScript array per row, where
 * every cell costs three calls out of WebAssembly and every byte of a blob one more; for a search
 * that reads a thousand rows this was a large part of its time.
 *
 * Requests: `{ id, data: { cmd: "open", fileName } }` → `{ databaseId }`, and
 * `{ id, data: { cmd: "query", databaseId, statement, sql?, bindings } }` → `{ rows, columns, text }`.
 * The page numbers its statements; `sql` goes with the first run of each.
 */
internal class StoreWorkerDriver(private val worker: Worker) : SQLiteDriver {
    private val waiting = HashMap<Int, (JsAny?, String?) -> Unit>()
    private var nextId = 0

    init {
        jsListen(worker) { id, data, error -> waiting.remove(id)?.invoke(data, error) }
        jsListenErrors(worker) { message ->
            val all = waiting.values.toList()
            waiting.clear()
            all.forEach { it(null, message) }
        }
    }

    override suspend fun open(fileName: String): SQLiteConnection =
        Connection(jsDatabaseId(request { id -> jsPostOpen(worker, id, fileName) }))

    private suspend fun request(post: (Int) -> Unit): JsAny = suspendCancellableCoroutine { continuation ->
        val id = nextId++
        waiting[id] = { data, error ->
            if (error != null) continuation.resumeWithException(SQLiteException(error)) else continuation.resume(data!!)
        }
        continuation.invokeOnCancellation { waiting.remove(id) }
        post(id)
    }

    private inner class Connection(private val databaseId: Int) : SQLiteConnection {
        private var statements = 0

        override fun inTransaction(): Boolean = false
        override suspend fun prepare(sql: String): SQLiteStatement = Statement(databaseId, statements++, sql)
        override fun close() = jsPostClose(worker, nextId++, databaseId)
    }

    private inner class Statement(private val databaseId: Int, private val number: Int, private val sql: String) : SQLiteStatement {
        private var bindings = jsArray()
        private var sent = false
        private var rows: Rows? = null

        override fun bindBlob(index: Int, value: ByteArray) {
            val bytes = jsBytes(value.size)
            for (i in value.indices) jsSetByte(bytes, i, value[i].toInt())
            jsBind(bindings, index - 1, bytes)
        }
        override fun bindDouble(index: Int, value: Double) = jsBind(bindings, index - 1, value.toJsNumber())
        override fun bindLong(index: Int, value: Long) =
            jsBind(bindings, index - 1, if (value in -MAX_SAFE..MAX_SAFE) value.toDouble().toJsNumber() else value.toJsBigInt())
        override fun bindText(index: Int, value: String) = jsBind(bindings, index - 1, value.toJsString())
        override fun bindNull(index: Int) = jsBind(bindings, index - 1, null)

        override suspend fun step(): Boolean {
            val current = rows ?: run {
                val answer = request { id -> jsPostQuery(worker, id, databaseId, number, if (sent) null else sql, bindings) }
                sent = true
                Rows(jsText(answer), jsRows(answer), jsColumns(answer)).also { rows = it }
            }
            return current.next()
        }

        private fun row(): Rows = rows ?: throw SQLiteException("no row")
        override fun getBlob(index: Int): ByteArray = row().blob(index)
        override fun getDouble(index: Int): Double = row().double(index)
        override fun getLong(index: Int): Long = row().long(index)
        override fun getText(index: Int): String = row().text(index)
        override fun isNull(index: Int): Boolean = row().isNull(index)
        override fun getColumnCount(): Int = row().columns
        override fun getColumnName(index: Int): String = throw SQLiteException("column names are not sent")
        override fun getColumnType(index: Int): Int = row().type(index)

        override fun reset() {
            rows = null
        }
        override fun clearBindings() {
            bindings = jsArray()
        }
        /** Statements live as long as their connection. */
        override fun close() = reset()
    }

    private companion object {
        const val MAX_SAFE = 9007199254740991L
    }
}

/**
 * The rows of an answer (sqlite-worker.js, `encodeRows`): the cells one after another, each a kind
 * character and its value in 16-bit units.
 */
internal class Rows(private val data: String, private val count: Int, val columns: Int) {
    private val cells = IntArray(columns)
    private var row = 0
    private var at = 0

    fun next(): Boolean {
        if (row == count) return false
        row++
        var p = at
        for (c in 0 until columns) {
            cells[c] = p
            p += when (data[p].code) {
                NULL -> 1
                SMALL -> 2
                INT -> 3
                LONG, DOUBLE -> 5
                TEXT -> 3 + int(p + 1)
                else -> 3 + (int(p + 1) + 1) / 2
            }
        }
        at = p
        return true
    }

    private fun int(p: Int): Int = (data[p].code shl 16) or data[p + 1].code
    private fun wide(p: Int): Long = (int(p).toLong() shl 32) or (int(p + 2).toLong() and 0xFFFFFFFFL)

    fun isNull(column: Int): Boolean = data[cells[column]].code == NULL

    fun long(column: Int): Long {
        val p = cells[column]
        return when (data[p].code) {
            NULL -> 0
            SMALL -> data[p + 1].code.toLong()
            INT -> int(p + 1).toLong()
            LONG -> wide(p + 1)
            DOUBLE -> Double.fromBits(wide(p + 1)).toLong()
            else -> text(column).toLongOrNull() ?: 0
        }
    }

    fun double(column: Int): Double {
        val p = cells[column]
        return if (data[p].code == DOUBLE) Double.fromBits(wide(p + 1)) else long(column).toDouble()
    }

    fun text(column: Int): String {
        val p = cells[column]
        return when (data[p].code) {
            NULL -> ""
            TEXT -> data.substring(p + 3, p + 3 + int(p + 1))
            BLOB -> blob(column).decodeToString()
            DOUBLE -> double(column).toString()
            else -> long(column).toString()
        }
    }

    fun blob(column: Int): ByteArray {
        val p = cells[column]
        if (data[p].code != BLOB) return if (data[p].code == NULL) ByteArray(0) else text(column).encodeToByteArray()
        val out = ByteArray(int(p + 1))
        var q = p + 3
        var i = 0
        while (i + 1 < out.size) {
            val pair = data[q++].code
            out[i++] = pair.toByte()
            out[i++] = (pair ushr 8).toByte()
        }
        if (i < out.size) out[i] = data[q].code.toByte()
        return out
    }

    /** `SQLITE_INTEGER` 1, `SQLITE_FLOAT` 2, `SQLITE_TEXT` 3, `SQLITE_BLOB` 4, `SQLITE_NULL` 5. */
    fun type(column: Int): Int = when (data[cells[column]].code) {
        NULL -> 5
        DOUBLE -> 2
        TEXT -> 3
        BLOB -> 4
        else -> 1
    }

    private companion object {
        const val NULL = 0
        const val SMALL = 1
        const val INT = 2
        const val LONG = 3
        const val DOUBLE = 4
        const val TEXT = 5
        const val BLOB = 6
    }
}

private fun jsListen(worker: Worker, onAnswer: (Int, JsAny?, String?) -> Unit): Unit = js(
    """{
        worker.addEventListener('message', (event) => {
            const m = event.data;
            if (m && m.id >= 0) onAnswer(m.id, m.data === undefined ? null : m.data, m.error === undefined ? null : m.error);
        });
    }""",
)
private fun jsListenErrors(worker: Worker, onError: (String) -> Unit): Unit =
    js("{ worker.addEventListener('error', (event) => onError(String((event && event.message) || 'the store worker failed'))); }")
private fun jsPostOpen(worker: Worker, id: Int, fileName: String): Unit = js("{ worker.postMessage({ id, data: { cmd: 'open', fileName } }); }")
private fun jsPostQuery(worker: Worker, id: Int, databaseId: Int, statement: Int, sql: String?, bindings: JsAny): Unit =
    js("{ worker.postMessage({ id, data: { cmd: 'query', databaseId, statement, sql, bindings } }); }")
private fun jsPostClose(worker: Worker, id: Int, databaseId: Int): Unit = js("{ worker.postMessage({ id, data: { cmd: 'close', databaseId } }); }")
private fun jsDatabaseId(answer: JsAny): Int = js("answer.databaseId")
private fun jsText(answer: JsAny): String = js("answer.text")
private fun jsRows(answer: JsAny): Int = js("answer.rows")
private fun jsColumns(answer: JsAny): Int = js("answer.columns")
private fun jsArray(): JsAny = js("[]")
private fun jsBytes(size: Int): JsAny = js("new Uint8Array(size)")
private fun jsSetByte(bytes: JsAny, index: Int, value: Int): Unit = js("{ bytes[index] = value; }")
private fun jsBind(bindings: JsAny, index: Int, value: JsAny?): Unit = js("{ bindings[index] = value; }")
