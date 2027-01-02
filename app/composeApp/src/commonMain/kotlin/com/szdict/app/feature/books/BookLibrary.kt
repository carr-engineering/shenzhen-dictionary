package com.szdict.app.feature.books

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.szdict.app.AppEnv
import com.szdict.app.AppSession
import com.szdict.app.user.DataFile
import com.szdict.app.user.mark
import com.szdict.app.user.withPlace
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.BookException
import com.szdict.app.feature.books.format.BookFormats
import com.szdict.app.feature.books.format.BookProblem
import com.szdict.app.feature.books.format.PreparedBook
import com.szdict.app.feature.books.format.Sections
import com.szdict.app.feature.books.format.placeAt
import com.szdict.app.feature.books.format.position
import com.szdict.app.feature.books.format.Zip
import com.szdict.app.feature.books.format.looksChinese
import com.szdict.app.feature.books.format.texts
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.core.api.DictMode
import com.szdict.core.api.SegmentationMode
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A readable file that is not in the library yet: what the "Add this book?" page shows (TXT-121). */
class NewBook(val file: PickedFile, val content: BookContent, val record: BookRecord)

/** The user's books (TXT-120…TXT-126): one per app, shared by the reading page, the library page and the reader. */
class BookLibrary(private val session: AppSession) {
    private val env: AppEnv = session.env
    private val platform: BookPlatform? = env.service(BookPlatform.KEY)
    private val mutex = Mutex()

    /** Every book, in no particular order. */
    val books = mutableStateListOf<BookRecord>()
    var loaded by mutableStateOf(false)
        private set
    /** The folder the user chose, or null. */
    var folderLabel by mutableStateOf<String?>(null)
        private set
    /** The chosen folder is gone; the books in it cannot be shown. */
    var folderMissing by mutableStateOf(false)
        private set
    val canChooseFolder: Boolean get() = platform?.hasUserFolders == true

    /** Read, not added yet: its page is open. */
    var pending by mutableStateOf<NewBook?>(null)
        private set
    /** Files are being read. */
    var adding by mutableStateOf(false)
        private set
    /** Why a file was not added. */
    var problem by mutableStateOf<AddProblem?>(null)

    class AddProblem(val fileName: String, val problem: BookProblem)

    /** Sample books taken out of the library, with their places: they can be brought back (TXT-126). */
    val removedSamples: SnapshotStateList<BookRecord> = mutableStateListOf()
    private var saveJob: Job? = null

    /** Books read lately first, then the newest ones. */
    val recent: List<BookRecord> get() = books.sortedWith(compareByDescending<BookRecord> { maxOf(it.opened, it.added) }.thenBy { BookSamples.rank(it.file) }.thenBy { it.file })

    fun load() {
        if (loaded) return
        session.scope.launch { mutex.withLock { if (!loaded) reload() } }
    }

    private suspend fun reload() {
        val folder = platform?.folder()
        folderLabel = folder?.label
        folderMissing = folder != null && !folder.reachable()
        val library = LibraryJson.read(if (folderMissing) null else folder?.read(LIBRARY_FILE)?.decodeToString())
        val names = if (folderMissing) emptyList() else folder?.list().orEmpty()
        val known = library.books.filter { if (it.isSample) it.file !in library.hiddenSamples else it.file in names }
        val samples = BookSamples.all.filter { s -> s.file !in library.hiddenSamples && known.none { it.file == s.file } }
        removedSamples.clear()
        removedSamples += BookSamples.all.filter { it.file in library.hiddenSamples }.map { s -> library.books.firstOrNull { it.file == s.file } ?: s }
        books.clear()
        books += known + samples
        loaded = true
        // Books copied into the folder by hand, or left there without the list.
        val unknown = names.filter { n -> n.substringAfterLast('.', "").lowercase() in BookFormats.extensions && known.none { it.file == n } }
        if (folder != null && unknown.isNotEmpty()) session.scope.launch {
            for (name in unknown) {
                val bytes = folder.read(name) ?: continue
                val book = runCatching { inspect(PickedFile(name, bytes)) }.getOrNull() ?: continue
                if (books.none { it.file == name }) books += book.record.copy(file = name)
                prepare(name, book.content)
            }
            save()
        }
        if (!folderMissing) session.scope.launch {
            // Copies of books that were taken away while the app was closed.
            val spare = platform?.spare() ?: return@launch
            for (name in spare.list()) if (name.endsWith(PREPARED) && name.removeSuffix(PREPARED) !in names) spare.delete(name)
        }
    }

    /** Reads [file] and works out its details. Throws [BookException]; nothing is saved. */
    private suspend fun inspect(file: PickedFile): NewBook {
        val content = withContext(Dispatchers.Default) { BookFormats.read(file.bytes, file.name) }
        val sample = withContext(Dispatchers.Default) { sampleOf(content, SAMPLE_LENGTH, SAMPLE_PLACES) }
        val chinese = looksChinese(sample)
        val source = if (!chinese) null else runCatching { ScriptConverters.get(env).detect(sample.take(6_000)).variant }.getOrNull()
        val print = withContext(Dispatchers.Default) { fingerprint(file.bytes) }
        val colors = content.cover?.let { coverColors(it) }.orEmpty()
        val record = BookRecord(
            file = file.name,
            title = content.title.ifBlank { file.name.substringBeforeLast('.') },
            author = content.author,
            chinese = chinese,
            cover = if (content.cover != null && colors.isNotEmpty()) CoverKind.FILE else CoverKind.TITLE,
            color = colors.firstOrNull() ?: COVER_COLORS[((print % COVER_COLORS.size) + COVER_COLORS.size).toInt() % COVER_COLORS.size],
            source = source,
            levels = if (chinese) levelsOf(sample) else emptyList(),
            fingerprint = print,
        )
        // A text without chapters gets sections (TXT-150); the page that adds it offers other lengths.
        return NewBook(file, content, if (Sections.canCut(content)) record.copy(section = Sections.STANDARD) else record)
    }

    /** Words of each HSK level in [text]: 1–6, 7–9 and the ones outside HSK (TXT-122). */
    private suspend fun levelsOf(text: String): List<Int> = try {
        val counts = IntArray(8)
        // The syllabus lists simplified words of Mandarin, whichever mode the app is in.
        val dictionary = session.dictionary(DictMode.MANDARIN)
        for (part in text.split('\n')) {
            if (part.isBlank()) continue
            for (s in dictionary.analyse(part, SegmentationMode.HANZI).segments) {
                if (!s.matched && part.substring(s.start, s.end).none { it in '㐀'..'鿿' }) continue
                val level = s.hskLevel
                counts[if (level == null) 7 else level.coerceIn(1, 7) - 1]++
            }
        }
        if (counts.sum() == 0) emptyList() else counts.toList()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    // ---- adding ----

    /** Lets the user pick files and adds them. */
    fun pick() {
        val p = platform ?: return
        session.scope.launch { runCatching { p.pickBooks() }.getOrDefault(emptyList()).let(::add) }
    }

    /**
     * One file opens the "Add this book?" page; several are added at once with what was recognised. Files that
     * cannot be opened are told apart before anything is saved (TXT-113).
     */
    fun add(files: List<PickedFile>) {
        if (files.isEmpty()) return
        session.scope.launch {
            adding = true
            problem = null
            // A browser reads the file on the thread that draws: the page says so first.
            delay(60)
            try {
                mutex.withLock { if (!loaded) reload() }
                var last: BookRecord? = null
                for (file in files) {
                    val book = try {
                        inspect(file)
                    } catch (e: BookException) {
                        problem = AddProblem(file.name, e.problem)
                        continue
                    }
                    val same = books.firstOrNull { it.fingerprint == book.record.fingerprint && it.fingerprint != 0L }
                    if (same != null) { last = same; if (files.size == 1) session.showNotice("This book is already in your library"); continue }
                    if (files.size == 1) { pending = book; session.openBookDetails(null); return@launch }
                    last = store(book, book.record, null)
                }
                if (files.size > 1 && last != null) session.showNotice("Books added")
            } finally {
                adding = false
            }
        }
    }

    fun dismissPending() { pending = null }

    /** Saves the book of the "Add this book?" page as [record] and returns it to [then]. */
    fun confirm(book: NewBook, record: BookRecord, picture: ByteArray?, then: (BookRecord) -> Unit) {
        session.scope.launch {
            adding = true
            try {
                val stored = store(book, record, picture)
                if (stored == null) { problem = AddProblem(book.file.name, BookProblem.TOO_LARGE); return@launch }
                pending = null
                then(stored)
            } finally {
                adding = false
            }
        }
    }

    private suspend fun store(book: NewBook, record: BookRecord, picture: ByteArray?): BookRecord? = mutex.withLock {
        val folder = platform?.folder() ?: return null
        val taken = folder.list() + books.map { it.file }
        val wanted = record.title.take(60).ifBlank { "book" } + "." + book.file.name.substringAfterLast('.', "").lowercase().takeIf { it in BookFormats.extensions }.let { it ?: if (book.content.cover != null) "epub" else "txt" }
        val name = freeFileName(wanted, taken)
        if (!folder.write(name, book.file.bytes)) return null
        if (picture != null) folder.write(pictureName(name), picture)
        val stored = placed(record.copy(file = name, added = now()))
        books += stored
        saveNow()
        BookCovers.forget(name)
        // It is usually opened next.
        lastContent = name to Sections.cut(book.content, stored.section)
        prepare(name, book.content)
        stored
    }

    /** USER-010: takes over where the user was in the books of an imported file; a book that is not here yet gets its place when it is added. */
    suspend fun takePlaces(places: List<com.szdict.core.user.BookPlace>) {
        val byMark = places.associateBy { it.fingerprint }
        for (b in books.toList()) byMark[b.mark]?.let { p -> update(b.file) { it.withPlace(p) } }
        val here = books.mapTo(HashSet()) { it.mark }
        val waiting = places.filter { it.fingerprint !in here }
        if (waiting.isEmpty()) return
        val folder = platform?.folder() ?: return
        val old = DataFile.decodePlaces(folder.read(PLACES_FILE)?.decodeToString()).filter { o -> waiting.none { it.fingerprint == o.fingerprint } }
        folder.write(PLACES_FILE, DataFile.encodePlaces(old + waiting).encodeToByteArray())
    }

    private suspend fun placed(book: BookRecord): BookRecord =
        DataFile.decodePlaces(platform?.folder()?.read(PLACES_FILE)?.decodeToString()).firstOrNull { it.fingerprint == book.mark }?.let(book::withPlace) ?: book

    // ---- changing ----

    fun find(file: String): BookRecord? = books.firstOrNull { it.file == file }

    fun update(file: String, change: (BookRecord) -> BookRecord) {
        val i = books.indexOfFirst { it.file == file }
        if (i < 0) return
        val new = change(books[i]).copy(file = file)
        if (new == books[i]) return
        books[i] = new
        saveSoon()
    }

    /** Counts the words of a book that was never counted (the samples), for its sheet. */
    suspend fun countWords(file: String) {
        val book = find(file) ?: return
        if (!book.chinese || book.levels.isNotEmpty()) return
        val content = content(file) ?: return
        val levels = levelsOf(withContext(Dispatchers.Default) { sampleOf(content, SAMPLE_LENGTH, SAMPLE_PLACES) })
        if (levels.isNotEmpty()) update(file) { it.copy(levels = levels) }
    }

    private var studyJob: Job? = null
    private val studyTried = HashSet<String>()

    /** Counts the words to study of the books that were never counted (TXT-146), one book at a time and once each. */
    fun countWordsToStudy() {
        if (studyJob?.isActive == true) return
        studyJob = session.scope.launch {
            while (true) {
                val next = recent.firstOrNull { it.chinese && it.repeated.isEmpty() && it.file !in studyTried } ?: break
                studyTried += next.file
                BookStudy.count(session, next.file)
            }
        }
    }

    fun setPicture(file: String, picture: ByteArray) {
        session.scope.launch {
            platform?.folder()?.write(pictureName(file.replace(':', '_')), picture)
            BookCovers.forget(file)
            update(file) { it.copy(cover = CoverKind.PICTURE) }
            coverVersion++
        }
    }

    /** Changes when a cover picture was replaced under the same name. */
    var coverVersion by mutableStateOf(0)
        private set

    /** Takes a sample out of the library. It is part of the app, so nothing is deleted and its place is kept. */
    fun removeSample(file: String) {
        val book = find(file)?.takeIf { it.isSample } ?: return
        books.remove(book)
        removedSamples += book
        save()
    }

    fun restoreSamples() {
        books += removedSamples
        removedSamples.clear()
        save()
    }

    fun delete(file: String) {
        val book = find(file) ?: return
        if (book.isSample) return removeSample(file)
        books.remove(book)
        BookCovers.forget(file)
        session.scope.launch {
            mutex.withLock {
                val folder = platform?.folder()
                folder?.delete(file)
                if (book.cover == CoverKind.PICTURE) folder?.delete(pictureName(file.replace(':', '_')))
                folder?.delete(wordsName(file))
                platform?.spare()?.delete(file + PREPARED)
                if (lastContent?.first == file) lastContent = null
                saveNow()
            }
        }
    }

    fun share(file: String) {
        session.scope.launch {
            val book = find(file) ?: return@launch
            val bytes = bytesOf(file) ?: return@launch
            platform?.share(if (book.isSample) "${book.title}.${BookSamples.fileName(file).substringAfterLast('.')}" else file, bytes)
        }
    }

    /** Hands over a file made from a book, such as its words: to another app, or as a download on the web. */
    suspend fun shareMade(name: String, bytes: ByteArray) { platform?.share(name, bytes) }

    suspend fun pickPicture(): ByteArray? = platform?.pickPicture()

    // ---- reading ----

    private suspend fun bytesOf(file: String): ByteArray? =
        if (file.startsWith(BookRecord.SAMPLE_PREFIX)) BookSamples.bytes(file) else platform?.folder()?.read(file)

    /** The book's content, or null when its file is gone or damaged. The last one is kept for the reader's next visit. */
    suspend fun content(file: String): BookContent? {
        lastContent?.takeIf { it.first == file }?.let { return it.second }
        // The reader and the count of its words may ask for the same book at once: it is read for both.
        val reading = readings.getOrPut(file) { session.scope.async { whole(file)?.let { all -> withContext(Dispatchers.Default) { Sections.cut(all, find(file)?.section ?: 0) } } } }
        val content = try { reading.await() } finally { if (reading.isCompleted) readings.remove(file) } ?: return null
        lastContent = file to content
        return content
    }

    /** The book as its file divides it. */
    internal suspend fun whole(file: String): BookContent? = runCatching { load(file) }.getOrNull()

    /** TXT-150: cuts a text without chapters into sections of another length. The place in it stays. */
    suspend fun divide(file: String, section: Int) {
        val book = find(file)?.takeIf { it.section != section } ?: return
        val before = content(file) ?: return
        val at = before.position(book.place)
        update(file) { it.copy(section = section) }
        lastContent = null
        val now = content(file) ?: return
        update(file) { it.copy(place = now.placeAt(at), openSections = null) }
        BookReader.openOne(file)?.reload()
    }

    private var lastContent: Pair<String, BookContent>? = null
    private val readings = HashMap<String, Deferred<BookContent?>>()

    /** From its prepared copy when there is one (TXT-114), else from the file itself. */
    private suspend fun load(file: String): BookContent? {
        if (file.startsWith(BookRecord.SAMPLE_PREFIX)) return bytesOf(file)?.let { withContext(Dispatchers.Default) { BookFormats.read(it, BookSamples.fileName(file)) } }
        val stamp = stampOf(file)
        if (stamp != null) platform?.spare()?.read(file + PREPARED)?.let { copy ->
            var zip: Zip? = null
            val image: suspend (String) -> ByteArray? = { path -> (zip ?: bytesOf(file)?.let(Zip::open)?.also { zip = it })?.read(path) }
            withContext(Dispatchers.Default) { PreparedBook.read(copy, stamp, image) }?.let { return it }
        }
        val bytes = bytesOf(file) ?: return null
        return withContext(Dispatchers.Default) { BookFormats.read(bytes, file) }.also { prepare(file, it, stamp) }
    }

    private suspend fun stampOf(file: String): String? = platform?.folder()?.stamp(file)?.let { "${env.appVersion}|$it" }

    /** Keeps [content] in the form it opens from at once. A short book is read as fast from its file. */
    private fun prepare(file: String, content: BookContent, known: String? = null) {
        if (content.length < PREPARED_FROM) return
        session.scope.launch {
            val spare = platform?.spare() ?: return@launch
            val stamp = known ?: stampOf(file) ?: return@launch
            val copy = withContext(Dispatchers.Default) { PreparedBook.write(content, stamp) }
            if (find(file) != null) spare.write(file + PREPARED, copy)
        }
    }

    /** The picture that comes with a book, or null. */
    internal suspend fun fileCover(file: String): ByteArray? =
        if (file.startsWith(BookRecord.SAMPLE_PREFIX)) BookSamples.cover(file)
        else lastContent?.takeIf { it.first == file }?.second?.cover ?: bytesOf(file)?.let { withContext(Dispatchers.Default) { BookFormats.cover(it) } }

    /** The bytes of the picture [book] shows, or null for a cover with only the title. */
    internal suspend fun coverBytes(book: BookRecord): ByteArray? = when (book.cover) {
        CoverKind.TITLE -> null
        CoverKind.PICTURE -> platform?.folder()?.read(pictureName(book.file.replace(':', '_')))
        CoverKind.FILE -> fileCover(book.file)
    }

    /** The words of [file] as they were counted last, or null (TXT-145). */
    internal suspend fun countedWords(file: String): ByteArray? = platform?.folder()?.read(wordsName(file))

    /** Keeps the counted words beside the book; without room they are counted again next time. */
    internal suspend fun keepCountedWords(file: String, bytes: ByteArray) {
        mutex.withLock {
            // The book may have been deleted while it was counted.
            if (find(file) == null) return
            val folder = platform?.folder() ?: return
            if (folder.reachable()) folder.write(wordsName(file), bytes)
        }
    }

    // ---- the folder ----

    /**
     * Keeps the books in a folder of the user's choice from now on and takes the ones there are along. A folder
     * that already holds a library brings its books and places back.
     */
    fun chooseFolder(then: (Boolean) -> Unit = {}) {
        val p = platform ?: return then(false)
        session.scope.launch {
            val target = runCatching { p.pickFolder() }.getOrNull() ?: return@launch then(false)
            adding = true
            try {
                mutex.withLock {
                    val old = p.folder()
                    val existing = target.list()
                    val there = LibraryJson.read(target.read(LIBRARY_FILE)?.decodeToString())
                    val mine = if (old.reachable()) books.toList() else emptyList()
                    val moved = ArrayList<BookRecord>()
                    var complete = true
                    for (book in mine) {
                        if (there.books.any { it.file == book.file || (it.fingerprint == book.fingerprint && it.fingerprint != 0L) }) continue
                        if (book.isSample) { moved += book; continue }
                        val bytes = old.read(book.file) ?: continue
                        val name = freeFileName(book.file, existing + moved.map { it.file })
                        if (!target.write(name, bytes)) { complete = false; break }
                        old.read(pictureName(book.file))?.let { target.write(pictureName(name), it) }
                        old.read(wordsName(book.file))?.let { target.write(wordsName(name), it) }
                        moved += book.copy(file = name)
                    }
                    if (!complete) { session.showNotice("The folder has no room for the books"); return@withLock then(false) }
                    target.write(LIBRARY_FILE, LibraryJson.write(there.books + moved + removedSamples.filter { r -> there.books.none { it.file == r.file } }, removedSamples.map { it.file }.toSet() + there.hiddenSamples).encodeToByteArray())
                    p.useFolder(target)
                    // Only the copies inside the app go; a folder of the user stays as it is.
                    if (old.label == null) for (name in old.list()) old.delete(name)
                    reload()
                    then(true)
                }
            } finally {
                adding = false
            }
        }
    }

    // ---- saving ----

    private fun saveSoon() {
        saveJob?.cancel()
        saveJob = session.scope.launch { delay(1_500); mutex.withLock { saveNow() } }
    }

    fun save() {
        saveJob?.cancel()
        saveJob = null
        session.scope.launch { mutex.withLock { saveNow() } }
    }

    private suspend fun saveNow() = withContext(NonCancellable) {
        val folder = platform?.folder() ?: return@withContext
        if (!loaded || !folder.reachable()) return@withContext
        folder.write(LIBRARY_FILE, LibraryJson.write(books + removedSamples, removedSamples.map { it.file }.toSet()).encodeToByteArray())
    }

    @OptIn(ExperimentalTime::class)
    internal fun now(): Long = Clock.System.now().toEpochMilliseconds()

    companion object {
        const val LIBRARY_FILE = "library.json"
        /** Places of an imported file whose books are not here (yet). */
        private const val PLACES_FILE = "places.json"
        private const val PREPARED = ".pages"
        /** Characters from which on a book is worth a prepared copy. */
        private const val PREPARED_FROM = 60_000
        private const val SAMPLE_LENGTH = 20_000
        private const val SAMPLE_PLACES = 40
        internal fun pictureName(file: String) = "$file.cover"
        internal fun wordsName(file: String) = file.replace(':', '_') + ".words"

        private var instance: Pair<AppSession, BookLibrary>? = null
        fun of(session: AppSession): BookLibrary =
            instance?.takeIf { it.first === session }?.second ?: BookLibrary(session).also { instance = session to it }

        /** [length] characters of the book from [places] spread over it, a line per place. */
        internal fun sampleOf(content: BookContent, length: Int, places: Int): String {
            val parts = content.chapters.flatMap { c -> c.blocks.flatMap { it.texts }.map { it.text } }.filter { it.isNotBlank() }
            val total = parts.sumOf { it.length }
            if (total <= length) return parts.joinToString("\n")
            val out = StringBuilder()
            var at = 0
            var place = 0
            var room = 0
            for (p in parts) {
                if (at + p.length >= total.toLong() * place / places) { if (place < places) { room += length / places; place++ } }
                if (room > 0) { val t = p.take(room); out.append(t).append('\n'); room -= t.length }
                at += p.length
            }
            return out.toString()
        }
    }
}
