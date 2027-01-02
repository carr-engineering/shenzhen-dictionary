package com.szdict.app.feature.books

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import com.szdict.app.feature.voice.ActivityTracker
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val MAX_BYTES = 200L * 1024 * 1024

/** A file another app hands over, or null when it cannot be read or is no book of a sensible size. */
internal suspend fun readPickedFile(context: Context, uri: Uri): PickedFile? = withContext(Dispatchers.IO) {
    runCatching {
        var name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        var size = -1L
        if (uri.scheme == "content") context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        if (size > MAX_BYTES) return@runCatching null
        context.contentResolver.openInputStream(uri)?.use { PickedFile(name, it.readBytes()) }
    }.getOrNull()
}

/** The space inside the app (TXT-125): private, and gone with the app. */
private class AppFolder(private val dir: File) : BookFolder {
    override val label: String? = null
    override suspend fun reachable(): Boolean = true
    override suspend fun list(): List<String> = io { dir.listFiles().orEmpty().filter { it.isFile }.map { it.name } } ?: emptyList()
    override suspend fun read(name: String): ByteArray? = io { File(dir, name).takeIf { it.isFile }?.readBytes() }
    override suspend fun write(name: String, bytes: ByteArray): Boolean = io {
        dir.mkdirs()
        val part = File(dir, "$name.part")
        part.writeBytes(bytes)
        part.renameTo(File(dir, name))
    } ?: false
    override suspend fun delete(name: String): Boolean = io { File(dir, name).delete() } ?: false
    override suspend fun stamp(name: String): String? = io { File(dir, name).takeIf { it.isFile }?.let { "${it.length()}:${it.lastModified()}" } }

    private suspend fun <T> io(block: () -> T): T? = withContext(Dispatchers.IO) { runCatching(block).getOrNull() }
}

/**
 * A folder the user chose through the system's file app (TXT-125): the app may use this folder and nothing else, no
 * permission is declared for it, and the files outlive the app.
 */
internal class TreeFolder(private val context: Context, val tree: Uri) : BookFolder {
    private val resolver = context.contentResolver
    private val root = DocumentsContract.getTreeDocumentId(tree)
    private var ids: Map<String, String>? = null

    override val label: String by lazy {
        runCatching {
            resolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, root), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: root.substringAfterLast(':').substringAfterLast('/').ifBlank { root }
    }

    private fun load(): Map<String, String>? = runCatching {
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
            buildMap { while (c.moveToNext()) if (c.getString(2) != Document.MIME_TYPE_DIR) put(c.getString(1), c.getString(0)) }
        }
    }.getOrNull().also { ids = it }

    private fun uri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
    private fun find(name: String): String? = ids?.get(name) ?: load()?.get(name)

    override suspend fun reachable(): Boolean = withContext(Dispatchers.IO) { load() != null }
    override suspend fun list(): List<String> = withContext(Dispatchers.IO) { load()?.keys?.toList().orEmpty() }
    override suspend fun read(name: String): ByteArray? = withContext(Dispatchers.IO) {
        find(name)?.let { id -> runCatching { resolver.openInputStream(uri(id))?.use { it.readBytes() } }.getOrNull() }
    }

    override suspend fun write(name: String, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val known = find(name)?.let(::uri)
            // A neutral type: the system would otherwise add an ending of its own to the name.
            val target = known ?: DocumentsContract.createDocument(resolver, uri(root), "application/octet-stream", name) ?: return@runCatching false
            resolver.openOutputStream(target, "wt")?.use { it.write(bytes) } ?: return@runCatching false
            if (known == null) ids = null
            true
        }.getOrDefault(false)
    }

    override suspend fun delete(name: String): Boolean = withContext(Dispatchers.IO) {
        val id = find(name) ?: return@withContext false
        runCatching { DocumentsContract.deleteDocument(resolver, uri(id)) }.getOrDefault(false).also { ids = null }
    }

    override suspend fun stamp(name: String): String? = withContext(Dispatchers.IO) {
        val id = find(name) ?: return@withContext null
        runCatching {
            resolver.query(uri(id), arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(1)) "${if (c.isNull(0)) -1 else c.getLong(0)}:${c.getLong(1)}" else null
            }
        }.getOrNull()
    }
}

class AndroidBookPlatform(context: Context, private val activities: ActivityTracker) : BookPlatform {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("books", Context.MODE_PRIVATE)
    private val inside = AppFolder(File(app.filesDir, "books"))
    private var chosen: TreeFolder? = prefs.getString("folder", null)?.let { TreeFolder(app, Uri.parse(it)) }
    private val requests = AtomicInteger()

    override val hasUserFolders: Boolean = true
    override suspend fun folder(): BookFolder = chosen ?: inside
    private val spare = AppFolder(File(app.cacheDir, "books"))
    override suspend fun spare(): BookFolder = spare

    private suspend fun <I, O> ask(contract: ActivityResultContract<I, O>, input: I): O? {
        val activity = activities.current ?: return null
        return suspendCancellableCoroutine { cont ->
            val launcher = activity.activityResultRegistry.register("books-${requests.incrementAndGet()}", contract) { result -> if (cont.isActive) cont.resume(result) }
            cont.invokeOnCancellation { launcher.unregister() }
            runCatching { launcher.launch(input) }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    override suspend fun pickFolder(): BookFolder? {
        val documents = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")
        val uri = ask(ActivityResultContracts.OpenDocumentTree(), documents) ?: return null
        runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }.onFailure { return null }
        return TreeFolder(app, uri)
    }

    override suspend fun useFolder(folder: BookFolder?) {
        val old = chosen
        chosen = folder as? TreeFolder
        prefs.edit().apply { chosen?.let { putString("folder", it.tree.toString()) } ?: remove("folder") }.apply()
        if (old != null && old.tree != chosen?.tree) runCatching {
            app.contentResolver.releasePersistableUriPermission(old.tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    override suspend fun pickBooks(): List<PickedFile> =
        ask(ActivityResultContracts.OpenMultipleDocuments(), arrayOf("application/epub+zip", "text/*", "application/octet-stream")).orEmpty().mapNotNull { readPickedFile(app, it) }

    // Some file apps know no type for JSON and call it a plain file.
    override suspend fun pickData(): PickedFile? = ask(ActivityResultContracts.OpenDocument(), arrayOf("application/json", "text/*", "application/octet-stream"))?.let { readPickedFile(app, it) }

    override suspend fun pickPicture(): ByteArray? =
        ask(ActivityResultContracts.PickVisualMedia(), PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))?.let { readPickedFile(app, it)?.bytes }

    override suspend fun share(name: String, bytes: ByteArray) {
        val file = withContext(Dispatchers.IO) {
            val dir = File(app.cacheDir, SHARED).apply { deleteRecursively(); mkdirs() }
            File(dir, name.replace('/', '_')).apply { writeBytes(bytes) }
        }
        val uri = Uri.Builder().scheme("content").authority(app.packageName + ".books").appendPath(file.name).build()
        val send = Intent(Intent.ACTION_SEND).setType(typeOf(name)).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(name, uri)
        runCatching { (activities.current ?: return).startActivity(Intent.createChooser(send, null)) }
    }

    companion object {
        const val SHARED = "shared-books"
        fun typeOf(name: String): String = when (name.substringAfterLast('.').lowercase()) {
            "epub" -> "application/epub+zip"
            "md", "markdown" -> "text/markdown"
            "apkg" -> "application/vnd.anki"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "csv" -> "text/csv"
            else -> "text/plain"
        }
    }
}

/** Gives the one book the user is sharing to the app they chose, read-only. */
class SharedBookProvider : ContentProvider() {
    private fun file(uri: Uri): File? = uri.lastPathSegment?.let { name -> File(File(context!!.cacheDir, AndroidBookPlatform.SHARED), File(name).name).takeIf { it.isFile } }

    override fun onCreate(): Boolean = true
    override fun getType(uri: Uri): String = AndroidBookPlatform.typeOf(uri.lastPathSegment.orEmpty())
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = file(uri)?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? {
        val file = file(uri) ?: return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            addRow(columns.map { when (it) { OpenableColumns.DISPLAY_NAME -> file.name; OpenableColumns.SIZE -> file.length(); else -> null } })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
}
