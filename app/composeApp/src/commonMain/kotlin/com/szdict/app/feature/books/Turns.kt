package com.szdict.app.feature.books

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Runs one thing at a time: the one before is cancelled and has cleaned up before the next begins, or it would switch off its sound. */
class Turns(private val scope: CoroutineScope) {
    private var last: Job? = null

    @OptIn(DelicateCoroutinesApi::class)
    fun start(block: suspend () -> Unit): Job {
        val before = last
        return scope.launch(start = CoroutineStart.ATOMIC) {
            // Also when this turn is cancelled while it waits: the one after it waits only for this one.
            withContext(NonCancellable) { before?.cancelAndJoin() }
            ensureActive()
            block()
        }.also { last = it }
    }
}
