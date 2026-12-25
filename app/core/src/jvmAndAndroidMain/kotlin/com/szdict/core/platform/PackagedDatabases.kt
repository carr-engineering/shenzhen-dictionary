package com.szdict.core.engine

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import androidx.sqlite.driver.bundled.SQLITE_OPEN_URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Databases read in place inside another file: on Android the dictionaries stay uncompressed in the
 * APK and are never copied out (DATA-146). The engine keeps using ordinary paths; a path registered
 * here opens through the read-only `packaged` file layer of `cpp/packaged_db.c`.
 */
object PackagedDatabases {
    private val uris = ConcurrentHashMap<String, String>()

    /** The file layer, once per process; false where its library is missing. */
    private val loaded: Boolean by lazy {
        runCatching {
            BundledSQLiteDriver().apply { addExtension("libpackageddb.so", "sqlite3_packageddb_init") }.open(":memory:").close()
        }.isSuccess
    }

    fun has(path: String): Boolean = uris.containsKey(path)

    /**
     * Serves [path] from [length] bytes at [offset] of the open descriptor [fd], which must then stay
     * open as long as the process runs. False, and nothing registered, when it cannot be read there.
     */
    fun add(path: String, fd: Int, offset: Long, length: Long): Boolean {
        if (!loaded) return false
        val uri = "file:${path.substringAfterLast('/')}?vfs=packaged&fd=$fd&offset=$offset&length=$length&immutable=1"
        val readable = runCatching {
            open(uri).let { db ->
                try {
                    db.prepare("SELECT count(*) FROM sqlite_master").let { s ->
                        try { s.step() && s.getLong(0) > 0 } finally { s.close() }
                    }
                } finally { db.close() }
            }
        }.getOrDefault(false)
        if (readable) uris[path] = uri
        return readable
    }

    internal fun openOrNull(path: String): SQLiteConnection? = uris[path]?.let(::open)

    private fun open(uri: String): SQLiteConnection = driver.open(uri, SQLITE_OPEN_READONLY or SQLITE_OPEN_URI)
}
