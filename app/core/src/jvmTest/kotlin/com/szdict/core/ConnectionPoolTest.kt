package com.szdict.core

import com.szdict.core.store.Db
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull

class ConnectionPoolTest {
    /**
     * A search that is cancelled just as it is handed the connection must give it back. On the Web a
     * dictionary has one connection: with it lost, every later search waited for ever.
     */
    @Test
    fun aCancelledWaiterGivesTheConnectionBack() {
        val file = File.createTempFile("pool", ".db").also { it.delete() }
        java.nio.file.Files.write(file.toPath(), ByteArray(0))
        try {
            runBlocking {
                val db = Db.open(file.absolutePath, 1)
                repeat(20) {
                    // The waiter is resumed when the holder leaves, and cancelled before it runs.
                    lateinit var waiter: kotlinx.coroutines.Job
                    val holder = launch(start = CoroutineStart.UNDISPATCHED) { db.use { yield(); yield() }; waiter.cancel() }
                    waiter = launch(start = CoroutineStart.UNDISPATCHED) { db.use { } }
                    holder.join()
                    waiter.join()
                    assertNotNull(withTimeoutOrNull(2000) { db.use { true } }, "the connection was lost")
                }
                db.close()
            }
        } finally {
            file.delete()
        }
    }
}
