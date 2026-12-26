package com.szdict.app.feature.books

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

class TurnsTest {
    @Test
    fun theOneBeforeCleansUpBeforeTheNextBegins() = runTest {
        val log = ArrayList<String>()
        val turns = Turns(backgroundScope)
        suspend fun turn(name: String) {
            log += "$name begins"
            try { awaitCancellation() } finally { withContext(NonCancellable) { delay(50) }; log += "$name ends" }
        }
        val a = turns.start { turn("a") }
        advanceTimeBy(10)
        a.cancel()
        val b = turns.start { turn("b") }
        advanceTimeBy(10)
        // Skipped while it still waits for the first one: it never begins, and the third waits for both.
        b.cancel()
        // Cancelled before it ran at all: no way around the wait either.
        turns.start { turn("d") }.cancel()
        turns.start { turn("c") }
        advanceTimeBy(100)
        assertEquals(listOf("a begins", "a ends", "c begins"), log)
    }
}
