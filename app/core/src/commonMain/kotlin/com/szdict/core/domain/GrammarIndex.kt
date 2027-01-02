package com.szdict.core.domain

import com.szdict.core.api.DictError
import com.szdict.core.api.DictException
import com.szdict.core.api.GrammarBlock
import com.szdict.core.api.GrammarExample
import com.szdict.core.api.GrammarLesson
import com.szdict.core.api.GrammarLessonRef
import com.szdict.core.api.GrammarPoint
import com.szdict.core.api.GrammarRun
import com.szdict.core.api.GrammarWord
import com.szdict.core.api.Script
import com.szdict.core.api.plainText
import com.szdict.core.store.Codec
import com.szdict.core.store.DictionaryStore
import com.szdict.core.store.EntryRow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Grammar points and lessons over `packs/grammar.db` (HSK-100…, ENT-160…). The list of points and
 * lesson titles is small and read once; the text of a lesson is read when it is opened.
 */
internal class GrammarIndex(private val store: DictionaryStore, private val cantonese: Boolean) {
    private class Catalogue(val points: List<GrammarPoint>, val lessons: Map<String, GrammarLessonRef>)

    private val lock = Mutex()
    private var catalogue: Catalogue? = null

    private suspend fun catalogue(): Catalogue = lock.withLock {
        catalogue ?: load().also { catalogue = it }
    }

    private suspend fun load(): Catalogue {
        val rows = store.grammarCatalogue() ?: throw DictException(DictError.AssetMissing("packs/grammar.db"))
        val lessons = rows.lessons.associate { l ->
            l.id to GrammarLessonRef(l.id, l.slug, runs(parse(l.title)), parse(l.levels).jsonArray.map { it.jsonPrimitive.int })
        }
        val points = rows.points.map { p ->
            GrammarPoint(p.id, p.level, p.category, p.hans, p.hant, p.gloss, rows.pointLessons[p.id].orEmpty().mapNotNull { lessons[it] })
        }
        return Catalogue(points, lessons)
    }

    suspend fun points(): List<GrammarPoint> = catalogue().points

    /** By title, whatever quotation mark it begins with. */
    suspend fun beyondHsk(): List<GrammarLessonRef> = catalogue().lessons.values.filter { it.levels.isEmpty() }
        .sortedBy { ref -> ref.title.plainText(Script.SIMPLIFIED).lowercase().filter { it.isLetterOrDigit() || it == ' ' } }

    /**
     * Lessons of these dictionary entries, each once: by HSK level, those outside the syllabus last, and
     * within a level in the pack's order (ENT-127). The pack names words by their Mandarin key; a Cantonese
     * entry finds them by its headword (DATA-219).
     */
    suspend fun lessonsOf(entries: List<EntryRow>): List<GrammarLessonRef> {
        val naturalKeys = if (cantonese) entries.flatMap { store.grammarKeysOf(it.simp, it.trad) }.distinct() else entries.map { it.naturalKey }
        val ids = store.grammarLessonIds(naturalKeys)
        if (ids.isEmpty()) return emptyList()
        val lessons = catalogue().lessons
        return naturalKeys.flatMap { ids[it].orEmpty() }.distinct().mapNotNull { lessons[it] }
            .sortedBy { it.levels.firstOrNull() ?: Int.MAX_VALUE }
    }

    suspend fun lesson(id: String): GrammarLesson? {
        val all = catalogue()
        val ref = all.lessons[id] ?: return null
        val body = parse(store.grammarBody(id) ?: return null).jsonObject
        val sentences = body.list("ex") + body.list("x").flatMap { b -> b.jsonObject.takeIf { it.string("b") == "ex" }?.list("x").orEmpty() }
        val keys = store.grammarSentenceKeys(sentences.flatMapTo(HashSet()) { s -> numbers(s).filterIndexed { i, _ -> i % 3 == 2 } })
        return GrammarLesson(
            ref = ref,
            patterns = body.list("pat").map(::runs),
            blocks = body.list("x").mapNotNull { block(it.jsonObject, keys) },
            examples = body.list("ex").map { example(it, keys) },
            points = all.points.filter { p -> p.lessons.any { it.id == id } },
            related = body.list("see").mapNotNull { all.lessons[it.jsonPrimitive.content] },
            source = body["src"]?.let(::runs).orEmpty(),
        )
    }

    private fun parse(json: String): JsonElement = Codec.json.parseToJsonElement(json)
    private fun JsonObject.list(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun runs(e: JsonElement): List<GrammarRun> = e.jsonArray.map { item ->
        val o = item.jsonObject
        val style = o["s"]?.jsonPrimitive?.int ?: 0
        val bold = style and 1 != 0
        val italic = style and 2 != 0
        val word = o.string("w")
        val url = o.string("u")
        when {
            word != null -> GrammarRun.Word(word, o.string("h") ?: word, o.string("k"), bold, italic)
            url != null -> GrammarRun.Link(o.string("t").orEmpty(), url, bold, italic)
            else -> GrammarRun.Text(o.string("t").orEmpty(), bold, italic)
        }
    }

    /** The words of a sentence: per word the characters since the one before, its length and its number (0: no entry). */
    private fun numbers(example: JsonElement): List<Int> =
        (example.jsonArray.getOrNull(4) as? JsonArray).orEmpty().map { it.jsonPrimitive.int }

    private fun example(e: JsonElement, keys: Map<Int, String>): GrammarExample {
        val cells = e.jsonArray.take(4).map { it.jsonPrimitive.content }
        // The pack counts characters; the app's offsets are UTF-16 (GLB-002).
        val offsets = ArrayList<Int>(cells[0].length + 1)
        cells[0].forEachIndexed { i, c -> if (!(c.isLowSurrogate() && i > 0)) offsets += i }
        offsets += cells[0].length
        var at = 0
        val words = numbers(e).chunked(3).map { (gap, length, number) ->
            val start = at + gap
            at = start + length
            GrammarWord(offsets[start], offsets[at], keys[number])
        }
        return GrammarExample(cells[0], cells[1], cells[2], cells[3], words)
    }

    /** Null for a kind this build does not know: the rest of the lesson still shows. */
    private fun block(o: JsonObject, keys: Map<Int, String>): GrammarBlock? = when (o.string("b")) {
        "h" -> GrammarBlock.Heading(o["l"]!!.jsonPrimitive.int, runs(o["r"]!!))
        "p" -> GrammarBlock.Paragraph(runs(o["r"]!!))
        "pat" -> GrammarBlock.Pattern(runs(o["r"]!!))
        "ex" -> GrammarBlock.Examples(o.list("x").map { example(it, keys) }, incorrect = "bad" in o)
        "tab" -> GrammarBlock.Table(o.list("h").map(::runs), o.list("c").map { row -> row.jsonArray.map(::runs) })
        "ul", "ol" -> GrammarBlock.Bullets(o.list("i").map(::runs), ordered = o.string("b") == "ol")
        else -> null
    }
}
