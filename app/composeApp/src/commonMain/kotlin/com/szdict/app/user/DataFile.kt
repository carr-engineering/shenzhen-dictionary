package com.szdict.app.user

import com.szdict.app.AppSession
import com.szdict.app.feature.books.BookLibrary
import com.szdict.app.feature.books.BookPlatform
import com.szdict.app.feature.books.BookRecord
import com.szdict.app.feature.search.localEpochDay
import com.szdict.core.user.BookPlace
import com.szdict.core.user.UserFile
import com.szdict.core.user.adding
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** The file with everything the user made themself (USER-010), and back. */
internal class DataFile(private val session: AppSession) {
    private val desk = session.desk
    private val library = BookLibrary.of(session)
    private val platform = session.env.service<BookPlatform>(BookPlatform.KEY)

    val available: Boolean get() = desk.keepsLearning && platform != null

    suspend fun export() {
        val now = desk.clock()
        val file = UserFile(desk.data.copy(searches = emptyList(), opened = emptyList()), desk.answers(), session.settings.value.hskLevel, places(), now)
        val bytes = withContext(Dispatchers.Default) { file.encode().encodeToByteArray() }
        platform?.share("szdict-${isoDay(localEpochDay(now))}.json", bytes)
    }

    /** The file the user picks; null when they turned back, [Unreadable] when it is not one of these. */
    suspend fun pick(): UserFile? {
        val picked = platform?.pickData() ?: return null
        return withContext(Dispatchers.Default) { UserFile.decode(picked.bytes.decodeToString()) } ?: throw Unreadable()
    }

    /** USER-011: adds what [file] holds. */
    suspend fun import(file: UserFile) {
        val answers = desk.answers()
        desk.change(desk.data.adding(file, answers, desk::newId))
        desk.found()
        if (file.hskLevel > session.settings.value.hskLevel) session.updateSettings { it.copy(hskLevel = file.hskLevel) }
        loadedLibrary()
        library.takePlaces(file.books)
    }

    private suspend fun loadedLibrary() {
        library.load()
        withTimeoutOrNull(10.seconds) { while (!library.loaded) delay(50) }
    }

    private suspend fun places(): List<BookPlace> {
        loadedLibrary()
        return library.books.filter { it.opened > 0 }.map { BookPlace(it.mark, it.title, it.place.chapter, it.place.block, it.place.offset, it.progress, it.opened) }
    }

    class Unreadable : Exception()

    companion object {
        private val places = ListSerializer(BookPlace.serializer())
        fun encodePlaces(list: List<BookPlace>): String = Json.encodeToString(places, list)
        fun decodePlaces(text: String?): List<BookPlace> = text?.let { runCatching { Json.decodeFromString(places, it) }.getOrNull() }.orEmpty()
    }
}

/** What a book is recognised by on another device: its contents; the books of the app by their name. */
internal val BookRecord.mark: String get() = if (fingerprint != 0L) fingerprint.toULong().toString(16) else file

/** The place read last is kept (USER-010). */
internal fun BookRecord.withPlace(p: BookPlace): BookRecord =
    if (p.opened <= opened) this else copy(place = com.szdict.app.feature.books.BookPlace(p.chapter, p.block, p.offset), progress = p.progress.coerceIn(0f, 1f), opened = p.opened)

/** `2027-01-02` */
internal fun isoDay(day: Long): String {
    // Days to a date of the Gregorian calendar, years beginning in March.
    val z = day + 719468
    val era = z.floorDiv(146097L)
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val y = yoe + era * 400 + if (m <= 2) 1 else 0
    return "$y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}
