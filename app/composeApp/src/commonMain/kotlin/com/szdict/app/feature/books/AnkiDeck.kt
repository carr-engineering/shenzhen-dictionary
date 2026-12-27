package com.szdict.app.feature.books

import com.szdict.app.feature.books.format.SqliteFile
import com.szdict.app.feature.books.format.storedZip
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** One card: the fields of its note, in the order of [AnkiDeck.FIELDS]. */
internal class AnkiNote(val word: String, val pronunciation: String, val numbered: String, val meaning: String, val level: String, val tag: String)

/**
 * A deck as Anki's own package (`.apkg`, TXT-144): opening it adds the cards with their fields, look and deck in place, so
 * nothing is left to choose. It is the older form of the package, which every version of Anki, AnkiDroid and AnkiMobile reads.
 */
internal object AnkiDeck {
    val FIELDS = listOf("Hanzi", "Pronunciation", "Tone numbers", "Meaning", "HSK")
    /** Every deck of the app shares one note type. A change of the fields or the look needs a new number. */
    private const val MODEL = 1_766_800_000_000L

    /** [now] in milliseconds. [dictionary] tells a Mandarin card from a Cantonese one of the same word. */
    fun write(title: String, notes: List<AnkiNote>, dictionary: String, now: Long): ByteArray {
        // `::` would make decks inside decks.
        val name = title.replace(Regex(":{2,}"), ":").trim().ifEmpty { "SZ Dict" }
        val deck = 1_500_000_000_000L + (name.hashCode().toLong() and 0x7FFFFFFF)
        val seconds = now / 1000
        val rows = notes.distinctBy { it.word }
        val file = SqliteFile()
        file.table(
            "col", "id integer primary key, crt integer not null, mod integer not null, scm integer not null, ver integer not null, dty integer not null, usn integer not null, ls integer not null, conf text not null, models text not null, decks text not null, dconf text not null, tags text not null",
            listOf(1L to listOf(seconds, now, now, 11, 0, 0, 0, configuration(deck), model(deck, seconds), decks(deck, name, seconds), options(), "{}")),
        )
        // The same word keeps its card and its progress when it is exported again, from this book or another.
        file.table(
            "notes", "id integer primary key, guid text not null, mid integer not null, mod integer not null, usn integer not null, tags text not null, flds text not null, sfld integer not null, csum integer not null, flags integer not null, data text not null",
            rows.mapIndexed { i, n ->
                val fields = listOf(n.word, n.pronunciation, n.numbered, n.meaning, n.level).joinToString("\u001f")
                now + i to listOf("szdict-$dictionary-${n.word}", MODEL, seconds, -1, " ${n.tag} ", fields, n.word, 0, 0, "")
            },
        )
        file.table(
            "cards", "id integer primary key, nid integer not null, did integer not null, ord integer not null, mod integer not null, usn integer not null, type integer not null, queue integer not null, due integer not null, ivl integer not null, factor integer not null, reps integer not null, lapses integer not null, left integer not null, odue integer not null, odid integer not null, flags integer not null, data text not null",
            rows.indices.map { i -> now + i to listOf(now + i, deck, 0, seconds, -1, 0, 0, i + 1, 0, 0, 0, 0, 0, 0, 0, 0, "") },
        )
        file.table("revlog", "id integer primary key, cid integer not null, usn integer not null, ease integer not null, ivl integer not null, lastIvl integer not null, factor integer not null, time integer not null, type integer not null", emptyList())
        file.table("graves", "usn integer not null, oid integer not null, type integer not null", emptyList())
        return storedZip(listOf("collection.anki2" to file.bytes(), "media" to "{}".encodeToByteArray()))
    }

    private fun configuration(deck: Long) = buildJsonObject {
        putJsonArray("activeDecks") { add(JsonPrimitive(deck)) }
        put("curDeck", deck); put("curModel", MODEL.toString()); put("nextPos", 1); put("newSpread", 0); put("collapseTime", 1200)
        put("timeLim", 0); put("estTimes", true); put("dueCounts", true); put("addToCur", true); put("sortType", "noteFld"); put("sortBackwards", false)
    }.toString()

    private fun model(deck: Long, seconds: Long) = buildJsonObject {
        putJsonObject(MODEL.toString()) {
            put("id", MODEL); put("name", "SZ Dict"); put("type", 0); put("mod", seconds); put("usn", -1); put("sortf", 0); put("did", deck)
            putJsonArray("tags") { }; putJsonArray("vers") { }
            put("latexPre", "\\documentclass[12pt]{article}\n\\begin{document}\n"); put("latexPost", "\\end{document}")
            put("css", CSS)
            put("req", buildJsonArray { add(buildJsonArray { add(num(0)); add(JsonPrimitive("any")); add(buildJsonArray { add(num(0)) }) }) })
            put("flds", JsonArray(FIELDS.mapIndexed { i, f ->
                buildJsonObject { put("name", f); put("ord", i); put("sticky", false); put("rtl", false); put("font", "Arial"); put("size", 20); putJsonArray("media") { } }
            }))
            put("tmpls", buildJsonArray {
                add(buildJsonObject {
                    put("name", "Hanzi"); put("ord", 0); put("qfmt", FRONT); put("afmt", BACK); put("bqfmt", ""); put("bafmt", ""); put("did", JsonNull)
                })
            })
        }
    }.toString()

    private fun decks(deck: Long, name: String, seconds: Long) = buildJsonObject {
        fun JsonObjectBuilder.deck(id: Long, name: String) = put(id.toString(), buildJsonObject {
            put("id", id); put("name", name); put("desc", ""); put("mod", seconds); put("usn", -1); put("conf", 1); put("dyn", 0)
            put("collapsed", false); put("browserCollapsed", false); put("extendNew", 0); put("extendRev", 0)
            for (key in listOf("newToday", "revToday", "lrnToday", "timeToday")) put(key, buildJsonArray { add(num(0)); add(num(0)) })
        })
        deck(1, "Default")
        deck(deck, name)
    }.toString()

    private fun options() = buildJsonObject {
        putJsonObject("1") {
            put("id", 1); put("name", "Default"); put("mod", 0); put("usn", 0); put("maxTaken", 60); put("autoplay", true); put("timer", 0); put("replayq", true)
            putJsonObject("new") {
                put("delays", buildJsonArray { add(num(1)); add(num(10)) }); put("ints", buildJsonArray { add(num(1)); add(num(4)); add(num(7)) })
                put("initialFactor", 2500); put("order", 1); put("perDay", 20); put("bury", true); put("separate", true)
            }
            putJsonObject("rev") { put("perDay", 200); put("ease4", 1.3); put("fuzz", 0.05); put("ivlFct", 1); put("maxIvl", 36500); put("minSpace", 1); put("bury", true) }
            putJsonObject("lapse") { put("delays", buildJsonArray { add(num(10)) }); put("mult", 0); put("minInt", 1); put("leechFails", 8); put("leechAction", 0) }
        }
    }.toString()

    private fun num(n: Int) = JsonPrimitive(n)

    private const val FRONT = "<div class=\"hanzi\">{{Hanzi}}</div>"
    private const val BACK = "{{FrontSide}}\n<hr id=\"answer\">\n<div class=\"reading\">{{Pronunciation}}</div>\n<div class=\"meaning\">{{Meaning}}</div>\n<div class=\"level\">{{HSK}}</div>"
    private const val CSS = ".card { font-family: -apple-system, \"Noto Sans\", \"Segoe UI\", Arial, sans-serif; font-size: 20px; line-height: 1.45; text-align: center; color: #1f1b16; background: #fffdf8; }\n" +
        ".hanzi { font-size: 56px; line-height: 1.3; margin: 20px 0; }\n.reading { font-size: 28px; color: #a8321f; margin: 12px 0; }\n.meaning { max-width: 34em; margin: 0 auto; }\n" +
        ".level { font-size: 14px; color: #857b6e; margin-top: 20px; }\n.nightMode.card, .night_mode .card { color: #eee7dc; background: #1d1a17; }\n.nightMode .reading, .night_mode .reading { color: #ff9a85; }"
}
