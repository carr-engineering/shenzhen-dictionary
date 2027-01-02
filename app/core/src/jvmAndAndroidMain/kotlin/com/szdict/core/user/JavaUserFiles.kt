package com.szdict.core.user

import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal class UserLock {
    private val lock = ReentrantLock()
    fun <T> hold(block: () -> T): T = lock.withLock(block)
}

object JavaUserFiles : UserFiles {
    override fun exists(path: String) = File(path).exists()
    override fun names(folder: String): List<String> = File(folder).list()?.toList().orEmpty()
    // Android's backup names the files it takes (data_extraction_rules.xml), so a folder needs no mark.
    override fun makeFolder(folder: String, backedUp: Boolean) { File(folder).mkdirs() }
    override fun move(from: String, to: String): Boolean { File(to).delete(); return File(from).renameTo(File(to)) }
    override fun copy(from: String, to: String): Boolean = runCatching { File(from).copyTo(File(to), overwrite = true) }.isSuccess
    override fun delete(path: String) { File(path).delete() }
}
