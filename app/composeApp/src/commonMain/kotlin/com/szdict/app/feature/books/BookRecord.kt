package com.szdict.app.feature.books

import com.szdict.app.feature.conversion.ConversionPair
import com.szdict.app.feature.conversion.ConversionRules
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** What a book's cover shows (TXT-121). */
enum class CoverKind { FILE, TITLE, PICTURE }

/** Where a book was left (TXT-131): a block of a chapter and a character in it, the same in every script and text size. */
data class BookPlace(val chapter: Int = 0, val block: Int = 0, val offset: Int = 0)

/** One book of the library (TXT-120). [file] is its name in the books folder and its identity. */
data class BookRecord(
    val file: String,
    val title: String,
    val author: String = "",
    /** The language of the voice that reads it aloud; it does not choose a dictionary. */
    val chinese: Boolean = true,
    val cover: CoverKind = CoverKind.TITLE,
    /** Background colour of the cover, 0xRRGGBB. */
    val color: Int = COVER_COLORS[0],
    val added: Long = 0,
    /** When it was last read; 0 for never. */
    val opened: Long = 0,
    val place: BookPlace = BookPlace(),
    /** Read part of the book, 0..1. */
    val progress: Float = 0f,
    /** The script the text is in, when it was recognised. */
    val source: ScriptVariant? = null,
    /** The script it is shown in; null follows the script of the app (TXT-123). */
    val target: ScriptVariant? = null,
    /** Words by HSK level: 1–6, 7–9, others (TXT-122); empty for a book without Chinese. */
    val levels: List<Int> = emptyList(),
    /** The open sections of its table of contents, by line (TXT-138); null until the user opens or closes one. */
    val openSections: Set<Int>? = null,
    /** Recognises the same file added again. */
    val fingerprint: Long = 0,
    /** Different words that the whole book uses more than once (TXT-146), by the level of the word itself, 8 for none; empty until they are counted. */
    val repeated: List<Int> = emptyList(),
    /** How many of them outside the user's level were known when they were last looked at: by a tick, from reading or from the flashcards. */
    val otherwiseKnown: Int = 0,
    /** Characters of a section, for a text without chapters that is cut into them (TXT-150); 0 for the whole text in one. */
    val section: Int = 0,
) {
    /** How many words there are to study for a user at HSK [level], as many as `Words to study` lists when it opens; null until they are counted. */
    fun wordsToStudy(level: Int): Int? = repeated.takeIf { it.isNotEmpty() }?.let { (it.drop(level).sum() - otherwiseKnown).coerceAtLeast(0) }

    val isSample: Boolean get() = file.startsWith(SAMPLE_PREFIX)

    /** Its picture has no title on it: covers put it on a label over the picture. */
    val untitledPicture: Boolean get() = isSample && cover == CoverKind.FILE && !BookSamples.titleInPicture(file)

    /** The conversion this book is shown with, or null when it is shown as it is in the file. */
    fun conversion(script: Script, mode: DictMode): ConversionPair? {
        val from = source ?: return null
        val to = target ?: when {
            from.isSimplified == (script == Script.SIMPLIFIED) -> return null
            else -> ConversionRules.defaultTarget(from, mode)
        }
        return ConversionPair(from, to).takeIf { ConversionRules.isTargetEnabled(from, to) }
    }

    companion object {
        const val SAMPLE_PREFIX = "sample:"
    }
}

/** Cover colours for books without a picture. */
internal val COVER_COLORS = listOf(0x8F3428, 0x2F4F4A, 0x3A3F5C, 0x4D5D36, 0x6B4A2B, 0x5B3A57, 0x2E5570, 0x7A5A1E)

/** `library.json` in the books folder: the user can carry it to another device with the books. */
internal object LibraryJson {
    class Library(val books: List<BookRecord>, val hiddenSamples: Set<String>)

    fun write(books: List<BookRecord>, hiddenSamples: Set<String>): String = JsonObject(
        mapOf(
            "version" to JsonPrimitive(2),
            "hiddenSamples" to JsonArray(hiddenSamples.sorted().map(::JsonPrimitive)),
            "books" to JsonArray(books.map(::book)),
        ),
    ).toString()

    private fun book(b: BookRecord): JsonElement = JsonObject(
        buildMap {
            put("file", JsonPrimitive(b.file))
            put("title", JsonPrimitive(b.title))
            put("author", JsonPrimitive(b.author))
            put("language", JsonPrimitive(if (b.chinese) "zh" else "en"))
            put("cover", JsonPrimitive(b.cover.name.lowercase()))
            put("color", JsonPrimitive(b.color))
            put("added", JsonPrimitive(b.added))
            put("opened", JsonPrimitive(b.opened))
            put("chapter", JsonPrimitive(b.place.chapter))
            put("block", JsonPrimitive(b.place.block))
            put("offset", JsonPrimitive(b.place.offset))
            put("progress", JsonPrimitive(b.progress))
            b.source?.let { put("source", JsonPrimitive(it.name)) }
            b.target?.let { put("target", JsonPrimitive(it.name)) }
            put("levels", JsonArray(b.levels.map(::JsonPrimitive)))
            b.openSections?.let { put("openSections", JsonArray(it.sorted().map(::JsonPrimitive))) }
            put("fingerprint", JsonPrimitive(b.fingerprint))
            put("repeatedWords", JsonArray(b.repeated.map(::JsonPrimitive)))
            put("otherwiseKnown", JsonPrimitive(b.otherwiseKnown))
            put("section", JsonPrimitive(b.section))
        },
    )

    /** Reads what [write] wrote; a damaged file or entry is left out, never an error: the books themselves are still there. */
    fun read(text: String?): Library {
        val root = runCatching { Json.parseToJsonElement(text ?: "").jsonObject }.getOrNull() ?: return Library(emptyList(), emptySet())
        // Before version 2 the sample books had no picture to choose.
        val old = (runCatching { root["version"]?.jsonPrimitive?.intOrNull }.getOrNull() ?: 1) < 2
        val books = (root["books"] as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonObject)?.let(::record) }
            .map { if (old && it.isSample && it.cover == CoverKind.TITLE) it.copy(cover = CoverKind.FILE) else it }
        val hidden = (root["hiddenSamples"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
        return Library(books.distinctBy { it.file }, hidden)
    }

    private fun record(o: JsonObject): BookRecord? {
        fun p(key: String): JsonPrimitive? = runCatching { o[key]?.jsonPrimitive }.getOrNull()
        fun variant(key: String) = p(key)?.contentOrNull?.let { n -> ScriptVariant.entries.firstOrNull { it.name == n } }
        val file = p("file")?.contentOrNull?.takeIf { it.isNotBlank() && '/' !in it && it != ".." } ?: return null
        return BookRecord(
            file = file,
            title = p("title")?.contentOrNull ?: file.substringBeforeLast('.'),
            author = p("author")?.contentOrNull.orEmpty(),
            chinese = p("language")?.contentOrNull != "en",
            cover = CoverKind.entries.firstOrNull { it.name.equals(p("cover")?.contentOrNull, true) } ?: CoverKind.TITLE,
            color = p("color")?.intOrNull ?: COVER_COLORS[0],
            added = p("added")?.longOrNull ?: 0,
            opened = p("opened")?.longOrNull ?: 0,
            place = BookPlace(p("chapter")?.intOrNull?.coerceAtLeast(0) ?: 0, p("block")?.intOrNull?.coerceAtLeast(0) ?: 0, p("offset")?.intOrNull?.coerceAtLeast(0) ?: 0),
            progress = (p("progress")?.floatOrNull ?: 0f).coerceIn(0f, 1f),
            source = variant("source"),
            target = variant("target"),
            levels = (o["levels"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.takeIf { it.size == 8 }.orEmpty(),
            openSections = (o["openSections"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.toSet(),
            fingerprint = p("fingerprint")?.longOrNull ?: 0,
            repeated = (o["repeatedWords"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.takeIf { it.size == 8 }.orEmpty(),
            otherwiseKnown = p("otherwiseKnown")?.intOrNull ?: 0,
            section = p("section")?.intOrNull?.coerceAtLeast(0) ?: 0,
        )
    }
}

/** FNV-1a over the whole file. */
internal fun fingerprint(bytes: ByteArray): Long {
    var h = -0x340d631b7bdddcdbL
    for (b in bytes) h = (h xor (b.toLong() and 0xFF)) * 0x100000001b3L
    return h
}

/** A name every file system takes, not yet in [taken] (compared without case). */
internal fun freeFileName(wanted: String, taken: Collection<String>): String {
    val clean = wanted.substringAfterLast('/').map { if (it in "\\/:*?\"<>|" || it < ' ') '_' else it }.joinToString("").trim().trimStart('.').ifBlank { "book" }
    val dot = clean.lastIndexOf('.')
    val base = (if (dot > 0) clean.substring(0, dot) else clean).take(80)
    val extension = if (dot > 0) clean.substring(dot).take(12) else ""
    val used = taken.mapTo(HashSet()) { it.lowercase() }
    var name = base + extension
    var n = 2
    while (name.lowercase() in used) name = "$base (${n++})$extension"
    return name
}
