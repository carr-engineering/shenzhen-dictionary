@file:OptIn(ExperimentalWasmJsInterop::class)

package com.szdict.app.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.js.ExperimentalWasmJsInterop

private fun jsReducedMotion(): JsAny = js("window.matchMedia('(prefers-reduced-motion: reduce)')")
private fun jsMatches(query: JsAny): Boolean = js("query.matches")
private fun jsListen(query: JsAny, onChange: () -> Unit): JsAny =
    js("(function () { var f = function () { onChange(); }; query.addEventListener('change', f); return f; })()")
private fun jsUnlisten(query: JsAny, listener: JsAny): Unit = js("{ query.removeEventListener('change', listener); }")

@Composable
internal actual fun systemReducesMotion(): Boolean {
    val query = remember { jsReducedMotion() }
    var reduced by remember { mutableStateOf(jsMatches(query)) }
    DisposableEffect(query) {
        val listener = jsListen(query) { reduced = jsMatches(query) }
        onDispose { jsUnlisten(query, listener) }
    }
    return reduced
}
