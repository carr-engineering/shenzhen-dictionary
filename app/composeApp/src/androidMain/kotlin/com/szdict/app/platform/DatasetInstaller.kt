package com.szdict.app.platform

import android.content.Context
import android.os.ParcelFileDescriptor
import com.szdict.core.api.DictMode
import com.szdict.core.engine.PackagedDatabases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

/**
 * Makes a dictionary mode's databases available to the engine. They are uncompressed in the APK and
 * read there in place ([PackagedDatabases], DATA-146); copies that earlier versions made are deleted.
 *
 * A database that cannot be read in place (a repackaged APK that compressed it, a missing library)
 * is copied into no-backup storage instead:
 *
 * - Only what a dictionary mode opens is copied, when that mode is first opened: a Mandarin user
 *   never pays for the Cantonese dataset, and the first launch copies about half the data.
 * - A file is copied again only when its copy in the APK changed: each copy keeps the APK entry's
 *   size and CRC beside it, so an app update that leaves the data alone copies nothing.
 * - A copy is written to a temporary name and renamed, so a launch cut short never leaves a
 *   half-written database behind.
 *
 * The widget's projection and the audio clips are read from the APK in place and never copied.
 */
object DatasetInstaller {
    private const val ASSET_ROOT = "data"
    private val lock = Mutex()

    /** The files a mode opens (`DictionaryStore`): its dataset, its language model and the packs. */
    private fun files(mode: DictMode): List<String> = listOf(
        "${mode.datasetName}.db",
        "${mode.datasetName}-lm.db",
        "packs/decomposition.db",
        if (mode == DictMode.MANDARIN) "packs/sentences.db" else "packs/sentences-yue.db",
        "packs/english.db",   // English → Chinese, shared by both modes (SCHEMA `packs/english.db`)
        "packs/grammar.db",   // HSK grammar lessons, shared by both modes
    )

    private val allFiles: Set<String> get() = DictMode.entries.flatMap(::files).toSet()

    suspend fun ensureInstalled(context: Context, mode: DictMode): File = lock.withLock {
        withContext(Dispatchers.IO) {
            val root = File(context.noBackupFilesDir, "dataset")
            root.mkdirs()
            File(root, ".installed").delete()   // the whole-folder marker of earlier versions
            val copied = files(mode).filterNot { inPlace(context, root, it) }
            for (name in allFiles) {
                val file = File(root, name)
                if (PackagedDatabases.has(file.path)) deleteCopy(file)
            }
            if (copied.isNotEmpty() || allFiles.any { File(root, it).exists() }) ZipFile(context.applicationInfo.sourceDir).use { apk ->
                // A copy whose APK entry changed is stale for every mode: drop it now, so an
                // unopened mode's old data does not stay behind after an update.
                for (name in allFiles) {
                    val file = File(root, name)
                    if (file.exists() && stampOf(apk, name) != readStamp(file)) {
                        deleteCopy(file)
                    }
                }
                for (name in copied) {
                    val file = File(root, name)
                    val stamp = stampOf(apk, name) ?: continue   // not shipped in this build
                    if (file.exists() && readStamp(file) == stamp) continue
                    file.parentFile?.mkdirs()
                    val partial = File(file.parentFile, file.name + ".partial")
                    context.assets.open("$ASSET_ROOT/$name").use { input ->
                        partial.outputStream().use { input.copyTo(it, 1 shl 16) }
                    }
                    if (!partial.renameTo(file)) {
                        file.delete()
                        partial.renameTo(file)
                    }
                    stampFile(file).writeText(stamp)
                }
            }
            // Files the older whole-folder copy left that nothing opens any more.
            File(root, "mandarin-widget.json").delete()
            File(root, "cantonese-widget.json").delete()
            File(root, "packs/packs-report.json").delete()
            root
        }
    }

    /** Registers [name] to be read inside the APK; false when it is compressed there or not shipped. */
    private fun inPlace(context: Context, root: File, name: String): Boolean {
        val path = File(root, name).path
        if (PackagedDatabases.has(path)) return true
        val asset = runCatching { context.assets.openFd("$ASSET_ROOT/$name") }.getOrNull() ?: return false
        val offset = asset.startOffset
        val length = asset.length
        val descriptor = asset.parcelFileDescriptor.detachFd()   // open for the life of the process
        if (PackagedDatabases.add(path, descriptor, offset, length)) return true
        ParcelFileDescriptor.adoptFd(descriptor).close()
        return false
    }

    private fun deleteCopy(file: File) {
        file.delete()
        stampFile(file).delete()
        File(file.parentFile, file.name + ".partial").delete()
    }

    private fun stampOf(apk: ZipFile, name: String): String? =
        apk.getEntry("assets/$ASSET_ROOT/$name")?.let { "${it.size}:${it.crc}" }

    private fun stampFile(file: File) = File(file.parentFile, file.name + ".stamp")

    private fun readStamp(file: File): String? = stampFile(file).takeIf { it.exists() }?.readText()
}
