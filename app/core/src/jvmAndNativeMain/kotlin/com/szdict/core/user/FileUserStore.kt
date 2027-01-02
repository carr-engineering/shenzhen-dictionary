package com.szdict.core.user

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.szdict.core.api.DictMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The few things [FileUserStore] does with files; paths are absolute. */
interface UserFiles {
    fun exists(path: String): Boolean
    /** Names in [folder], empty when there is no such folder. */
    fun names(folder: String): List<String>
    /** Creates [folder]; the system's backup leaves it out when [backedUp] is false. */
    fun makeFolder(folder: String, backedUp: Boolean)
    /** Moves a file over whatever is at [to]. */
    fun move(from: String, to: String): Boolean
    fun copy(from: String, to: String): Boolean
    fun delete(path: String)
}

/**
 * The user's data in one database file, `user.db` in [folder] (USER-001, USER-002). Every [write] is a transaction of its
 * own, finished on the disk before it returns. Once a day the whole file is copied to `copies/`, where the newest three stay;
 * a damaged file is set aside and the newest good copy takes its place.
 *
 * [today]: days since 1970. Calls may come from any thread; the connection serves one at a time.
 */
class FileUserStore(
    private val folder: String,
    private val files: UserFiles,
    private val today: () -> Int,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) : UserStore, UserValues {
    override val keepsLearning: Boolean get() = true

    private val path = "$folder/user.db"
    private val copies = "$folder/copies"
    private val lock = UserLock()
    private var open: SQLiteConnection? = null

    /** What became of a damaged file, for a notice to the user: null when all was well. */
    var repaired: Repair? = null
        private set

    enum class Repair { FROM_COPY, FROM_SCRATCH }

    override suspend fun load(): UserData = withContext(dispatcher) { lock.hold { connection().readAll() } }

    override suspend fun answers(): List<CardAnswer> = withContext(dispatcher) { lock.hold { connection().answers() } }

    override suspend fun write(changes: List<UserChange>) = withContext(dispatcher) { writeNow(changes) }

    /** The single values: what the settings keep here so that a backup has them (USER-003). */
    override suspend fun values(): Map<String, String> = withContext(dispatcher) { lock.hold { connection().values() } }

    /** [write] on the calling thread, for the moment the app is put away. */
    fun writeNow(changes: List<UserChange>) {
        if (changes.isEmpty()) return
        lock.hold {
            val c = connection()
            c.execSQL("BEGIN IMMEDIATE")
            try {
                for (change in changes) c.apply(change)
                c.execSQL("COMMIT")
            } catch (e: Throwable) {
                runCatching { c.execSQL("ROLLBACK") }
                throw e
            }
        }
    }

    override fun writeValues(values: Map<String, String>) = writeNow(values.map { (name, value) -> UserChange.PutValue(name, value) })

    fun close() = lock.hold { open?.close(); open = null }

    // ---- opening, copies and repair ----

    private fun connection(): SQLiteConnection = open ?: start().also { open = it }

    private fun start(): SQLiteConnection {
        files.makeFolder(folder, backedUp = true)
        files.makeFolder(copies, backedUp = false)
        val whole = tryOpen() ?: run {
            setAside()
            val from = copyNames().firstOrNull { name -> files.copy("$copies/$name", path) && tryOpen()?.also { it.close() } != null }
            repaired = if (from != null) Repair.FROM_COPY else Repair.FROM_SCRATCH
            if (from == null) setAside()
            tryOpen() ?: error("The user's data cannot be created in $folder")
        }
        runCatching { copyOnceADay(whole) }
        return whole
    }

    /** The open database, or null when the file is there but is no whole database. */
    private fun tryOpen(): SQLiteConnection? {
        var c: SQLiteConnection? = null
        return try {
            c = BundledSQLiteDriver().open(path)
            // One file that is complete after every write: what a backup or a copy finds is never half of something.
            c.execSQL("PRAGMA journal_mode = DELETE")
            c.execSQL("PRAGMA synchronous = FULL")
            check(c.text("PRAGMA quick_check(1)") == "ok")
            migrate(c)
            c
        } catch (e: Exception) {
            runCatching { c?.close() }
            null
        }
    }

    private fun setAside() {
        if (!files.exists(path)) return
        files.move(path, "$folder/user-damaged.db")
        files.delete("$path-journal")
    }

    private fun copyNames(): List<String> = files.names(copies).filter { it.startsWith("user-") && it.endsWith(".db") }.sortedByDescending { it.removePrefix("user-").removeSuffix(".db").toIntOrNull() ?: 0 }

    private fun copyOnceADay(c: SQLiteConnection) {
        val name = "user-${today()}.db"
        val before = copyNames()
        if (name in before) return
        val part = "$copies/part"
        files.delete(part)
        c.prepare("VACUUM INTO ?").use { it.bindText(1, part); it.step() }
        if (files.move(part, "$copies/$name")) for (old in (before + name).sortedByDescending { it.removePrefix("user-").removeSuffix(".db").toIntOrNull() ?: 0 }.drop(COPIES)) files.delete("$copies/$old")
    }

    /** A file written by a newer app is left as it is: its tables only ever gain columns. */
    private fun migrate(c: SQLiteConnection) {
        val version = c.text("PRAGMA user_version")?.toIntOrNull() ?: 0
        if (version >= VERSION) return
        c.execSQL("BEGIN IMMEDIATE")
        try {
            for (next in version until VERSION) for (sql in STEPS[next]) c.execSQL(sql)
            c.execSQL("PRAGMA user_version = $VERSION")
            c.execSQL("COMMIT")
        } catch (e: Throwable) {
            runCatching { c.execSQL("ROLLBACK") }
            throw e
        }
    }

    companion object {
        const val COPIES = 3
        val VERSION: Int get() = STEPS.size

        private const val WORD = "dictionary TEXT NOT NULL, word_key TEXT NOT NULL, traditional TEXT NOT NULL, simplified TEXT NOT NULL, reading TEXT NOT NULL"

        /** What each version added to the one before. Never change a step that was released; add one. */
        private val STEPS: List<List<String>> = listOf(
            listOf(
                "CREATE TABLE search_history(dictionary TEXT NOT NULL, text TEXT NOT NULL, last_at INTEGER NOT NULL, times INTEGER NOT NULL, PRIMARY KEY(dictionary, text)) WITHOUT ROWID",
                "CREATE TABLE opened_word($WORD, last_at INTEGER NOT NULL, times INTEGER NOT NULL, PRIMARY KEY(dictionary, word_key)) WITHOUT ROWID",
                "CREATE TABLE saved_list(id INTEGER PRIMARY KEY, name TEXT NOT NULL, takes TEXT NOT NULL, feeds_flashcards INTEGER NOT NULL, position INTEGER NOT NULL)",
                "CREATE TABLE saved_list_item(id INTEGER PRIMARY KEY, list_id INTEGER NOT NULL, dictionary TEXT NOT NULL, word_key TEXT, traditional TEXT, simplified TEXT, reading TEXT, sentence TEXT, source TEXT NOT NULL, added_at INTEGER NOT NULL)",
                "CREATE INDEX saved_list_item_list ON saved_list_item(list_id)",
                "CREATE TABLE known_mark($WORD, known INTEGER NOT NULL, set_at INTEGER NOT NULL, PRIMARY KEY(dictionary, word_key)) WITHOUT ROWID",
                "CREATE TABLE reading_points($WORD, points INTEGER NOT NULL, last_day INTEGER NOT NULL, PRIMARY KEY(dictionary, word_key)) WITHOUT ROWID",
                "CREATE TABLE finished_chapter(text_id TEXT NOT NULL, dictionary TEXT NOT NULL, start_at INTEGER NOT NULL, end_at INTEGER NOT NULL, day INTEGER NOT NULL)",
                "CREATE TABLE flashcard_deck(id INTEGER PRIMARY KEY, name TEXT NOT NULL, position INTEGER NOT NULL, settings TEXT NOT NULL, round TEXT NOT NULL)",
                "CREATE TABLE flashcard($WORD, deck_id INTEGER NOT NULL, place TEXT NOT NULL, stability REAL, difficulty REAL, due_day INTEGER, last_day INTEGER, last_wrong INTEGER NOT NULL, misses INTEGER NOT NULL, PRIMARY KEY(dictionary, word_key)) WITHOUT ROWID",
                "CREATE TABLE flashcard_answer(id INTEGER PRIMARY KEY, dictionary TEXT NOT NULL, word_key TEXT NOT NULL, at INTEGER NOT NULL, day INTEGER NOT NULL, way TEXT NOT NULL, grade INTEGER NOT NULL, counted INTEGER NOT NULL)",
                "CREATE TABLE setting_value(name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID",
            ),
        )
        internal val TABLES = listOf(
            "search_history", "opened_word", "saved_list", "saved_list_item", "known_mark", "reading_points", "finished_chapter", "flashcard_deck", "flashcard", "flashcard_answer",
        )
    }
}

// ---- reading ----

private fun SQLiteConnection.text(sql: String): String? = prepare(sql).use { if (it.step()) it.getText(0) else null }

private inline fun <T : Any> SQLiteConnection.rows(sql: String, row: (SQLiteStatement) -> T?): List<T> = prepare(sql).use { s ->
    val out = ArrayList<T>()
    while (s.step()) row(s)?.let(out::add)
    out
}

private fun mode(stored: String): DictMode? = DictMode.entries.firstOrNull { it.datasetName == stored }

/** The word in the columns from [at] on, as [WORD_COLUMNS] has them; null for a dictionary this app does not know. */
private fun SQLiteStatement.word(at: Int = 0): UserWord? =
    mode(getText(at))?.let { UserWord(WordKey(it, getText(at + 1)), getText(at + 2), getText(at + 3), getText(at + 4)) }

private const val WORD_COLUMNS = "dictionary, word_key, traditional, simplified, reading"

private fun SQLiteConnection.readAll() = UserData(
    searches = rows("SELECT dictionary, text, last_at, times FROM search_history") { s -> mode(s.getText(0))?.let { PastSearch(it, s.getText(1), s.getLong(2), s.getInt(3)) } },
    opened = rows("SELECT $WORD_COLUMNS, last_at, times FROM opened_word") { s -> s.word()?.let { OpenedWord(it, s.getLong(5), s.getInt(6)) } },
    lists = rows("SELECT id, name, takes, feeds_flashcards, position FROM saved_list ORDER BY position, id") { s ->
        SavedList(s.getLong(0), s.getText(1), ListTakes.entries.firstOrNull { it.stored == s.getText(2) } ?: ListTakes.BOTH, s.getInt(3) != 0, s.getInt(4))
    },
    items = rows("SELECT id, list_id, dictionary, word_key, traditional, simplified, reading, sentence, source, added_at FROM saved_list_item ORDER BY id") { s ->
        mode(s.getText(2))?.let { mode -> SavedItem(s.getLong(0), s.getLong(1), mode, if (s.isNull(3)) null else s.word(2), if (s.isNull(7)) null else s.getText(7), s.getText(8), s.getLong(9)) }
    },
    marks = rows("SELECT $WORD_COLUMNS, known, set_at FROM known_mark") { s -> s.word()?.let { KnownMark(it, s.getInt(5) != 0, s.getLong(6)) } },
    points = rows("SELECT $WORD_COLUMNS, points, last_day FROM reading_points") { s -> s.word()?.let { ReadingPoints(it, s.getInt(5), s.getInt(6)) } },
    finished = rows("SELECT text_id, dictionary, start_at, end_at, day FROM finished_chapter") { s -> mode(s.getText(1))?.let { FinishedChapter(s.getText(0), it, s.getInt(2), s.getInt(3), s.getInt(4)) } },
    decks = rows("SELECT id, name, position, settings, round FROM flashcard_deck ORDER BY position, id") { s -> Deck(s.getLong(0), s.getText(1), s.getInt(2), s.getText(3), s.getText(4)) },
    cards = rows("SELECT $WORD_COLUMNS, deck_id, place, stability, difficulty, due_day, last_day, last_wrong, misses FROM flashcard") { s ->
        s.word()?.let { word ->
            val memory = if (s.isNull(7)) null else Memory(s.getDouble(7), s.getDouble(8), s.getInt(9), s.getInt(10), s.getInt(11) != 0, s.getInt(12))
            Flashcard(word, s.getLong(5), memory, CardPlace.entries.firstOrNull { it.stored == s.getText(6) } ?: CardPlace.IN_REVIEW)
        }
    },
)

private fun SQLiteConnection.answers(): List<CardAnswer> = rows("SELECT dictionary, word_key, at, day, way, grade, counted FROM flashcard_answer ORDER BY at, id") { s ->
    mode(s.getText(0))?.let { mode ->
        CardAnswer(
            WordKey(mode, s.getText(1)), s.getLong(2), s.getInt(3), AnswerWay.entries.firstOrNull { it.stored == s.getText(4) } ?: AnswerWay.TURNED,
            Grade.entries.firstOrNull { it.rating == s.getInt(5) } ?: Grade.GOOD, s.getInt(6) != 0,
        )
    }
}

private fun SQLiteConnection.values(): Map<String, String> = rows("SELECT name, value FROM setting_value") { it.getText(0) to it.getText(1) }.toMap()

// ---- writing ----

private fun SQLiteConnection.run(sql: String, vararg values: Any?) = prepare(sql).use { s ->
    values.forEachIndexed { i, v ->
        when (v) {
            null -> s.bindNull(i + 1)
            is String -> s.bindText(i + 1, v)
            is Long -> s.bindLong(i + 1, v)
            is Int -> s.bindLong(i + 1, v.toLong())
            is Boolean -> s.bindLong(i + 1, if (v) 1 else 0)
            is Double -> s.bindDouble(i + 1, v)
            is DictMode -> s.bindText(i + 1, v.datasetName)
            else -> error("No column takes $v")
        }
    }
    s.step()
    Unit
}

/** Columns are named in every statement: the file of a newer app may have more of them. */
private fun SQLiteConnection.put(table: String, columns: String, word: UserWord, vararg values: Any?) {
    val marks = List(5 + values.size) { "?" }.joinToString()
    run("INSERT OR REPLACE INTO $table($WORD_COLUMNS, $columns) VALUES($marks)", word.mode, word.key.key, word.traditional, word.simplified, word.reading, *values)
}

private fun SQLiteConnection.drop(table: String, word: WordKey) = run("DELETE FROM $table WHERE dictionary = ? AND word_key = ?", word.mode, word.key)

private fun SQLiteConnection.apply(c: UserChange): Unit = when (c) {
    is UserChange.PutSearch -> run("INSERT OR REPLACE INTO search_history(dictionary, text, last_at, times) VALUES(?, ?, ?, ?)", c.search.mode, c.search.text, c.search.at, c.search.times)
    is UserChange.DropSearch -> run("DELETE FROM search_history WHERE dictionary = ? AND text = ?", c.mode, c.text)
    is UserChange.PutOpened -> put("opened_word", "last_at, times", c.opened.word, c.opened.at, c.opened.times)
    is UserChange.DropOpened -> drop("opened_word", c.word)
    UserChange.ClearHistory -> { run("DELETE FROM search_history"); run("DELETE FROM opened_word") }
    is UserChange.PutList -> run("INSERT OR REPLACE INTO saved_list(id, name, takes, feeds_flashcards, position) VALUES(?, ?, ?, ?, ?)", c.list.id, c.list.name, c.list.takes.stored, c.list.feedsFlashcards, c.list.position)
    is UserChange.DropList -> { run("DELETE FROM saved_list_item WHERE list_id = ?", c.id); run("DELETE FROM saved_list WHERE id = ?", c.id) }
    is UserChange.PutItem -> c.item.let { i ->
        run(
            "INSERT OR REPLACE INTO saved_list_item(id, list_id, dictionary, word_key, traditional, simplified, reading, sentence, source, added_at) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            i.id, i.list, i.mode, i.word?.key?.key, i.word?.traditional, i.word?.simplified, i.word?.reading, i.sentence, i.source, i.at,
        )
    }
    is UserChange.DropItem -> run("DELETE FROM saved_list_item WHERE id = ?", c.id)
    is UserChange.PutMark -> put("known_mark", "known, set_at", c.mark.word, c.mark.known, c.mark.at)
    is UserChange.DropMark -> drop("known_mark", c.word)
    is UserChange.PutPoints -> put("reading_points", "points, last_day", c.points.word, c.points.points, c.points.lastDay)
    is UserChange.DropPoints -> drop("reading_points", c.word)
    is UserChange.PutFinished -> c.chapter.let { run("INSERT INTO finished_chapter(text_id, dictionary, start_at, end_at, day) VALUES(?, ?, ?, ?, ?)", it.text, it.mode, it.start, it.end, it.day) }
    is UserChange.DropFinished -> c.chapter.let { run("DELETE FROM finished_chapter WHERE text_id = ? AND dictionary = ? AND start_at = ? AND end_at = ? AND day = ?", it.text, it.mode, it.start, it.end, it.day) }
    is UserChange.PutDeck -> c.deck.let { run("INSERT OR REPLACE INTO flashcard_deck(id, name, position, settings, round) VALUES(?, ?, ?, ?, ?)", it.id, it.name, it.position, it.settings, it.round) }
    is UserChange.DropDeck -> { run("DELETE FROM flashcard WHERE deck_id = ?", c.id); run("DELETE FROM flashcard_deck WHERE id = ?", c.id) }
    is UserChange.PutCard -> c.card.let { card ->
        val m = card.memory
        put("flashcard", "deck_id, place, stability, difficulty, due_day, last_day, last_wrong, misses", card.word, card.deck, card.place.stored, m?.stability, m?.difficulty, m?.due, m?.last, m?.lastWrong ?: false, m?.misses ?: 0)
    }
    is UserChange.DropCard -> drop("flashcard", c.word)
    is UserChange.PutAnswer -> c.answer.let {
        run("INSERT INTO flashcard_answer(dictionary, word_key, at, day, way, grade, counted) VALUES(?, ?, ?, ?, ?, ?, ?)", it.word.mode, it.word.key, it.at, it.day, it.way.stored, it.grade.rating, it.counted)
    }
    is UserChange.DropAnswer -> run("DELETE FROM flashcard_answer WHERE dictionary = ? AND word_key = ? AND at = ?", c.word.mode, c.word.key, c.at)
    is UserChange.MoveAnswers -> run("UPDATE flashcard_answer SET word_key = ? WHERE dictionary = ? AND word_key = ?", c.to.key, c.from.mode, c.from.key)
    is UserChange.PutValue -> run("INSERT OR REPLACE INTO setting_value(name, value) VALUES(?, ?)", c.name, c.value)
    UserChange.ClearAll -> FileUserStore.TABLES.forEach { run("DELETE FROM $it") }
}
