@file:OptIn(ExperimentalWasmJsInterop::class)

package com.szdict.app.platform

import com.szdict.core.api.DictMode
import com.szdict.core.user.CardAnswer
import com.szdict.core.user.OpenedWord
import com.szdict.core.user.PastSearch
import com.szdict.core.user.UserChange
import com.szdict.core.user.UserData
import com.szdict.core.user.UserStore
import com.szdict.core.user.UserWord
import com.szdict.core.user.WordKey
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * The search history in the browser's own database (USER-005): a record of its own for every search and word, so that two tabs
 * never undo what the other wrote. Nothing else is kept here: Safari deletes it after a week without a visit.
 */
class WebUserStore : UserStore {
    override val keepsLearning: Boolean get() = false

    override suspend fun load(): UserData {
        val all = jsReadAll().await<JsArray<JsString>>()
        val searches = ArrayList<PastSearch>()
        val opened = ArrayList<OpenedWord>()
        for (i in 0 until all.length) runCatching {
            val v = (Json.parseToJsonElement(all[i].toString()) as JsonArray).map { it.jsonPrimitive }
            val mode = DictMode.entries.first { it.datasetName == v[1].content }
            if (v[0].content == "s") searches += PastSearch(mode, v[2].content, v[3].long, v[4].long.toInt())
            else opened += OpenedWord(UserWord(WordKey(mode, v[2].content), v[5].content, v[6].content, v[7].content), v[3].long, v[4].long.toInt())
        }
        return UserData(searches = searches, opened = opened)
    }

    override suspend fun answers(): List<CardAnswer> = emptyList()

    override suspend fun write(changes: List<UserChange>) {
        val acts = JsArray<JsString>()
        fun put(key: String, vararg values: Any) { acts[acts.length] = key.toJsString(); acts[acts.length] = JsonArray(values.map { if (it is Number) JsonPrimitive(it) else JsonPrimitive("$it") }).toString().toJsString() }
        // A blank value deletes, and a blank key deletes everything.
        fun drop(key: String) { acts[acts.length] = key.toJsString(); acts[acts.length] = "".toJsString() }
        for (c in changes) when (c) {
            is UserChange.PutSearch -> c.search.let { put("s|${it.mode.datasetName}|${it.text}", "s", it.mode.datasetName, it.text, it.at, it.times) }
            is UserChange.DropSearch -> drop("s|${c.mode.datasetName}|${c.text}")
            is UserChange.PutOpened -> c.opened.let { o -> put("w|${o.word.mode.datasetName}|${o.word.key.key}", "w", o.word.mode.datasetName, o.word.key.key, o.at, o.times, o.word.traditional, o.word.simplified, o.word.reading) }
            is UserChange.DropOpened -> drop("w|${c.word.mode.datasetName}|${c.word.key}")
            UserChange.ClearHistory, UserChange.ClearAll -> drop("")
            else -> {}
        }
        if (acts.length > 0) jsWriteAll(acts).await<JsAny?>()
    }
}

private fun jsReadAll(): Promise<JsArray<JsString>> = js(
    """new Promise(function (resolve, reject) {
        var open = indexedDB.open('szdict-user', 1);
        open.onupgradeneeded = function () { open.result.createObjectStore('history'); };
        open.onerror = function () { reject(open.error); };
        open.onsuccess = function () {
            var db = open.result, tx = db.transaction('history', 'readonly'), all = tx.objectStore('history').getAll();
            tx.oncomplete = function () { db.close(); resolve(all.result || []); };
            tx.onabort = tx.onerror = function () { db.close(); reject(tx.error); };
        };
    })"""
)

private fun jsWriteAll(acts: JsArray<JsString>): Promise<JsAny?> = js(
    """new Promise(function (resolve, reject) {
        var open = indexedDB.open('szdict-user', 1);
        open.onupgradeneeded = function () { open.result.createObjectStore('history'); };
        open.onerror = function () { reject(open.error); };
        open.onsuccess = function () {
            var db = open.result, tx = db.transaction('history', 'readwrite'), store = tx.objectStore('history');
            for (var i = 0; i < acts.length; i += 2) {
                if (acts[i] === '') store.clear();
                else if (acts[i + 1] === '') store.delete(acts[i]);
                else store.put(acts[i + 1], acts[i]);
            }
            tx.oncomplete = function () { db.close(); resolve(null); };
            tx.onabort = tx.onerror = function () { db.close(); reject(tx.error); };
        };
    })"""
)
