package com.szdict.app.feature.books

import com.szdict.core.api.WordForms
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The counted words of a book (TXT-145), kept beside it in the books folder so that they are counted once: the titles and
 * counts of its chapters, and what the dictionary says about the words. [stamp] names everything the counts depend on.
 */
internal class CountedWords(
    val stamp: String,
    val titles: List<String>,
    val chapters: List<TextCount>,
    val forms: Map<String, WordForms>,
    val levels: Map<String, Int>,
) {
    /** Words and characters are written once, the chapters point at them: a long novel stays well under a megabyte. */
    fun write(): String {
        val words = LinkedHashMap<String, Int>()
        val characters = LinkedHashMap<String, Int>()
        fun pairs(counts: Map<String, Int>, table: MutableMap<String, Int>) = buildJsonArray {
            for ((text, n) in counts) { add(JsonPrimitive(table.getOrPut(text) { table.size })); add(JsonPrimitive(n)) }
        }
        val counted = buildJsonArray {
            chapters.forEachIndexed { i, c ->
                add(buildJsonObject {
                    put("title", titles[i])
                    put("sentences", c.sentences)
                    put("words", pairs(c.words, words))
                    put("characters", pairs(c.characters, characters))
                })
            }
        }
        return buildJsonObject {
            put("stamp", stamp)
            // A word, its level (0 for none) and its entries; only the word when the dictionary does not have it.
            put("words", JsonArray(words.keys.map { w ->
                buildJsonArray {
                    add(JsonPrimitive(w))
                    forms[w]?.let { f -> add(JsonPrimitive(f.hskLevel ?: 0)); f.entryIds.forEach { add(JsonPrimitive(it)) } }
                }
            }))
            put("characters", JsonArray(characters.keys.map { c -> buildJsonArray { add(JsonPrimitive(c)); levels[c]?.let { add(JsonPrimitive(it)) } } }))
            put("chapters", counted)
        }.toString()
    }

    companion object {
        /** What [write] wrote for the same [stamp]; null for anything else, and the book is counted again. */
        fun read(text: String, stamp: String): CountedWords? = runCatching {
            val root = Json.parseToJsonElement(text).jsonObject
            if (root.getValue("stamp").jsonPrimitive.content != stamp) return null
            val forms = HashMap<String, WordForms>()
            val levels = HashMap<String, Int>()
            val words = root.getValue("words").jsonArray.map { e ->
                val row = e.jsonArray
                val word = row[0].jsonPrimitive.content
                if (row.size > 1) forms[word] = WordForms(row.drop(2).map { it.jsonPrimitive.int }, row[1].jsonPrimitive.int.takeIf { it > 0 })
                word
            }
            val characters = root.getValue("characters").jsonArray.map { e ->
                val row = e.jsonArray
                row[0].jsonPrimitive.content.also { c -> if (row.size > 1) levels[c] = row[1].jsonPrimitive.int }
            }
            val titles = ArrayList<String>()
            val chapters = root.getValue("chapters").jsonArray.map { e ->
                val chapter = e.jsonObject
                fun counts(key: String, table: List<String>): Map<String, Int> =
                    chapter.getValue(key).jsonArray.chunked(2).associateTo(LinkedHashMap()) { (at, n) -> table[at.jsonPrimitive.int] to n.jsonPrimitive.int }
                titles += chapter.getValue("title").jsonPrimitive.content
                TextCount(counts("words", words), counts("characters", characters), chapter.getValue("sentences").jsonPrimitive.int)
            }
            CountedWords(stamp, titles, chapters, forms, levels).takeIf { chapters.isNotEmpty() }
        }.getOrNull()
    }
}
