package com.szdict.app.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

/**
 * SET-065: a short trace of what the widget's speaker button did (`Documents/widget-audio.log`, the
 * last [MAX_LINES] lines), so a tap that made no sound can be traced afterwards from the device.
 * Plain text, no word content beyond the reading; never leaves the device.
 */
@OptIn(ExperimentalForeignApi::class)
object WidgetAudioLog {
    private const val MAX_LINES = 400
    private val formatter = NSDateFormatter().apply { dateFormat = "yyyy-MM-dd HH:mm:ss.SSS" }

    private val path: String? by lazy {
        val dir = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).firstOrNull()
        (dir as? platform.Foundation.NSURL)?.path?.let { "$it/widget-audio.log" }
    }

    fun line(text: String) = runOnMain {
        val file = path ?: return@runOnMain
        val old = NSString.stringWithContentsOfFile(file, NSUTF8StringEncoding, null) ?: ""
        val lines = (old.split('\n').filter { it.isNotEmpty() } + "${formatter.stringFromDate(NSDate())} $text").takeLast(MAX_LINES)
        @Suppress("CAST_NEVER_SUCCEEDS")
        (lines.joinToString("\n", postfix = "\n") as NSString).writeToFile(file, atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }
}
