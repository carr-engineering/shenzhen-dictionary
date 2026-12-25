package com.szdict.core

import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import com.szdict.core.engine.EnglishOut
import com.szdict.core.engine.SearchEngine
import com.szdict.core.engine.Segmenter
import com.szdict.core.store.DictionaryStore
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The quicker ways of reading the store answer as the plain ones do, on the real datasets (skipped while they are absent). */
class StoreRankingTest {
    private fun store(mode: DictMode, block: suspend (DictionaryStore) -> Unit) {
        val dir = System.getProperty("szdict.datasetDir")?.takeIf { File(it, "${mode.datasetName}.db").isFile }
            ?: return println("SKIPPED: no ${mode.datasetName}.db under szdict.datasetDir")
        runBlocking {
            val store = DictionaryStore.open(dir, mode)
            try {
                block(store)
            } finally {
                store.close()
            }
        }
    }

    private fun text(out: EnglishOut): String = "capped ${out.capped}\n" + out.sections.joinToString("\n") { s ->
        "${s.kind} ${s.key} " + s.rows.joinToString(" ") { "${it.proj.id}/${it.cls}/${it.sense}/${it.mandarinRow}" }
    }

    @Test
    fun rankingInTheStoreGivesTheSameEnglishSide() {
        for (mode in DictMode.entries) store(mode) { store ->
            val engine = SearchEngine(store, Segmenter(store))
            var long = 0
            for (query in listOf("to", "a", "of", "s", "th", "in", "one", "person", "library", "surname", "t", "used", "c", "(")) for (script in Script.entries) for (cap in listOf(1200, 150, 7)) {
                val c = engine.classify(query)
                val plain = engine.english(c, script, cap, rankInStore = false)
                if (plain.capped) long++
                assertEquals(text(plain), text(engine.english(c, script, cap, rankInStore = true)), "$mode $script \"$query\" cap $cap")
            }
            assertTrue(long > 20, "queries with more matches than the cap: $long")
        }
    }

    @Test
    fun naturalKeysAreFound() {
        for (mode in DictMode.entries) store(mode) { store ->
            val ids = (0 until 134_000 step 997).toList() + listOf(0, 1, 2)
            for ((id, row) in store.entries(ids)) assertEquals(id, store.idForNaturalKey(row.naturalKey), "$mode ${row.trad}")
            assertEquals(null, store.idForNaturalKey("0".repeat(16)))
            assertEquals(null, store.idForNaturalKey("f".repeat(16)))
            assertEquals(null, store.idForNaturalKey("7123456789abcdef"))
        }
    }
}
