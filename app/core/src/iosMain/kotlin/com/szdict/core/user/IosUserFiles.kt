@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.szdict.core.user

import platform.Foundation.NSFileManager
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey

internal class UserLock {
    private val lock = NSRecursiveLock()
    fun <T> hold(block: () -> T): T {
        lock.lock()
        try { return block() } finally { lock.unlock() }
    }
}

object IosUserFiles : UserFiles {
    private val manager get() = NSFileManager.defaultManager

    override fun exists(path: String) = manager.fileExistsAtPath(path)
    override fun names(folder: String): List<String> = manager.contentsOfDirectoryAtPath(folder, null)?.filterIsInstance<String>().orEmpty()
    override fun makeFolder(folder: String, backedUp: Boolean) {
        manager.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)
        if (!backedUp) NSURL.fileURLWithPath(folder).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
    }
    override fun move(from: String, to: String): Boolean { delete(to); return manager.moveItemAtPath(from, to, null) }
    override fun copy(from: String, to: String): Boolean { delete(to); return manager.copyItemAtPath(from, to, null) }
    override fun delete(path: String) { manager.removeItemAtPath(path, null) }
}
