package com.szdict.app.feature.books.format

/** The files the library takes (TXT-110). The type is decided by what is in the file; the name only helps with text. */
object BookFormats {
    const val MAX_BYTES = 200L shl 20
    val extensions = listOf("epub", "md", "markdown", "txt", "text")
    private val KINDLE = setOf("mobi", "azw", "azw3", "azw4", "kfx", "prc")

    /** Reads [bytes], or says with a [BookException] why it cannot. Nothing is saved before this succeeds (TXT-113). */
    suspend fun read(bytes: ByteArray, fileName: String): BookContent {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        if (bytes.isEmpty()) throw BookException(BookProblem.EMPTY)
        if (bytes.size > MAX_BYTES) throw BookException(BookProblem.TOO_LARGE)
        if (startsWith(bytes, 0, "%PDF")) throw BookException(BookProblem.PDF)
        if (extension in KINDLE || startsWith(bytes, 60, "BOOKMOBI")) throw BookException(BookProblem.LOCKED_KINDLE)
        val content = try {
            if (startsWith(bytes, 0, "PK\u0003\u0004")) {
                val zip = Zip.open(bytes) ?: throw BookException(BookProblem.DAMAGED)
                if ("META-INF/container.xml" !in zip.names) throw BookException(BookProblem.UNSUPPORTED)
                Epub.read(zip)
            } else {
                if (binary(bytes)) throw BookException(BookProblem.UNSUPPORTED)
                val text = decodeText(bytes)
                if (extension == "md" || extension == "markdown") Markdown.read(text) else PlainText.read(text, fileName)
            }
        } catch (e: BookException) {
            throw e
        } catch (e: IndexOutOfBoundsException) {
            throw BookException(BookProblem.DAMAGED, e)
        } catch (e: IllegalArgumentException) {
            throw BookException(BookProblem.DAMAGED, e)
        }
        if (content.chapters.isEmpty()) throw BookException(BookProblem.EMPTY)
        val name = fileName.substringBeforeLast('.').replace('_', ' ').trim()
        return if (content.title.isNotBlank()) content
        else BookContent(name, content.author, content.chapters, content.notes, content.cover, content.image, content.contents, content.coverPath)
    }

    /** The cover picture alone, without reading the text. */
    fun cover(bytes: ByteArray): ByteArray? = if (!startsWith(bytes, 0, "PK\u0003\u0004")) null else Zip.open(bytes)?.let { runCatching { Epub.cover(it) }.getOrNull() }

    private fun startsWith(bytes: ByteArray, at: Int, mark: String) =
        bytes.size >= at + mark.length && mark.indices.all { bytes[at + it].toInt() == mark[it].code }

    /** Zero bytes do not occur in text, except in UTF-16, which begins with a mark. */
    private fun binary(bytes: ByteArray): Boolean {
        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) + (bytes[1].toInt() and 0xFF) == 0xFF + 0xFE) return false
        for (i in 0 until minOf(bytes.size, 4096)) if (bytes[i].toInt() == 0) return true
        return false
    }
}
