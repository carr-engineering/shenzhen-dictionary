@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.szdict.app.feature.books

import com.szdict.app.platform.runOnMain
import com.szdict.app.platform.toByteArray
import com.szdict.app.platform.toNSData
import kotlin.coroutines.resume
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileSize
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsDirectoryKey
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPresentationController
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.UIKit.presentationController
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeEPUB
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.UTTypeJSON
import platform.UniformTypeIdentifiers.UTTypePlainText
import platform.darwin.NSObject

private const val MAX_BYTES = 200 * 1024 * 1024

internal val markdownType: UTType? get() = UTType.typeWithIdentifier("net.daringfireball.markdown") ?: UTType.typeWithFilenameExtension("md")

internal fun readBookFile(url: NSURL): PickedFile? {
    val open = url.startAccessingSecurityScopedResource()
    try {
        val data = coordinated(url) { NSData.dataWithContentsOfURL(it) } ?: return null
        return if (data.length > MAX_BYTES.toULong()) null else PickedFile(url.lastPathComponent ?: "book", data.toByteArray())
    } finally {
        if (open) url.stopAccessingSecurityScopedResource()
    }
}

/** A file in iCloud Drive is fetched first; without coordination it could be read half. */
private fun <T> coordinated(url: NSURL, block: (NSURL) -> T?): T? {
    var result: T? = null
    NSFileCoordinator(filePresenter = null).coordinateReadingItemAtURL(url, options = 0uL, error = null) { at -> result = at?.let(block) }
    return result
}

/** A file opened with the app: the system put a copy into the app's Inbox, which is not kept (TXT-122). */
internal fun openBookFile(url: String): Boolean {
    val file = NSURL.URLWithString(url)?.takeIf { it.fileURL } ?: return false
    val picked = readBookFile(file)
    if (file.path?.contains("/Inbox/") == true) NSFileManager.defaultManager.removeItemAtURL(file, null)
    if (picked != null) BookInbox.offer(listOf(picked))
    return true
}

/** [scoped]: a folder the user chose, which the system opens for the app only between start and stop. */
private class UrlFolder(val url: NSURL, private val scoped: Boolean) : BookFolder {
    private val files = NSFileManager.defaultManager
    override val label: String? = if (scoped) url.lastPathComponent else null

    private suspend fun <T> use(block: () -> T): T = withContext(Dispatchers.IO) {
        val open = scoped && url.startAccessingSecurityScopedResource()
        try { block() } finally { if (open) url.stopAccessingSecurityScopedResource() }
    }

    private fun child(name: String): NSURL? = url.URLByAppendingPathComponent(name)

    override suspend fun reachable(): Boolean = use {
        if (!scoped) files.createDirectoryAtURL(url, true, null, null)
        files.contentsOfDirectoryAtURL(url, null, 0uL, null) != null
    }

    override suspend fun list(): List<String> = use {
        files.contentsOfDirectoryAtURL(url, listOf(NSURLIsDirectoryKey), 0uL, null).orEmpty().mapNotNull { it as? NSURL }.filter { !it.hasDirectoryPath }.mapNotNull { it.lastPathComponent }
    }

    override suspend fun read(name: String): ByteArray? = use {
        child(name)?.takeIf { it.path?.let(files::fileExistsAtPath) == true }?.let { at -> coordinated(at) { NSData.dataWithContentsOfURL(it) } }?.toByteArray()
    }

    override suspend fun write(name: String, bytes: ByteArray): Boolean = use {
        if (!scoped) files.createDirectoryAtURL(url, true, null, null)
        child(name)?.let { bytes.toNSData().writeToURL(it, atomically = true) } ?: false
    }

    override suspend fun delete(name: String): Boolean = use { child(name)?.let { files.removeItemAtURL(it, null) } ?: false }

    override suspend fun stamp(name: String): String? = use {
        val about = child(name)?.path?.let { files.attributesOfItemAtPath(it, null) } ?: return@use null
        val changed = about[NSFileModificationDate] as? NSDate ?: return@use null
        "${about[NSFileSize]}:${(changed.timeIntervalSince1970 * 1000).toLong()}"
    }
}

class IosBookPlatform : BookPlatform {
    private val defaults = NSUserDefaults.standardUserDefaults
    private val inside: UrlFolder by lazy {
        val support = NSFileManager.defaultManager.URLsForDirectory(NSApplicationSupportDirectory, NSUserDomainMask).first() as NSURL
        UrlFolder(support.URLByAppendingPathComponent("books", isDirectory = true)!!, scoped = false)
    }
    private var chosen: UrlFolder? = defaults.dataForKey(FOLDER)?.let { bookmark ->
        NSURL.URLByResolvingBookmarkData(bookmark, options = 0uL, relativeToURL = null, bookmarkDataIsStale = null, error = null)?.let { UrlFolder(it, scoped = true) }
    }

    override val hasUserFolders: Boolean = true
    override suspend fun folder(): BookFolder = chosen ?: inside

    private val spare: UrlFolder by lazy {
        val caches = NSFileManager.defaultManager.URLsForDirectory(NSCachesDirectory, NSUserDomainMask).first() as NSURL
        UrlFolder(caches.URLByAppendingPathComponent("books", isDirectory = true)!!, scoped = false)
    }
    override suspend fun spare(): BookFolder = spare

    /** The pickers hold their delegate weakly, so it is kept here while one is open. */
    private var delegate: NSObject? = null

    private suspend fun <T> present(turnedBack: T, make: (CancellableContinuation<T>) -> Pair<UIViewController, NSObject>): T = withContext(Dispatchers.Main) {
        val top = topController() ?: return@withContext turnedBack
        try {
            suspendCancellableCoroutine { cont ->
                val (sheet, held) = make(cont)
                delegate = held
                top.presentViewController(sheet, animated = true, completion = null)
            }
        } finally { delegate = null }
    }

    private suspend fun documents(types: List<UTType>, asCopy: Boolean, several: Boolean): List<NSURL> = present(emptyList()) { cont ->
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = types, asCopy = asCopy)
        picker.allowsMultipleSelection = several
        val held = DocumentDelegate { urls -> if (cont.isActive) cont.resume(urls) }
        picker.delegate = held
        picker to held
    }

    override suspend fun pickFolder(): BookFolder? = documents(listOf(UTTypeFolder), asCopy = false, several = false).firstOrNull()?.let { UrlFolder(it, scoped = true) }

    override suspend fun useFolder(folder: BookFolder?) {
        chosen = folder as? UrlFolder
        val url = chosen?.url
        if (url == null) { defaults.removeObjectForKey(FOLDER); return }
        val open = url.startAccessingSecurityScopedResource()
        url.bookmarkDataWithOptions(0uL, null, null, null)?.let { defaults.setObject(it, FOLDER) }
        if (open) url.stopAccessingSecurityScopedResource()
    }

    override suspend fun pickBooks(): List<PickedFile> {
        val urls = documents(listOfNotNull(UTTypeEPUB, UTTypePlainText, markdownType), asCopy = true, several = true)
        return withContext(Dispatchers.IO) { urls.mapNotNull(::readBookFile) }
    }

    override suspend fun pickData(): PickedFile? {
        val url = documents(listOf(UTTypeJSON), asCopy = true, several = false).firstOrNull() ?: return null
        return withContext(Dispatchers.IO) { readBookFile(url) }
    }

    override suspend fun pickPicture(): ByteArray? = present<NSData?>(null) { cont ->
        val configuration = PHPickerConfiguration()
        configuration.filter = PHPickerFilter.imagesFilter
        configuration.selectionLimit = 1
        val picker = PHPickerViewController(configuration = configuration)
        val held = PictureDelegate { data -> if (cont.isActive) cont.resume(data) }
        picker.delegate = held
        picker.presentationController?.delegate = held
        picker to held
    }?.toByteArray()

    override suspend fun share(name: String, bytes: ByteArray) {
        val file = NSURL.fileURLWithPath(NSTemporaryDirectory() + name.replace('/', '_'))
        if (!withContext(Dispatchers.IO) { bytes.toNSData().writeToURL(file, atomically = true) }) return
        withContext(Dispatchers.Main) {
            val top = topController() ?: return@withContext
            val sheet = UIActivityViewController(activityItems = listOf(file), applicationActivities = null)
            // On an iPad the sheet is a popover and has to point at something: the bottom middle of the window.
            sheet.popoverPresentationController?.let { popover ->
                popover.sourceView = top.view
                popover.sourceRect = top.view.bounds.useContents { CGRectMake(size.width / 2, size.height - 40, 1.0, 1.0) }
            }
            top.presentViewController(sheet, animated = true, completion = null)
        }
    }

    @Suppress("DEPRECATION")
    private fun topController(): UIViewController? {
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
        while (true) top = top.presentedViewController ?: return top
    }

    private companion object { const val FOLDER = "bookFolder" }
}

private class DocumentDelegate(private val done: (List<NSURL>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) = done(didPickDocumentsAtURLs.mapNotNull { it as? NSURL })
    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = done(emptyList())
}

private class PictureDelegate(private val done: (NSData?) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol, UIAdaptivePresentationControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        val provider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return done(null)
        provider.loadDataRepresentationForTypeIdentifier(UTTypeImage.identifier) { data, _ -> runOnMain { done(data) } }
    }
    /** Swiped away instead of closed. */
    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) = done(null)
}
