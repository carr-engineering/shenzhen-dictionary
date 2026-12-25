@file:JsModule("./skiko.mjs")
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.szdict.app.platform

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.Promise

/** Skia's own WebAssembly module, whose memory [fetchFont] writes to; Skiko loads it before Compose starts. */
internal external val awaitSkiko: Promise<JsAny>
