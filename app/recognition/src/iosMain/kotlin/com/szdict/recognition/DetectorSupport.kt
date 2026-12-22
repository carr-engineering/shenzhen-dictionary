@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.szdict.recognition

import com.szdict.recognition.ocr2.DetectorEngines
import com.szdict.recognition.ocr2.TextEngineRecords
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSBundle
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSLog
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

internal fun makeDirectories(path: String) {
    check(NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)) { "Cannot create $path" }
}

/**
 * The detector on Core ML besides the CPU, with its records and compiled models in the caches
 * directory. Both belong to one version of the app and the system: ONNX Runtime does not notice that a
 * compiled model is out of date, so another version starts with an empty directory. Null when there is
 * no place to keep them; the CPU then does all the work.
 */
internal fun detectorEngines(model: String): DetectorEngines? {
    val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).firstOrNull() as? String ?: return null
    val directory = "$caches/ocr-coreml"
    val file = "$directory/engines.txt"
    val version = listOf(
        NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion"),
        NSProcessInfo.processInfo.operatingSystemVersionString,
    ).joinToString(" ")
    return try {
        var saved = NSString.stringWithContentsOfFile(file, NSUTF8StringEncoding, null)
        if (saved?.lines()?.firstOrNull() != version) {
            NSFileManager.defaultManager.removeItemAtPath(directory, null)
            saved = null
        }
        makeDirectories(directory)
        val records = TextEngineRecords(version, saved) { text ->
            @Suppress("CAST_NEVER_SUCCEEDS")
            NSString.create(string = text).writeToFile(file, true, NSUTF8StringEncoding, null)
        }
        if (saved == null) records.set("coreml", null)
        DetectorEngines(listOf(CoreMlDetector(model, directory)), records, log = { NSLog("OCR detector: $it".replace("%", "%%")) })
    } catch (e: Exception) {
        null
    }
}
