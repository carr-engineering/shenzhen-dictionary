package com.szdict.core.store

import com.szdict.core.user.NewWord
import com.szdict.core.user.UserWord
import com.szdict.core.user.WordKey
import com.szdict.core.api.CharacterInfo
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.async.prepare
import androidx.sqlite.async.step
import com.szdict.core.api.DictError
import com.szdict.core.api.DictException
import com.szdict.core.api.DictMode
import com.szdict.core.api.DictionaryFactory
import com.szdict.core.api.Label
import com.szdict.core.domain.EnglishForms
import com.szdict.core.domain.EnglishIndex
import com.szdict.core.engine.Normaliser
import com.szdict.core.engine.cpToString
import com.szdict.core.engine.cps
import com.szdict.core.engine.fileExists
import com.szdict.core.engine.isHanzi
import com.szdict.core.engine.lazyCompanionFiles
import com.szdict.core.engine.openSqlite
import com.szdict.core.engine.Ranking
import com.szdict.core.engine.sqliteConnectionsPerFile
import com.szdict.core.engine.sqliteReadsBodies
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** One cached-statement connection. Used by one coroutine at a time. */
internal class Conn(private val raw: SQLiteConnection) {
    private val cache = HashMap<String, SQLiteStatement>()

    suspend fun stmt(sql: String): SQLiteStatement {
        val st = cache[sql] ?: raw.prepare(sql).also { cache[sql] = it }
        st.reset()
        st.clearBindings()
        return st
    }

    fun close() {
        cache.values.forEach { runCatching { it.close() } }
        cache.clear()
        runCatching { raw.close() }
    }
}

/** A small pool of read-only connections to one database file. */
internal class Db private constructor(val path: String, private val all: List<Conn>) {
    // A waiter can be cancelled between being handed a connection and running: without the give-back that
    // connection is gone, and where a file has only one (the Web) so is every later answer.
    private val pool: Channel<Conn> = Channel(all.size, onUndeliveredElement = ::giveBack)

    private fun giveBack(c: Conn) {
        pool.trySend(c)
    }

    init {
        all.forEach { pool.trySend(it) }
    }

    suspend fun <T> use(block: suspend (Conn) -> T): T {
        val c = pool.receive()
        try {
            return block(c)
        } finally {
            giveBack(c)
        }
    }

    fun close() {
        pool.close()
        all.forEach { it.close() }
    }

    companion object {
        /** Opens up to [size] read-only connections (fewer where the platform serves them from one thread). */
        suspend fun open(path: String, size: Int): Db {
            val conns = ArrayList<Conn>()
            try {
                repeat(minOf(size, sqliteConnectionsPerFile)) { conns.add(Conn(openSqlite(path))) }
            } catch (e: Throwable) {
                conns.forEach { it.close() }
                throw e
            }
            return Db(path, conns)
        }
    }
}

private suspend inline fun Conn.query(sql: String, bind: (SQLiteStatement) -> Unit, row: (SQLiteStatement) -> Unit) {
    val st = stmt(sql)
    bind(st)
    var n = 0
    while (st.step()) {
        row(st)
        if (++n and 1023 == 0) currentCoroutineContext().ensureActive()
    }
    st.reset()
}

/**
 * The dataset access layer (ARCH-020): exactly the batched query shapes the engine needs, over the
 * SQLite files of contract/SCHEMA.md. Every multi-key operation is one statement (ARCH-021); row
 * loops check for cancellation (ARCH-022); only two caches exist — a bounded LRU of hydrated
 * entries and small fixed tables (inventory, labels, codebooks) — and no whole-index structure is
 * ever built in memory (ARCH-023, ARCH-136).
 */
internal class DictionaryStore private constructor(
    val mode: DictMode,
    private val dir: String,
    private val main: Db,
    lm: Db?,
    /** The companion's path when it is fetched on first need instead of opened with the dataset (ARCH-143). */
    private val lazyLmPath: String?,
    val meta: Map<String, String>,
    private val io: CoroutineDispatcher,
    /** Optional tables present in this file (a dataset built before they existed lacks them). */
    private val tables: Set<String>,
    /** Preset DEFLATE dictionary of the entry bodies (`body_dict`), or null. */
    private val bodyDict: ByteArray?,
) {
    private val cacheLock = Mutex()
    private val entryCache = LinkedHashMap<Int, EntryRow>()
    private val mergeCache = HashMap<Int, MergeGroup>()
    private var sentencesDb: Db? = null
    private var decompDb: Db? = null
    private var grammarDb: Db? = null
    private var grammarDict: ByteArray? = null
    private val packLock = Mutex()

    /** Schema version 2 (SCHEMA.md "Schema version 2"): blob natural keys, `entry.ulp`, no `gloss` / `word_freq`. */
    private val v2: Boolean = (meta["schema_version"]?.toIntOrNull() ?: 1) >= 2
    private val PROJ_COLS = "e.id, e.flags, e.freq_rank, e.char_count, e.merge_simp, e.merge_trad, " + (if (v2) "e.ulp" else "NULL") + ", $HSK_LEVEL_SQL"
    /** Schema version 3: bodies in blocks, natural keys derived and found through `natural_order`. */
    private val v3: Boolean = "natural_order" in tables
    private val ENTRY_COLS = "e.id, e.trad, e.simp, e.reading_display, e.reading_canonical, e.reading_source, e.syllables, e.tones, " +
        "e.flags, e.freq_rank, e.char_count, e.natural_key, e.merge_simp, e.merge_trad, e.hsk, e.hsk_via, e.audio_key, " + (if (v3) "NULL" else "e.body") + ", " +
        (if (v2) "e.ulp" else "NULL") + ", " +
        if ("hsk_char" in tables) "CASE WHEN e.char_count = 1 THEN (SELECT level FROM hsk_char WHERE ch = e.simp) END" else "NULL"

    /** Precomputed inside-words rows (`within`, schema version 1); otherwise they are computed on demand. */
    val hasWithinTable: Boolean = "within" in tables
    /** Entries carry their word's unigram (`entry.ulp`); otherwise the `word_freq` table is read. */
    val hasEntryUnigram: Boolean get() = v2
    val hasLm: Boolean get() = lm != null
    /** The model is fetched on its own and will arrive. */
    val lmExpected: Boolean get() = lm == null && lazyLmPath != null

    @kotlin.concurrent.Volatile
    private var lm: Db? = lm
    private val background = CoroutineScope(SupervisorJob() + io)
    private var lmLoading = false
    private var lmRetryAfter: kotlin.time.TimeMark? = null
    private val lmArrivals = MutableStateFlow(0)

    /** Bumps when the lazily fetched companion became usable (ARCH-026); constant where it is installed. */
    val lmGeneration: StateFlow<Int> get() = lmArrivals

    /**
     * Whether the language-model companion can be read now. Where it is fetched on first need
     * (ARCH-143) a `false` answer also starts that fetch — the caller goes on without the data
     * ("not yet available", ARCH-026) and [lmGeneration] bumps once it arrived. A failed fetch is
     * tried again by a later call, not in a loop.
     */
    fun lmReady(): Boolean {
        if (lm != null) return true
        val path = lazyLmPath ?: return false
        if (lmLoading || lmRetryAfter?.hasPassedNow() == false) return false
        lmLoading = true
        background.launch {
            val opened = runCatching { openCompanion(path, meta["dataset_version"]) }.getOrNull()
            if (opened != null) {
                lm = opened
                lmArrivals.value++
            } else {
                lmRetryAfter = kotlin.time.TimeSource.Monotonic.markNow() + LM_RETRY
            }
            lmLoading = false
        }
        return false
    }
    val maxWordLen: Int = meta["max_word_len"]?.toIntOrNull() ?: 12
    val maxHeadwordLen: Int = meta["max_headword_len"]?.toIntOrNull() ?: 64
    val hasFrequency: Boolean = metaBool("has_frequency_data", true)
    val hasBigram: Boolean = metaBool("has_bigram_model", false)
    val totalFrequency: Double = meta["total_frequency"]?.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0
    val abbrevPenalty: Double = kotlin.math.abs(meta["abbrev_penalty"]?.toDoubleOrNull() ?: 0.6931471805599453)
    val partialPenalty: Double = kotlin.math.abs(meta["partial_penalty"]?.toDoubleOrNull() ?: 1.0)
    /** Common English words with corpus counts (`english_word`, SCHEMA note 19); absent from older datasets. */
    val hasEnglishWords: Boolean = "english_word" in tables
    val englishTotal: Double = meta["english_word_total"]?.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0
    val toneCount: Int = meta["tone_count"]?.toIntOrNull() ?: if (mode == DictMode.MANDARIN) 5 else 6
    val sentencesPath: String get() = "$dir/packs/" + if (mode == DictMode.MANDARIN) "sentences.db" else "sentences-yue.db"
    val decompPath: String get() = "$dir/packs/decomposition.db"
    val audioCatalogPath: String get() = "$dir/packs/audio/catalog.json"
    val englishPath: String get() = "$dir/packs/english.db"
    val grammarPath: String get() = "$dir/packs/grammar.db"

    fun metaBool(key: String, default: Boolean): Boolean = when (meta[key]?.lowercase()) {
        "1", "true" -> true
        "0", "false" -> false
        else -> default
    }

    fun close() {
        background.cancel()
        main.close()
        lm?.close()
        sentencesDb?.close()
        decompDb?.close()
        englishDb?.close()
        grammarDb?.close()
    }

    private suspend fun <T> read(block: suspend (Conn) -> T): T = withContext(io) { main.use(block) }

    // ---- entries ----

    private fun entryOf(st: SQLiteStatement, bodies: Map<Int, String>): EntryRow {
        val id = st.getLong(0).toInt()
        val trad = st.getText(1)
        val simp = st.getText(2)
        val display = if (st.isNull(3)) null else st.getText(3)
        val canonical = st.getText(4)
        // Schema version 2: a NULL display is the canonical reading rendered for the mode (tone marks for
        // Pinyin, verbatim Jyutping); NULL syllables / tones are the canonical reading split at spaces,
        // a trailing digit being the tone.
        val syllables: List<String>
        val tones: IntArray
        if (st.isNull(6) || st.isNull(7)) {
            val parsed = com.szdict.core.api.Romanisation.parseCanonical(canonical)
            syllables = parsed.first
            tones = IntArray(parsed.second.size) { parsed.second[it] }
        } else {
            val syl = st.getText(6)
            val toneBlob = st.getBlob(7)
            syllables = if (syl.isEmpty()) emptyList() else syl.split(' ')
            tones = IntArray(toneBlob.size) { toneBlob[it].toInt() and 0xFF }
        }
        val storedKey: (() -> String)? = if (st.isNull(11)) null else (if (v2) Codec.hex(st.getBlob(11)) else st.getText(11)).let { key -> { key } }
        val bodyText: () -> String = if (v3) bodies[id].orEmpty().let { text -> { text } } else {
            val blob = st.getBlob(17)
            ({ if (blob.isEmpty()) "" else com.szdict.core.engine.inflateRaw(blob, bodyDict).decodeToString() })
        }
        return EntryRow(
            id = id, trad = trad, simp = simp, readingDisplay = display ?: com.szdict.core.api.Romanisation.display(mode, canonical),
            readingCanonical = canonical, readingSource = st.getLong(5).toInt(), syllables = syllables, tones = tones,
            flags = st.getLong(8).toInt(), freqRank = st.getLong(9).toInt(), charCount = st.getLong(10).toInt(),
            naturalKey = storedKey ?: { Codec.naturalKey(trad, simp, canonical, display) },
            mergeSimp = if (st.isNull(12)) -1 else st.getLong(12).toInt(),
            mergeTrad = if (st.isNull(13)) -1 else st.getLong(13).toInt(),
            hskJson = st.getText(14), hskViaJson = st.getText(15),
            audioKey = if (st.isNull(16)) null else st.getText(16), bodyText = bodyText,
            ulp = if (st.isNull(18)) NO_ULP else st.getLong(18).toInt(),
            hskCharacterLevel = if (st.isNull(19)) null else st.getLong(19).toInt(),
        )
    }

    /** Batched, cached hydration (SRCH-152). Missing ids are absent from the result. */
    suspend fun entries(ids: Collection<Int>): Map<Int, EntryRow> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, EntryRow>(ids.size * 2)
        val missing = ArrayList<Int>()
        cacheLock.withLock {
            for (id in ids) {
                if (id in out) continue
                val hit = entryCache.remove(id)
                if (hit != null) {
                    entryCache[id] = hit
                    out[id] = hit
                } else missing.add(id)
            }
        }
        if (missing.isNotEmpty()) {
            val loaded = ArrayList<EntryRow>(missing.size)
            read { c ->
                val bodies = if (v3) bodyTexts(c, missing) else emptyMap()
                c.query("SELECT $ENTRY_COLS FROM entry e WHERE e.id IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(missing)) }) {
                    loaded.add(entryOf(it, bodies))
                }
            }
            cacheLock.withLock {
                for (e in loaded) {
                    out[e.id] = e
                    entryCache[e.id] = e
                }
                val it = entryCache.keys.iterator()
                while (entryCache.size > ENTRY_CACHE_SIZE && it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
        }
        return out
    }

    /** The body text of each of [ids]; a block shared by several is inflated once (schema version 3). */
    private suspend fun bodyTexts(c: Conn, ids: Collection<Int>): Map<Int, String> {
        val out = HashMap<Int, String>(ids.size * 2)
        if (sqliteReadsBodies) {
            c.query(bodyLines('\n'), { it.bindText(1, Codec.jsonIntArray(ids)) }) { out[it.getLong(0).toInt()] = it.getText(1) }
            return out
        }
        val byBlock = ids.groupBy { it / BODY_BLOCK }
        c.query("SELECT block, data FROM body WHERE block IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(byBlock.keys)) }) {
            val text = com.szdict.core.engine.inflateRaw(it.getBlob(1), bodyDict)
            for (id in byBlock[it.getLong(0).toInt()].orEmpty()) out[id] = Codec.line(text, id % BODY_BLOCK).decodeToString()
        }
        return out
    }

    /** The texts of a JSON array of ids where SQLite itself opens the blocks ([sqliteReadsBodies]). */
    private fun bodyLines(separator: Char): String =
        "SELECT j.value, body_line(b.block, b.data, j.value % $BODY_BLOCK, ${separator.code}) FROM json_each(?) j JOIN body b ON b.block = j.value / $BODY_BLOCK"

    suspend fun entry(id: Int): EntryRow? = entries(listOf(id))[id]

    /** SET-071: an entry id drawn uniformly from every entry: a random place in id order. */
    suspend fun randomEntryId(random: kotlin.random.Random): Int? = read { c ->
        var count = 0L
        c.query("SELECT COUNT(*) FROM entry", {}) { count = it.getLong(0) }
        var id: Int? = null
        if (count > 0) {
            val offset = random.nextLong(count)
            c.query("SELECT id FROM entry ORDER BY id LIMIT 1 OFFSET ?", { it.bindLong(1, offset) }) { id = it.getLong(0).toInt() }
        }
        id
    }

    suspend fun idForNaturalKey(key: String): Int? = read { c ->
        var id: Int? = null
        if (v3) {
            return@read searchNaturalKey(c, key.lowercase())
        } else if (v2) {
            val blob = Codec.unhex(key) ?: return@read null
            c.query("SELECT id FROM entry WHERE natural_key = ?", { it.bindBlob(1, blob) }) { id = it.getLong(0).toInt() }
        } else {
            c.query("SELECT id FROM entry WHERE natural_key = ?", { it.bindText(1, key) }) { id = it.getLong(0).toInt() }
        }
        id
    }

    class WordRow(val id: Int, val word: UserWord)

    /** The key and the text of entries, without anything else of them. */
    suspend fun wordRows(ids: Set<Int>): List<WordRow> {
        val out = ArrayList<WordRow>(ids.size)
        for (part in ids.chunked(4000)) read { c ->
            c.query(
                "SELECT id, trad, simp, reading_canonical, reading_display, natural_key FROM entry WHERE id IN (SELECT value FROM json_each(?))",
                { it.bindText(1, Codec.jsonIntArray(part)) },
            ) {
                val trad = it.getText(1)
                val simp = it.getText(2)
                val reading = it.getText(3)
                val key = when {
                    it.isNull(5) -> Codec.naturalKey(trad, simp, reading, if (it.isNull(4)) null else it.getText(4))
                    v2 || v3 -> Codec.hex(it.getBlob(5))
                    else -> it.getText(5)
                }
                out += WordRow(it.getLong(0).toInt(), UserWord(WordKey(mode, key), trad, simp, reading))
            }
        }
        return out
    }

    private var naturalOrder: ByteArray? = null

    /**
     * Search over `natural_order`: the entry ids (3 bytes each) in the order of their natural keys. Each
     * read looks at [KEY_PROBES] places of the remaining range at once, so a key is found in about three
     * reads; a binary search needs seventeen, each a request to the store worker on the Web.
     */
    private suspend fun searchNaturalKey(c: Conn, key: String): Int? {
        val order = naturalOrder ?: run {
            var blob = ByteArray(0)
            c.query("SELECT ids FROM natural_order", {}) { blob = it.getBlob(0) }
            blob.also { naturalOrder = it }
        }
        fun byte(i: Int) = order[i].toInt() and 0xFF
        var lo = 0
        var hi = order.size / 3 - 1
        fun idAt(i: Int) = (byte(3 * i) shl 16) or (byte(3 * i + 1) shl 8) or byte(3 * i + 2)
        while (lo <= hi) {
            val places = if (hi - lo < KEY_PROBES) (lo..hi).toList()
            else (1..KEY_PROBES).map { lo + ((hi - lo).toLong() * it / (KEY_PROBES + 1)).toInt() }
            val found = HashMap<Int, String>()
            c.query(
                "SELECT id, trad, simp, reading_canonical, reading_display, natural_key FROM entry WHERE id IN (SELECT value FROM json_each(?))",
                { it.bindText(1, Codec.jsonIntArray(places.map(::idAt))) },
            ) {
                found[it.getLong(0).toInt()] = if (it.isNull(5)) Codec.naturalKey(it.getText(1), it.getText(2), it.getText(3), if (it.isNull(4)) null else it.getText(4))
                else Codec.hex(it.getBlob(5))
            }
            for (place in places) {
                val sign = found[idAt(place)].orEmpty().compareTo(key)
                if (sign == 0) return idAt(place)
                if (sign < 0) lo = place + 1 else {
                    hi = place - 1
                    break
                }
            }
        }
        return null
    }

    private fun projOf(st: SQLiteStatement, o: Int): Proj = Proj(
        st.getLong(o).toInt(), st.getLong(o + 1).toInt(), st.getLong(o + 2).toInt(), st.getLong(o + 3).toInt(),
        if (st.isNull(o + 4)) -1 else st.getLong(o + 4).toInt(), if (st.isNull(o + 5)) -1 else st.getLong(o + 5).toInt(),
        if (st.isNull(o + 6)) NO_ULP else st.getLong(o + 6).toInt(), st.getLong(o + 7).toInt(),
    )

    /** Ranking projections without definitions (DATA-078). */
    suspend fun projections(ids: IntArray): Map<Int, Proj> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, Proj>(ids.size * 2)
        read { c ->
            c.query("SELECT $PROJ_COLS FROM entry e WHERE e.id IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(ids)) }) {
                val p = projOf(it, 0)
                out[p.id] = p
            }
        }
        return out
    }

    /**
     * The first [limit] of [ids] in the order of [Ranking.comparator] for candidates that differ only in
     * their match class ([classes], 0…7): SQLite ranks them, so that of the 37,000 entries whose
     * definition holds "to" only those that can be shown are read.
     */
    suspend fun topProjections(ids: IntArray, classes: IntArray, limit: Int): List<Proj> {
        val out = ArrayList<Proj>(limit)
        val keys = Codec.jsonIntArray(IntArray(ids.size) { (ids[it] shl 3) or classes[it] })
        read { c -> c.query(TOP_SQL, { it.bindText(1, keys); it.bindLong(2, limit.toLong()) }) { out.add(projOf(it, 0)) } }
        return out
    }

    private val TOP_SQL: String = run {
        val caps = Ranking.HSK_RANK_CAPS
        val cap = "CASE min($HSK_LEVEL_SQL, ${caps.size - 1}) " + (1 until caps.size).joinToString(" ") { "WHEN $it THEN ${caps[it]}" } + " ELSE ${Int.MAX_VALUE} END"
        "SELECT $PROJ_COLS FROM json_each(?) j JOIN entry e ON e.id = j.value >> 3 " +
            "ORDER BY (e.flags & $FLAG_UNIHAN) <> 0, j.value & 7, min(e.freq_rank, $cap), e.freq_rank, e.char_count, " +
            "(e.flags & $FLAG_PROPER) <> 0, (e.flags >> 4) & 15, e.id LIMIT ?"
    }

    /** Projection plus the columns pattern search and verification need. */
    class Form(val proj: Proj, val trad: String, val simp: String, val syllables: String, val tones: ByteArray)

    suspend fun forms(ids: IntArray): Map<Int, Form> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, Form>(ids.size * 2)
        read { c ->
            c.query(
                "SELECT $PROJ_COLS, e.trad, e.simp, e.syllables, e.tones, e.reading_canonical FROM entry e WHERE e.id IN (SELECT value FROM json_each(?))",
                { it.bindText(1, Codec.jsonIntArray(ids)) },
            ) {
                val p = projOf(it, 0)
                if (it.isNull(10) || it.isNull(11)) {
                    val parsed = com.szdict.core.api.Romanisation.parseCanonical(it.getText(12))
                    out[p.id] = Form(p, it.getText(8), it.getText(9), parsed.first.joinToString(" "), ByteArray(parsed.second.size) { i -> parsed.second[i].toByte() })
                } else out[p.id] = Form(p, it.getText(8), it.getText(9), it.getText(10), it.getBlob(11))
            }
        }
        return out
    }

    // ---- headword index ----

    /** Exact headword lookup for many keys at once (DATA-071), with ranking projections. */
    suspend fun headwordExact(keys: Collection<String>): Map<String, List<HeadHit>> {
        if (keys.isEmpty()) return emptyMap()
        val out = HashMap<String, MutableList<HeadHit>>()
        read { c ->
            c.query(
                "SELECT h.key, h.kind, $PROJ_COLS FROM headword h JOIN entry e ON e.id = h.entry_id WHERE h.key IN (SELECT value FROM json_each(?))",
                { it.bindText(1, Codec.jsonArray(keys)) },
            ) {
                val key = it.getText(0)
                out.getOrPut(key) { ArrayList(2) }.add(HeadHit(key, it.getLong(1).toInt(), projOf(it, 2)))
            }
        }
        return out
    }

    /** Entry ids per exact headword key, without projections: an index-only read for bulk counting. */
    suspend fun headwordIds(keys: Collection<String>): Map<String, IntArray> {
        if (keys.isEmpty()) return emptyMap()
        val acc = HashMap<String, ArrayList<Int>>()
        read { c ->
            c.query("SELECT h.key, h.entry_id FROM headword h WHERE h.key IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonArray(keys)) }) {
                val list = acc.getOrPut(it.getText(0)) { ArrayList(2) }
                val id = it.getLong(1).toInt()
                if (id !in list) list.add(id)
            }
        }
        return acc.mapValues { it.value.toIntArray() }
    }

    /** Headwords strictly longer than [prefix] that begin with it (all rows; rank before limiting, SRCH-071). */
    suspend fun headwordPrefix(prefix: String): List<HeadHit> {
        val out = ArrayList<HeadHit>()
        read { c ->
            c.query(
                "SELECT h.key, h.kind, $PROJ_COLS FROM headword h JOIN entry e ON e.id = h.entry_id WHERE h.key > ? AND h.key < ?",
                { it.bindText(1, prefix); it.bindText(2, upperBound(prefix)) },
            ) { out.add(HeadHit(it.getText(0), it.getLong(1).toInt(), projOf(it, 2))) }
        }
        return out
    }

    // ---- reading index ----

    /** One reading-index lookup: exact key ([hi] null) or the half-open range `[lo, hi)`, with an optional key glob. */
    class ReadSpec(val lo: String, val hi: String?, val glob: String? = null)

    suspend fun readings(specs: List<ReadSpec>): List<List<ReadHit>> {
        if (specs.isEmpty()) return emptyList()
        return read { c ->
            specs.map { spec ->
                val out = ArrayList<ReadHit>()
                val bounds = if (spec.hi == null) "r.key = ?" else "r.key >= ? AND r.key < ?"
                val filter = if (spec.glob == null) "" else " AND r.key GLOB ?"
                val sql = "SELECT r.key, r.alt, r.alt_note, r.tones, $PROJ_COLS FROM reading r JOIN entry e ON e.id = r.entry_id WHERE $bounds$filter"
                c.query(sql, {
                    it.bindText(1, spec.lo)
                    if (spec.hi != null) it.bindText(2, spec.hi)
                    if (spec.glob != null) it.bindText(if (spec.hi == null) 2 else 3, spec.glob)
                }) {
                    out.add(
                        ReadHit(
                            it.getText(0), it.getLong(1).toInt(), if (it.isNull(2)) -1 else it.getLong(2).toInt(),
                            if (it.isNull(3)) null else it.getBlob(3), projOf(it, 4),
                        ),
                    )
                }
                out
            }
        }
    }

    // ---- posting lists ----

    /**
     * Entries whose simplified or traditional form holds [needle] (a matching key) after its first
     * character (DATA-074): the entries of all its Hanzi in `char_idx`, then a look at their forms.
     * The rare needle with another character (卡拉ok) also goes through the list under `''`: the
     * entries with such a character at all.
     */
    suspend fun containing(needle: String): List<Proj> {
        val chars = needle.cps().distinct()
        val hanzi = chars.filter { isHanzi(it) }.map { cpToString(it) }
        val plain = hanzi.size == chars.size
        val postings = charPostings(if (plain) hanzi else hanzi + "")
        if (hanzi.any { it !in postings }) return emptyList()
        val lists = postings.values.sortedBy { it.size }
        var ids = lists.firstOrNull() ?: return emptyList()
        for (list in lists.drop(1)) {
            val here = ids.toHashSet()
            ids = list.filter { it in here }.toIntArray()
        }
        if (ids.isEmpty()) return emptyList()
        if (!plain) return forms(ids).values.filter { f ->
            Normaliser.matchingKey(f.simp).indexOf(needle, 1) > 0 || Normaliser.matchingKey(f.trad).indexOf(needle, 1) > 0
        }.map { it.proj }
        val out = ArrayList<Proj>()
        read { c ->
            c.query(
                "SELECT $PROJ_COLS FROM entry e WHERE e.id IN (SELECT value FROM json_each(?1)) AND (instr(substr(e.simp, 2), ?2) > 0 OR instr(substr(e.trad, 2), ?2) > 0)",
                { it.bindText(1, Codec.jsonIntArray(ids)); it.bindText(2, needle) },
            ) { out.add(projOf(it, 0)) }
        }
        return out
    }

    /** Character postings in (frequency rank, id) order (DATA-075). */
    suspend fun charPostings(chars: Collection<String>, limit: Int = Int.MAX_VALUE): Map<String, IntArray> {
        if (chars.isEmpty()) return emptyMap()
        val out = HashMap<String, IntArray>()
        read { c ->
            c.query("SELECT ch, postings FROM char_idx WHERE ch IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonArray(chars)) }) {
                out[it.getText(0)] = Codec.plainIds(it.getBlob(1), limit)
            }
        }
        return out
    }

    /** English postings: parallel arrays of entry id and `sense << 2 | flags`, sorted by (entry, sense). */
    class EnPostings(val token: String, val ids: IntArray, val senses: IntArray)

    private fun enPostings(token: String, blob: ByteArray): EnPostings {
        val ids = IntArray(blob.size / 2 + 1)
        val senses = IntArray(blob.size / 2 + 1)
        val r = VarintReader(blob)
        var n = 0
        var prev = 0
        while (r.hasMore) {
            prev += r.next()
            ids[n] = prev
            senses[n] = r.next()
            n++
        }
        return EnPostings(token, ids.copyOf(n), senses.copyOf(n))
    }

    /** Exact token, or every token starting with [token] when [prefix] (SRCH-045). */
    suspend fun englishPostings(token: String, prefix: Boolean): List<EnPostings> {
        val out = ArrayList<EnPostings>()
        read { c ->
            if (prefix) {
                c.query("SELECT token, postings FROM en_token WHERE token >= ? AND token < ?", { it.bindText(1, token); it.bindText(2, upperBound(token)) }) {
                    out.add(enPostings(it.getText(0), it.getBlob(1)))
                }
            } else {
                c.query("SELECT token, postings FROM en_token WHERE token = ?", { it.bindText(1, token) }) {
                    out.add(enPostings(it.getText(0), it.getBlob(1)))
                }
            }
        }
        return out
    }

    /** `within` rows per entry as flat (start, length, entry id) triples (DATA-101). */
    suspend fun within(entryIds: Collection<Int>): Map<Int, IntArray> {
        if (entryIds.isEmpty()) return emptyMap()
        val out = HashMap<Int, IntArray>()
        read { c ->
            c.query("SELECT entry_id, rows FROM within WHERE entry_id IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(entryIds)) }) {
                out[it.getLong(0).toInt()] = Codec.plainIds(it.getBlob(1))
            }
        }
        return out
    }

    suspend fun mergeGroups(ids: Collection<Int>): Map<Int, MergeGroup> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, MergeGroup>()
        val missing = ArrayList<Int>()
        cacheLock.withLock { for (id in ids) mergeCache[id]?.let { out[id] = it } ?: missing.add(id) }
        if (missing.isNotEmpty()) {
            read { c ->
                c.query("SELECT id, script, members, variants FROM merge_group WHERE id IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(missing)) }) {
                    val variants = try {
                        Codec.json.decodeFromString(ListSerializer(String.serializer()), it.getText(3))
                    } catch (e: Exception) {
                        emptyList()
                    }
                    val g = MergeGroup(it.getLong(0).toInt(), it.getLong(1).toInt(), Codec.plainIds(it.getBlob(2)), variants)
                    out[g.id] = g
                }
            }
            cacheLock.withLock {
                if (mergeCache.size > 4000) mergeCache.clear()
                for (id in missing) out[id]?.let { mergeCache[id] = it }
            }
        }
        return out
    }

    /** Natural-log probability per surface form (DATA-110/113); absent keys are not in the map. */
    suspend fun wordLogProbs(keys: Collection<String>): Map<String, Double> {
        if (keys.isEmpty()) return emptyMap()
        val out = HashMap<String, Double>()
        read { c ->
            c.query("SELECT key, log_prob FROM word_freq WHERE key IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonArray(keys)) }) {
                out[it.getText(0)] = it.getDouble(1)
            }
        }
        return out
    }

    /** Corpus counts of the given lowercase words that are common English words. */
    suspend fun englishWordCounts(words: Collection<String>): Map<String, Long> {
        if (!hasEnglishWords || words.isEmpty()) return emptyMap()
        val out = HashMap<String, Long>()
        read { c ->
            c.query("SELECT word, freq FROM english_word WHERE word IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonArray(words)) }) {
                out[it.getText(0)] = it.getLong(1)
            }
        }
        return out
    }

    /** Share of English running text taken by the common words that begin with [prefix] (the word itself included). */
    suspend fun englishPrefixShare(prefix: String): Double {
        if (!hasEnglishWords || prefix.isEmpty()) return 0.0
        var sum = 0L
        read { c ->
            c.query("SELECT COALESCE(SUM(freq), 0) FROM english_word WHERE word >= ? AND word < ?", { it.bindText(1, prefix); it.bindText(2, upperBound(prefix)) }) {
                sum = it.getLong(0)
            }
        }
        return sum / englishTotal
    }

    // ---- small tables (read once) ----

    private var inventoryCache: Inventory? = null
    suspend fun inventory(): Inventory = inventoryCache ?: read { c ->
        val syl = ArrayList<Pair<Int, String>>()
        c.query("SELECT value, idx FROM syllable", {}) { syl.add(it.getLong(1).toInt() to it.getText(0)) }
        val n = (syl.maxOfOrNull { it.first } ?: -1) + 1
        val list = MutableList(n) { "" }
        for ((i, s) in syl) list[i] = s
        val aliases = HashMap<String, String>()
        c.query("SELECT src, dst FROM syllable_alias", {}) { aliases[it.getText(0)] = it.getText(1) }
        val abbr = ArrayList<Pair<String, String>>()
        c.query("SELECT abbrev, syllable FROM syllable_abbrev", {}) { abbr.add(it.getText(0) to it.getText(1)) }
        Inventory(list, aliases, abbr)
    }.also { inventoryCache = it }

    private var labelCache: Map<String, Label>? = null
    suspend fun labels(): Map<String, Label> = labelCache ?: read { c ->
        val out = HashMap<String, Label>()
        c.query("SELECT key, en, zh_hans, zh_hant FROM label", {}) {
            out[it.getText(0)] = Label(it.getText(0), it.getText(1), if (it.isNull(2)) "" else it.getText(2), if (it.isNull(3)) "" else it.getText(3))
        }
        out
    }.also { labelCache = it }

    private var posCache: Map<String, Label>? = null
    suspend fun posLabels(): Map<String, Label> = posCache ?: read { c ->
        val out = HashMap<String, Label>()
        c.query("SELECT token, en, zh_hans, zh_hant FROM hsk_pos_label", {}) {
            out[it.getText(0)] = Label(it.getText(0), it.getText(1), if (it.isNull(2)) "" else it.getText(2), if (it.isNull(3)) "" else it.getText(3))
        }
        out
    }.also { posCache = it }

    suspend fun popular(): IntArray = read { c ->
        val out = ArrayList<Int>()
        c.query("SELECT entry_id FROM popular ORDER BY rank", {}) { out.add(it.getLong(0).toInt()) }
        out.toIntArray()
    }

    // ---- HSK ----

    private val hskMemberships = """
        WITH memberships AS (
            SELECT row_id, level, entry_id, simp, sort_key FROM hsk_row
            UNION ALL
            SELECT h.row_id, json_extract(extra.value, '$.l'), h.entry_id, h.simp, h.sort_key
            FROM hsk_row h, json_each(h.extra_levels) extra
        )
    """.trimIndent()

    suspend fun hskRows(levels: IntRange): List<HskRow> = read { c ->
        val out = ArrayList<HskRow>()
        c.query(
            """$hskMemberships
                SELECT m.row_id, m.level, m.entry_id
                FROM memberships m JOIN entry e ON e.id = m.entry_id
                WHERE m.level BETWEEN ? AND ?
                ORDER BY m.level, e.reading_source = 5, m.sort_key, m.simp, m.row_id
            """.trimIndent(),
            { it.bindLong(1, levels.first.toLong()); it.bindLong(2, levels.last.toLong()) },
        ) {
            out.add(HskRow(it.getLong(0).toInt(), it.getLong(1).toInt(), it.getLong(2).toInt()))
        }
        out
    }

    /** The entries of HSK [level], the most used first; words the count does not know come last in the order of the syllabus. */
    suspend fun hskByUse(level: Int): List<Int> = read { c ->
        val out = LinkedHashSet<Int>()
        if ("hsk_row" in tables) c.query(
            "SELECT h.entry_id FROM hsk_row h JOIN entry e ON e.id = h.entry_id WHERE h.level = ? ORDER BY e.freq_rank, h.ord",
            { it.bindLong(1, level.toLong()) },
        ) { out += it.getLong(0).toInt() }
        out.toList()
    }

    /** The [limit] most used entries with their simplified spelling: no names, and of several readings only the first. */
    suspend fun mostUsed(limit: Int): List<Pair<String, NewWord>> {
        val levels = hskEntryLevels()
        return read { c ->
            val out = ArrayList<Pair<String, NewWord>>()
            c.query(
                "SELECT id, simp FROM entry WHERE freq_rank <= ? AND flags & ${FLAG_PROPER or FLAG_UNIHAN or (15 shl 4)} = 0 ORDER BY freq_rank, id",
                { it.bindLong(1, limit.toLong()) },
            ) { val id = it.getLong(0).toInt(); out += it.getText(1) to NewWord(id, levels[id]) }
            out
        }
    }

    suspend fun hskCharRows(levels: IntRange): List<HskCharRow> = read { c ->
        val out = ArrayList<HskCharRow>()
        c.query(
            "SELECT ch, level, writing, entry_id FROM hsk_char WHERE level >= ? AND level <= ? ORDER BY level, ord",
            { it.bindLong(1, levels.first.toLong()); it.bindLong(2, levels.last.toLong()) },
        ) { out.add(HskCharRow(it.getText(0), it.getLong(1).toInt(), !it.isNull(2) && it.getLong(2) != 0L, if (it.isNull(3)) -1 else it.getLong(3).toInt())) }
        out
    }

    /** The lowest level each entry is taught at (SET-030). Empty in a dataset without HSK. */
    suspend fun hskEntryLevels(): Map<Int, Int> = read { c ->
        val out = HashMap<Int, Int>()
        if ("hsk_row" in tables) c.query("$hskMemberships SELECT entry_id, MIN(level) FROM memberships GROUP BY entry_id", {}) {
            if (!it.isNull(0)) out[it.getLong(0).toInt()] = it.getLong(1).toInt()
        }
        // 裏 is 裡 in another spelling, and 里 a word of its own that HSK writes the same: their cards have the level too.
        if ("hsk_row" in tables) c.query(
            "SELECT e.id, json_extract(v.value, '$.l') FROM entry e, json_each(e.hsk_via) v WHERE e.hsk_via <> '' " +
                "UNION ALL SELECT a.value, h.level FROM hsk_row h, json_each(h.also_entry_ids) a WHERE h.also_entry_ids <> '[]'", {},
        ) {
            val id = it.getLong(0).toInt()
            val level = it.getLong(1).toInt()
            out[id] = minOf(level, out[id] ?: level)
        }
        out
    }

    /** The level each recognition character is taught at (SET-030). */
    suspend fun hskCharacterLevels(): Map<String, Int> = read { c ->
        val out = HashMap<String, Int>()
        if ("hsk_char" in tables) c.query("SELECT ch, MIN(level) FROM hsk_char GROUP BY ch", {}) { out[it.getText(0)] = it.getLong(1).toInt() }
        out
    }

    /** Per level: (syllabus memberships, distinct linked entries, recognition characters). */
    suspend fun hskCounts(): Map<Int, IntArray> = read { c ->
        val out = HashMap<Int, IntArray>()
        c.query("$hskMemberships SELECT level, COUNT(*), COUNT(DISTINCT entry_id) FROM memberships GROUP BY level", {}) {
            out[it.getLong(0).toInt()] = intArrayOf(it.getLong(1).toInt(), it.getLong(2).toInt(), 0)
        }
        c.query("SELECT level, COUNT(*) FROM hsk_char GROUP BY level", {}) {
            out.getOrPut(it.getLong(0).toInt()) { IntArray(3) }[2] = it.getLong(1).toInt()
        }
        out
    }

    /** Candidates of the daily pick (SET-063): distinct primary entry ids of the masked levels, ascending. */
    /** Keep the daily selection's stable ordering without returning the whole list to the caller. */
    suspend fun dailyEntryId(levelMask: Int, index: (Int) -> Int): Int? {
        val levels = (1..7).filter { levelMask and (1 shl (it - 1)) != 0 }
        if (levels.isEmpty()) return null
        val filter = "FROM hsk_row WHERE level IN (${levels.joinToString(",")})"
        return read { c ->
            var count = 0
            c.query("SELECT COUNT(DISTINCT entry_id) $filter", {}) { count = it.getLong(0).toInt() }
            val offset = index(count)
            var id: Int? = null
            if (offset in 0 until count) {
                c.query("SELECT DISTINCT entry_id $filter ORDER BY entry_id LIMIT 1 OFFSET ?", {
                    it.bindLong(1, offset.toLong())
                }) { id = it.getLong(0).toInt() }
            }
            id
        }
    }

    // ---- language-model companion ----

    /** First-letter postings: exact keys plus every key strictly extending one of [prefixes] (DATA-151). */
    suspend fun abbrevPostings(exact: Collection<String>, prefixes: Collection<String>): Map<String, List<AbbrPosting>> {
        val db = lm ?: return emptyMap()
        if (exact.isEmpty() && prefixes.isEmpty()) return emptyMap()
        val out = HashMap<String, List<AbbrPosting>>()
        withContext(io) {
            db.use { c ->
                fun decode(blob: ByteArray): List<AbbrPosting> {
                    val r = VarintReader(blob)
                    val n = r.next()
                    val list = ArrayList<AbbrPosting>(n)
                    repeat(n) {
                        if (!r.hasMore) return list
                        val id = r.next()
                        val word = r.next()
                        val uni = r.byte()
                        val alt = r.byte()
                        val k = r.byte()
                        list.add(AbbrPosting(id, word, uni, alt, IntArray(k) { r.next() }))
                    }
                    return list
                }
                if (exact.isNotEmpty()) {
                    c.query("SELECT key, postings FROM abbr_idx WHERE key IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonArray(exact)) }) {
                        out[it.getText(0)] = decode(it.getBlob(1))
                    }
                }
                for (p in prefixes) {
                    c.query("SELECT key, postings FROM abbr_idx WHERE key > ? AND key < ?", { it.bindText(1, p); it.bindText(2, upperBound(p)) }) {
                        val key = it.getText(0)
                        if (key !in out) out[key] = decode(it.getBlob(1))
                    }
                }
            }
        }
        return out
    }

    private var codebookCache: Array<DoubleArray>? = null

    /**
     * Codebooks by kind (DATA-154, DATA-156): 0 unigram, 1 bigram, 2 backoff — the segmentation model —
     * and 3 bigram2, 4 bigram2 backoff, 5 trigram, 6 trigram backoff, 7 unigram2 — the combination model.
     */
    suspend fun codebooks(): Array<DoubleArray> {
        codebookCache?.let { return it }
        val db = lm ?: return Array(CODEBOOK_KINDS) { DoubleArray(256) }
        val books = Array(CODEBOOK_KINDS) { DoubleArray(256) { -30.0 } }
        withContext(io) {
            db.use { c ->
                c.query("SELECT kind, code, value FROM lm_codebook", {}) {
                    val k = it.getLong(0).toInt()
                    val code = it.getLong(1).toInt()
                    if (k in 0 until CODEBOOK_KINDS && code in 0..255) books[k][code] = it.getDouble(2)
                }
            }
        }
        codebookCache = books
        return books
    }

    private var lmTableCache: Set<String>? = null

    /** Tables of the companion file, read once (a companion built before DATA-156 lacks the combination model). */
    private suspend fun lmTables(): Set<String> {
        lmTableCache?.let { return it }
        val db = lm ?: return emptySet()
        val out = HashSet<String>()
        withContext(io) { db.use { c -> c.query("SELECT name FROM sqlite_master WHERE type = 'table'", {}) { out.add(it.getText(0)) } } }
        lmTableCache = out
        return out
    }

    /** The companion carries the combination bigrams and unigram (`bigram2`, `unigram2`, DATA-156). */
    suspend fun hasNgram2(): Boolean = lmTables().let { "bigram2" in it && "unigram2" in it }

    /** The companion carries the combination trigrams (`trigram`, DATA-156). */
    suspend fun hasTrigram(): Boolean = hasNgram2() && "trigram" in lmTables()

    /** Segmentation bigram blocks of the given left words, one batched read (DATA-153). */
    suspend fun bigramBlocks(lefts: Collection<Int>): Map<Int, BigramBlock> = blocks("bigram", lefts, 1, 2)

    /** Combination bigram blocks of the given left words (`bigram2`, DATA-156), one batched read. */
    suspend fun bigram2Blocks(lefts: Collection<Int>): Map<Int, BigramBlock> = blocks("bigram2", lefts, 3, 4)

    private suspend fun blocks(table: String, lefts: Collection<Int>, valueKind: Int, backoffKind: Int): Map<Int, BigramBlock> {
        val db = lm ?: return emptyMap()
        if (lefts.isEmpty()) return emptyMap()
        val books = codebooks()
        val out = HashMap<Int, BigramBlock>()
        withContext(io) {
            db.use { c ->
                c.query("SELECT left, block FROM $table WHERE left IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(lefts)) }) {
                    val blob = it.getBlob(1)
                    if (blob.isEmpty()) return@query
                    out[it.getLong(0).toInt()] = Codec.successorBlock(VarintReader(blob), books[valueKind], books[backoffKind])
                }
            }
        }
        return out
    }

    /** Combination unigram (`u2`, DATA-156) of the given LM words, one batched read of their 256-word blocks. */
    suspend fun unigram2(words: Collection<Int>): Map<Int, Double> {
        val db = lm ?: return emptyMap()
        if (words.isEmpty()) return emptyMap()
        val book = codebooks()[7]
        val out = HashMap<Int, Double>()
        val byBlock = words.groupBy { it ushr 8 }
        withContext(io) {
            db.use { c ->
                c.query("SELECT block, codes FROM unigram2 WHERE block IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(byBlock.keys)) }) {
                    val codes = it.getBlob(1)
                    for (w in byBlock[it.getLong(0).toInt()].orEmpty()) {
                        val i = w and 0xFF
                        if (i < codes.size) out[w] = book[codes[i].toInt() and 0xFF]
                    }
                }
            }
        }
        return out
    }

    /**
     * Trigram rows of the given contexts `(w1 shl 17) or w2` (DATA-156), one batched read: each context
     * lives in the page of its first word with the greatest key at or below it. Absent contexts are
     * absent from the result.
     */
    suspend fun trigramContexts(contexts: Collection<Long>): Map<Long, BigramBlock> {
        val db = lm ?: return emptyMap()
        if (contexts.isEmpty()) return emptyMap()
        val books = codebooks()
        val wanted = contexts.toHashSet()
        val out = HashMap<Long, BigramBlock>()
        val seenPages = HashSet<Long>()
        withContext(io) {
            db.use { c ->
                c.query(
                    "SELECT t.key, t.block FROM json_each(?) j JOIN trigram t ON t.key = " +
                        "(SELECT max(key) FROM trigram WHERE key <= j.value AND key >= ((j.value >> $WORD_BITS) << $WORD_BITS))",
                    { it.bindText(1, Codec.jsonLongArray(contexts)) },
                ) {
                    val key = it.getLong(0)
                    if (!seenPages.add(key)) return@query
                    Codec.trigramPage(key, it.getBlob(1), books[5], books[6]) { ctx, block -> if (ctx in wanted) out[ctx] = block }
                }
            }
        }
        return out
    }

    /** LM word id and unigram log-probability per entry (lm_entry). */
    suspend fun lmEntries(ids: Collection<Int>): Map<Int, Pair<Int, Double>> {
        val db = lm ?: return emptyMap()
        if (ids.isEmpty()) return emptyMap()
        val books = codebooks()
        val out = HashMap<Int, Pair<Int, Double>>()
        withContext(io) {
            db.use { c ->
                c.query("SELECT entry_id, lm_word, lm_unigram FROM lm_entry WHERE entry_id IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(ids)) }) {
                    out[it.getLong(0).toInt()] = it.getLong(1).toInt() to books[0][it.getLong(2).toInt() and 0xFF]
                }
            }
        }
        return out
    }

    // ---- everything at once, for cutting whole books into words (TXT-145) ----

    /** Flags of every entry, by id. */
    suspend fun allEntryFlags(): ShortArray {
        var out = ShortArray(1 shl 18)
        var size = 0
        read { c ->
            c.query("SELECT id, flags FROM entry", { }) {
                val id = it.getLong(0).toInt()
                if (id >= out.size) out = out.copyOf(maxOf(id + 1, out.size * 2))
                out[id] = it.getLong(1).toShort()
                size = maxOf(size, id + 1)
            }
        }
        return out.copyOf(size)
    }

    /** Every spelling with the entries it stands for, in the order [headwordExact] gives them. */
    suspend fun eachHeadword(row: (key: String, entryId: Int) -> Unit) = read { c ->
        c.query("SELECT key, entry_id FROM headword ORDER BY key, entry_id, kind", { }) { row(it.getText(0), it.getLong(1).toInt()) }
    }

    /** Model word (-1 for none) and unigram code of every entry, by id. */
    class LmEntries(val words: IntArray, val unigrams: ByteArray)

    suspend fun allLmEntries(size: Int): LmEntries {
        val out = LmEntries(IntArray(size) { -1 }, ByteArray(size))
        val db = lm ?: return out
        withContext(io) {
            db.use { c ->
                c.query("SELECT entry_id, lm_word, lm_unigram FROM lm_entry", { }) {
                    val id = it.getLong(0).toInt()
                    if (id < size) { out.words[id] = it.getLong(1).toInt(); out.unigrams[id] = it.getLong(2).toByte() }
                }
            }
        }
        return out
    }

    suspend fun unigramBook(): DoubleArray = codebooks()[0]

    /** The segmentation bigram blocks of every left word, by word. */
    suspend fun allBigramBlocks(): Array<BigramBlock?> {
        val db = lm ?: return emptyArray()
        val books = codebooks()
        var out = arrayOfNulls<BigramBlock>(1 shl 16)
        withContext(io) {
            db.use { c ->
                c.query("SELECT left, block FROM bigram", { }) {
                    val blob = it.getBlob(1)
                    if (blob.isEmpty()) return@query
                    val left = it.getLong(0).toInt()
                    if (left >= out.size) out = out.copyOf(maxOf(left + 1, out.size * 2))
                    out[left] = Codec.successorBlock(VarintReader(blob), books[1], books[2])
                }
            }
        }
        return out
    }

    /** The reading of entries; a name is read like the word it is made of. */
    suspend fun readings(ids: Collection<Int>): Map<Int, String> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, String>(ids.size * 2)
        read { c ->
            c.query("SELECT id, reading_canonical FROM entry WHERE id IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(ids)) }) {
                out[it.getLong(0).toInt()] = it.getText(1).lowercase()
            }
        }
        return out
    }

    /** Traditional and simplified spelling of entries, without the rest. */
    suspend fun spellings(ids: Collection<Int>): Map<Int, Pair<String, String>> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, Pair<String, String>>(ids.size * 2)
        read { c ->
            c.query("SELECT id, trad, simp FROM entry WHERE id IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(ids)) }) {
                out[it.getLong(0).toInt()] = it.getText(1) to it.getText(2)
            }
        }
        return out
    }

    private val wordChoiceLock = kotlinx.coroutines.sync.Mutex()
    private var wordChoice: com.szdict.core.engine.WordChoice? = null
    private var wordChoiceFrom: Db? = null

    /** The model that picks among the entries of a word (`word_choice` of the companion), or null where the companion has none. */
    suspend fun wordChoice(): com.szdict.core.engine.WordChoice? {
        val db = lm ?: return null
        return wordChoiceLock.withLock {
            if (wordChoiceFrom !== db) {
                wordChoice = withContext(io) {
                    try {
                        val parts = HashMap<String, ByteArray>()
                        db.use { c -> c.query("SELECT name, data FROM word_choice", {}) { parts[it.getText(0)] = it.getBlob(1) } }
                        com.szdict.core.engine.WordChoice(parts.getValue("model"), parts.getValue("forms").decodeToString())
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
                wordChoiceFrom = db
            }
            wordChoice
        }
    }

    // ---- English pack (SCHEMA `packs/english.db`) ----

    @kotlin.concurrent.Volatile
    private var englishDb: Db? = null
    private var englishDict: ByteArray? = null
    private var englishLoading = false
    private var englishRetryAfter: kotlin.time.TimeMark? = null
    private var englishFailed = false

    private suspend fun openEnglish(): Db? {
        val db = runCatching { Db.open(englishPath, 2) }.getOrNull() ?: return null
        val ok = runCatching {
            db.use { c ->
                var tables = 0
                c.query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name IN ('en', 'en_form', 'body')", {}) { tables = it.getLong(0).toInt() }
                if (tables < 3) return@use false
                var dict: ByteArray? = null
                runCatching { c.query("SELECT dict FROM body_dict ORDER BY id LIMIT 1", {}) { dict = it.getBlob(0) } }
                englishDict = dict
                true
            }
        }.getOrDefault(false)
        if (!ok) {
            db.close()
            return null
        }
        return db
    }

    /**
     * The English pack, or null while it is absent. Where packs are fetched on first need (Web,
     * ARCH-143) a null answer also starts the fetch in the background; [lmGeneration] bumps once it
     * arrived so the current search runs again (ARCH-026).
     */
    suspend fun english(): Db? {
        englishDb?.let { return it }
        if (lazyCompanionFiles) {
            if (englishLoading || englishRetryAfter?.hasPassedNow() == false) return null
            englishLoading = true
            background.launch {
                val opened = openEnglish()
                if (opened != null) {
                    englishDb = opened
                    lmArrivals.value++
                } else {
                    englishRetryAfter = kotlin.time.TimeSource.Monotonic.markNow() + ENGLISH_RETRY
                }
                englishLoading = false
            }
            return null
        }
        if (englishFailed) return null
        return packLock.withLock {
            englishDb ?: if (!fileExists(englishPath)) null else withContext(io) { openEnglish() }.also {
                if (it == null) englishFailed = true else englishDb = it
            }
        }
    }

    /**
     * What each of [keys] answers to: the headwords with that key (kind 0, most useful first), then the
     * headwords it is an inflected form of (kind 1). A regular form is recognised by its ending
     * ([EnglishForms.stems]); `en_form` names the headword of the others (`went` → `go`).
     */
    suspend fun englishKeys(keys: Collection<String>): Map<String, List<EnKeyHit>> {
        val db = english() ?: return emptyMap()
        if (keys.isEmpty()) return emptyMap()
        val irregular = HashMap<String, MutableList<Pair<String, String?>>>()
        withContext(io) {
            db.use { c ->
                c.query("SELECT key, head, form FROM en_form WHERE key IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonArray(keys)) }) {
                    irregular.getOrPut(it.getText(0)) { ArrayList(1) }.add(it.getText(1) to if (it.isNull(2)) null else it.getText(2))
                }
            }
        }
        val stems = keys.toSet().associateWith { EnglishForms.stems(it) }
        val heads = englishHeads(stems.keys + stems.values.flatten() + irregular.values.flatMap { l -> l.map { it.first } })
        val out = HashMap<String, List<EnKeyHit>>()
        for ((key, regular) in stems) {
            val given = irregular[key].orEmpty().toMap()
            val lemmas = (regular + given.keys).distinct().flatMap { stem ->
                heads[stem].orEmpty().mapIndexedNotNull { i, head ->
                    val own = head.forms.filter { EnglishIndex.keyOf(it.second) == key }.map { it.first }.joinToString("")
                    val codes = (if (i == 0) given[stem] else null) ?: EnglishForms.ordered(own)
                    if (codes.isEmpty()) null else EnKeyHit(head, 1, codes)
                }
            }.sortedWith(compareBy({ it.head.use }, { it.head.id }))
            val hits = heads[key].orEmpty().map { EnKeyHit(it, 0, "") } + lemmas
            if (hits.isNotEmpty()) out[key] = hits
        }
        return out
    }

    /** Headwords by key; those of one key (polish, Polish) the most useful first. */
    suspend fun englishHeads(keys: Collection<String>): Map<String, List<EnHead>> {
        val db = english() ?: return emptyMap()
        val out = HashMap<String, MutableList<EnHead>>()
        withContext(io) {
            db.use { c ->
                c.query("SELECT key, id, word, use, phon, forms FROM en WHERE key IN (SELECT value FROM json_each(?)) ORDER BY key, id", { it.bindText(1, Codec.jsonArray(keys)) }) {
                    val key = it.getText(0)
                    val word = if (it.isNull(2)) key else it.getText(2)
                    out.getOrPut(key) { ArrayList(1) }.add(
                        EnHead(it.getLong(1).toInt(), key, word, it.getLong(3).toInt(), if (it.isNull(4)) null else it.getText(4), EnglishForms.decode(word, if (it.isNull(5)) null else it.getText(5))),
                    )
                }
            }
        }
        return out
    }

    /** Keys of the headwords that hold [key] as whole words among others, by usefulness (a scan of the keys). */
    suspend fun englishContaining(key: String): List<String> {
        val db = english() ?: return emptyList()
        val out = LinkedHashSet<String>()
        withContext(io) {
            db.use { c ->
                c.query(
                    "SELECT key FROM en WHERE length(key) > length(?1) AND instr(' ' || key || ' ', ' ' || ?1 || ' ') > 0 ORDER BY use, id",
                    { it.bindText(1, key) },
                ) { out.add(it.getText(0)) }
            }
        }
        return out.toList()
    }

    /** The translation lines of the headwords [ids]. */
    suspend fun englishLines(ids: Collection<Int>): Map<Int, List<String>> {
        val db = english() ?: return emptyMap()
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, List<String>>()
        fun linesOf(text: String) = text.split('\n').map { l -> l.trim() }.filter { l -> l.isNotEmpty() }
        if (sqliteReadsBodies) {
            withContext(io) {
                db.use { c -> c.query(bodyLines('\u0000'), { it.bindText(1, Codec.jsonIntArray(ids.toSet())) }) { out[it.getLong(0).toInt()] = linesOf(it.getText(1)) } }
            }
            return out
        }
        val byBlock = ids.toSet().groupBy { it / BODY_BLOCK }
        withContext(io) {
            db.use { c ->
                c.query("SELECT block, data FROM body WHERE block IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(byBlock.keys)) }) {
                    val texts = com.szdict.core.engine.inflateRaw(it.getBlob(1), englishDict).decodeToString().split('\u0000')
                    for (id in byBlock[it.getLong(0).toInt()].orEmpty()) {
                        out[id] = linesOf(texts.getOrElse(id % BODY_BLOCK) { "" })
                    }
                }
            }
        }
        return out
    }

    // ---- packs ----

    private suspend fun pack(path: String, current: Db?, set: (Db) -> Unit): Db? {
        current?.let { return it }
        return packLock.withLock {
            if (!fileExists(path)) null else withContext(io) { runCatching { Db.open(path, 1) }.getOrNull() }?.also(set)
        }
    }

    // ---- grammar pack (SCHEMA `packs/grammar.db`) ----

    class GrammarPointRow(val id: Int, val level: Int, val category: Label, val hans: String, val hant: String, val gloss: Label)

    /** [title] is JSON runs, [levels] a JSON array. */
    class GrammarLessonRow(val id: String, val slug: String, val title: String, val levels: String)
    class GrammarRows(val points: List<GrammarPointRow>, val lessons: List<GrammarLessonRow>, val pointLessons: Map<Int, List<String>>)

    private suspend fun <T> grammar(block: suspend (Conn) -> T): T? {
        val db = pack(grammarPath, grammarDb) { grammarDb = it } ?: return null
        return withContext(io) { db.use(block) }
    }

    /** Every point and lesson title, without lesson bodies; null while the pack is absent. */
    suspend fun grammarCatalogue(): GrammarRows? = grammar { c ->
        val points = ArrayList<GrammarPointRow>(600)
        c.query(
            "SELECT p.id, p.level, c.id, c.en, c.hans, c.hant, p.hans, p.hant, p.gloss_en, p.gloss_hans, p.gloss_hant " +
                "FROM point p JOIN category c ON c.id = p.category ORDER BY p.level, p.ord", {},
        ) {
            points += GrammarPointRow(
                it.getLong(0).toInt(), it.getLong(1).toInt(), Label("grammar_category_${it.getLong(2)}", it.getText(3), it.getText(4), it.getText(5)),
                it.getText(6), it.getText(7), Label("grammar_point_${it.getLong(0)}", it.getText(8), it.getText(9), it.getText(10)),
            )
        }
        val lessons = ArrayList<GrammarLessonRow>(700)
        c.query("SELECT id, slug, title, levels FROM lesson", {}) { lessons += GrammarLessonRow(it.getText(0), it.getText(1), it.getText(2), it.getText(3)) }
        val links = HashMap<Int, MutableList<String>>()
        c.query("SELECT point, lesson FROM point_lesson ORDER BY point, ord", {}) { links.getOrPut(it.getLong(0).toInt()) { ArrayList(2) } += it.getText(1) }
        GrammarRows(points, lessons, links)
    }

    /** Mandarin natural keys (hex) of the words with lessons written like this. */
    suspend fun grammarKeysOf(simplified: String, traditional: String): List<String> = grammar { c ->
        val out = ArrayList<String>(1)
        c.query("SELECT lower(hex(key)) FROM word WHERE hans = ? AND hant = ? ORDER BY key", { it.bindText(1, simplified); it.bindText(2, traditional) }) { out += it.getText(0) }
        out
    }.orEmpty()

    /** Lesson ids of each natural key (hex) that has some, in the pack's order. */
    suspend fun grammarLessonIds(keys: List<String>): Map<String, List<String>> = grammar { c ->
        val out = HashMap<String, List<String>>()
        for (key in keys) {
            val blob = Codec.unhex(key) ?: continue
            val ids = ArrayList<String>()
            c.query("SELECT lesson FROM word_lesson WHERE key = ? ORDER BY ord", { it.bindBlob(1, blob) }) { ids += it.getText(0) }
            if (ids.isNotEmpty()) out[key] = ids
        }
        out
    }.orEmpty()

    /** Mandarin natural keys (hex) of the words with these numbers in example sentences; 0 has none. */
    suspend fun grammarSentenceKeys(numbers: Set<Int>): Map<Int, String> = grammar { c ->
        val out = HashMap<Int, String>()
        for (n in numbers) if (n > 0) c.query("SELECT lower(hex(key)) FROM sentence_word WHERE id = ?", { it.bindLong(1, n.toLong()) }) { out[n] = it.getText(0) }
        out
    }.orEmpty()

    /** The JSON body of a lesson. */
    suspend fun grammarBody(id: String): String? = grammar { c ->
        if (grammarDict == null) c.query("SELECT dict FROM body_dict ORDER BY id LIMIT 1", {}) { grammarDict = it.getBlob(0) }
        var body: String? = null
        c.query("SELECT body FROM lesson WHERE id = ?", { it.bindText(1, id) }) {
            body = com.szdict.core.engine.inflateRaw(it.getBlob(0), grammarDict).decodeToString()
        }
        body
    }

    suspend fun hasSentences(): Boolean = pack(sentencesPath, sentencesDb) { sentencesDb = it } != null
    suspend fun hasDecomposition(): Boolean = pack(decompPath, decompDb) { decompDb = it } != null

    /** Whether the packs are installed, without opening them (on Web an open is what fetches a pack, ARCH-143). */
    val sentencesInstalled: Boolean get() = sentencesDb != null || fileExists(sentencesPath)
    val decompositionInstalled: Boolean get() = decompDb != null || fileExists(decompPath)

    suspend fun sentenceIds(word: String): IntArray {
        val db = pack(sentencesPath, sentencesDb) { sentencesDb = it } ?: return IntArray(0)
        return withContext(io) {
            db.use { c ->
                var blob: ByteArray? = null
                c.query("SELECT ids FROM word_sentences WHERE word = ?", { it.bindText(1, word) }) { blob = it.getBlob(0) }
                Codec.plainIds(blob)
            }
        }
    }

    suspend fun sentences(ids: IntArray): Map<Int, SentenceRow> {
        val db = pack(sentencesPath, sentencesDb) { sentencesDb = it } ?: return emptyMap()
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, SentenceRow>()
        withContext(io) {
            db.use { c ->
                c.query("SELECT id, zh, zh_alt, en FROM sentence WHERE id IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonIntArray(ids)) }) {
                    out[it.getLong(0).toInt()] = SentenceRow(it.getLong(0).toInt(), it.getText(1), if (it.isNull(2)) it.getText(1) else it.getText(2), if (it.isNull(3)) "" else it.getText(3))
                }
            }
        }
        return out
    }

    suspend fun unicodeInfo(chars: Collection<String>): Map<String, CharacterInfo> {
        if (chars.isEmpty()) return emptyMap()
        val db = pack(decompPath, decompDb) { decompDb = it } ?: return emptyMap()
        val out = HashMap<String, CharacterInfo>()
        withContext(io) {
            db.use { c ->
                // Older offline packs only have the structural table.
                var available = false
                c.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name='character_info'", {}) { available = true }
                if (available) {
                    val list = ListSerializer(String.serializer())
                    c.query("SELECT ch, definition, simplified, traditional FROM character_info WHERE ch IN (SELECT value FROM json_each(?))",
                        { it.bindText(1, Codec.jsonArray(chars)) }) {
                        out[it.getText(0)] = CharacterInfo(
                            definition = if (it.isNull(1)) null else it.getText(1),
                            simplified = Codec.json.decodeFromString(list, it.getText(2)),
                            traditional = Codec.json.decodeFromString(list, it.getText(3)),
                        )
                    }
                }
            }
        }
        return out
    }

    /** Decomposition rows, one level per call (DATA-191). Null when the pack is absent. */
    suspend fun decompositions(chars: Collection<String>): Map<String, DecompRow>? {
        val db = pack(decompPath, decompDb) { decompDb = it } ?: return null
        if (chars.isEmpty()) return emptyMap()
        val out = HashMap<String, DecompRow>()
        withContext(io) {
            db.use { c ->
                c.query("SELECT ch, ids, parts, radical, strokes, name, svg FROM decomp WHERE ch IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonArray(chars)) }) {
                    val parts = try {
                        if (it.isNull(2)) emptyList() else Codec.json.decodeFromString(ListSerializer(String.serializer()), it.getText(2))
                    } catch (e: Exception) {
                        emptyList()
                    }
                    val ch = it.getText(0)
                    out[ch] = DecompRow(
                        ch, if (it.isNull(1)) "" else it.getText(1), parts, if (it.isNull(3)) null else it.getText(3),
                        if (it.isNull(4)) null else it.getLong(4).toInt(), if (it.isNull(5)) null else it.getText(5),
                        if (it.isNull(6)) null else it.getText(6),
                    )
                }
            }
        }
        return out
    }

    /** `radical_form` rows of [glyphs] (SCHEMA note 24): glyph → the radicals it is written for; empty without the table. */
    suspend fun radicalForms(glyphs: Collection<String>): Map<String, Set<String>> {
        val db = pack(decompPath, decompDb) { decompDb = it } ?: return emptyMap()
        if (glyphs.isEmpty()) return emptyMap()
        return withContext(io) {
            db.use { c ->
                var table = false
                c.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'radical_form'", {}) { table = true }
                if (!table) return@use emptyMap()
                val out = HashMap<String, MutableSet<String>>()
                c.query("SELECT form, radical FROM radical_form WHERE form IN (SELECT value FROM json_each(?))", { it.bindText(1, Codec.jsonArray(glyphs)) }) {
                    out.getOrPut(it.getText(0)) { HashSet(2) }.add(it.getText(1))
                }
                out
            }
        }
    }

    /** Older packs have no radical index, so they expose only direct component lookup. */
    suspend fun browsableRadicals(chars: Collection<String>): Set<String> {
        val db = pack(decompPath, decompDb) { decompDb = it } ?: return emptySet()
        return withContext(io) {
            db.use { c ->
                var present = false
                c.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'radical_alias'", {}) { present = true }
                val result = mutableSetOf<String>()
                if (present) c.query("SELECT form FROM radical_alias WHERE form IN (SELECT value FROM json_each(?))",
                    { it.bindText(1, Codec.jsonArray(chars)) }) { result.add(it.getText(0)) }
                result
            }
        }
    }

    /** `part_of.chars` of [component] (SCHEMA note 23), `""` without a row; null when the pack or the table is absent. */
    suspend fun partOf(component: String, byRadical: Boolean = false): String? {
        val db = pack(decompPath, decompDb) { decompDb = it } ?: return null
        return withContext(io) {
            db.use { c ->
                var table = false
                val name = if (byRadical) "radical_index" else "part_of"
                c.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", { it.bindText(1, name) }) { table = true }
                if (!table) return@use null
                val sql = if (byRadical)
                    "SELECT chars FROM radical_index JOIN radical_alias USING(number) WHERE form = ? ORDER BY number"
                else "SELECT chars FROM part_of WHERE part = ?"
                val chars = StringBuilder()
                c.query(sql, { it.bindText(1, component) }) { chars.append(it.getText(0)) }
                chars.toString()
            }
        }
    }

    /** The radical index: what is filed under each radical, and every form of it. */
    class RadicalRows(val characters: Map<Int, String>, val forms: Map<Int, List<String>>)

    /** Null when the pack or its index is absent. */
    suspend fun radicalIndex(): RadicalRows? {
        val db = pack(decompPath, decompDb) { decompDb = it } ?: return null
        return withContext(io) {
            db.use { c ->
                var tables = 0
                c.query("SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name IN ('radical_index', 'radical_alias')", {}) { tables = it.getLong(0).toInt() }
                if (tables < 2) return@use null
                val characters = HashMap<Int, String>()
                c.query("SELECT number, chars FROM radical_index", {}) { characters[it.getLong(0).toInt()] = it.getText(1) }
                val forms = HashMap<Int, MutableList<String>>()
                c.query("SELECT number, form FROM radical_alias", {}) { forms.getOrPut(it.getLong(0).toInt()) { ArrayList() }.add(it.getText(1)) }
                RadicalRows(characters, forms)
            }
        }
    }

    /** Every entry of one character: (simplified, traditional, projection). */
    suspend fun singleCharacters(): List<Triple<String, String, Proj>> {
        val out = ArrayList<Triple<String, String, Proj>>(24_000)
        read { c -> c.query("SELECT e.simp, e.trad, $PROJ_COLS FROM entry e WHERE e.char_count = 1", {}) { out += Triple(it.getText(0), it.getText(1), projOf(it, 2)) } }
        return out
    }

    /** Exact (kind 0) headword hits with each entry's (simplified, traditional) forms: one batched read (Parts section). */
    suspend fun headwordForms(keys: Collection<String>): Map<String, List<Triple<String, String, Proj>>> {
        if (keys.isEmpty()) return emptyMap()
        val out = HashMap<String, MutableList<Triple<String, String, Proj>>>()
        read { c ->
            c.query(
                "SELECT h.key, e.simp, e.trad, $PROJ_COLS FROM headword h JOIN entry e ON e.id = h.entry_id WHERE h.kind = 0 AND h.key IN (SELECT value FROM json_each(?))",
                { it.bindText(1, Codec.jsonArray(keys)) },
            ) {
                out.getOrPut(it.getText(0)) { ArrayList(2) }.add(Triple(it.getText(1), it.getText(2), projOf(it, 3)))
            }
        }
        return out
    }

    companion object {
        private const val ENTRY_CACHE_SIZE = 2000
        /** Entries per row of `body` (SCHEMA, dataset and English pack). */
        private const val BODY_BLOCK = 64
        private const val KEY_PROBES = 48
        private const val CODEBOOK_KINDS = 8
        /** Bits of an LM word id in a trigram page key (DATA-156). */
        const val WORD_BITS = 17
        private const val MIN_SCHEMA_VERSION = 1
        private val LM_RETRY = kotlin.time.Duration.parse("20s")
        private val ENGLISH_RETRY = kotlin.time.Duration.parse("30s")

        /** The companion at [path], or null when it was built against another dataset version (DATA-006). */
        private suspend fun openCompanion(path: String, datasetVersion: String?): Db? {
            val lm = Db.open(path, 2)
            var lmVersion: String? = null
            runCatching { lm.use { c -> c.query("SELECT value FROM meta WHERE key = 'dataset_version'", {}) { lmVersion = it.getText(0) } } }
            if (lmVersion != null && datasetVersion != null && lmVersion != datasetVersion) {
                lm.close()
                return null
            }
            return lm
        }

        /** Smallest string greater than every string starting with [prefix] (binary collation). */
        fun upperBound(prefix: String): String {
            if (prefix.isEmpty()) return "￿"
            val last = prefix.last()
            return if (last.isSurrogate() || last == '￿') prefix + "￿" else prefix.dropLast(1) + (last + 1)
        }

        /** Opens the dataset read-only and validates the schema version before any query (DATA-003). */
        suspend fun open(dir: String, mode: DictMode, io: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(4)): DictionaryStore = withContext(io) {
            val path = "$dir/${mode.datasetName}.db"
            if (!fileExists(path)) throw DictException(DictError.DatasetUnavailable(path, "file not found"))
            val main = try {
                Db.open(path, 3)
            } catch (e: Exception) {
                throw DictException(DictError.DatasetUnavailable(path, e.message ?: ""), e)
            }
            try {
                val meta = HashMap<String, String>()
                val tables = HashSet<String>()
                var userVersion = -1
                main.use { c ->
                    c.query("PRAGMA user_version", {}) { userVersion = it.getLong(0).toInt() }
                    c.query("SELECT key, value FROM meta", {}) { if (!it.isNull(1)) meta[it.getText(0)] = it.getText(1) }
                    c.query("SELECT name FROM sqlite_master WHERE type = 'table'", {}) { tables.add(it.getText(0)) }
                }
                var bodyDict: ByteArray? = null
                if ("body_dict" in tables && !(sqliteReadsBodies && "natural_order" in tables)) main.use { c -> c.query("SELECT dict FROM body_dict ORDER BY id LIMIT 1", {}) { bodyDict = it.getBlob(0) } }
                val version = meta["schema_version"]?.toIntOrNull() ?: userVersion
                if (version !in MIN_SCHEMA_VERSION..DictionaryFactory.SUPPORTED_SCHEMA_VERSION) {
                    throw DictException(DictError.SchemaMismatch(version, DictionaryFactory.SUPPORTED_SCHEMA_VERSION))
                }
                val lmPath = "$dir/${mode.datasetName}-lm.db"
                val lazy = lazyCompanionFiles
                val lm = if (!lazy && fileExists(lmPath)) runCatching { openCompanion(lmPath, meta["dataset_version"]) }.getOrNull() else null
                DictionaryStore(mode, dir, main, lm, if (lazy) lmPath else null, meta, io, tables, bodyDict)
            } catch (e: DictException) {
                main.close()
                throw e
            } catch (e: Exception) {
                main.close()
                throw DictException(DictError.DatasetUnavailable(path, e.message ?: e.toString()), e)
            }
        }
    }
}
