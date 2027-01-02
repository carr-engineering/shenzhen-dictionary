package com.szdict.app.feature.hsk

import com.szdict.app.ui.kit.RailStop
import com.szdict.core.api.DailyPick
import com.szdict.core.api.DictMode
import com.szdict.core.api.FakeDictionary
import com.szdict.core.api.GrammarPoint
import com.szdict.core.api.HskLevelInfo
import com.szdict.core.api.Label
import com.szdict.core.api.Script
import com.szdict.core.api.UiLang
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HskGridModelTest {
    private val identity = HskIdentity(DictMode.MANDARIN, Script.SIMPLIFIED, HskSection.WORDS, 1, 0)

    private suspend fun entries(level: Int) = hskWordItems(FakeDictionary().hsk(level..level, Script.SIMPLIFIED))
    private fun label(text: String) = Label(text, text, text, text)
    private fun point(id: Int, level: Int, category: String) = GrammarPoint(id, level, label(category), "把", "把", label("g"), emptyList())

    @Test
    fun theMenuCountsEachListAndDropsEmptyLevels() {
        val infos = listOf(HskLevelInfo(2, 200, 198, 0), HskLevelInfo(1, 300, 300, 246), HskLevelInfo(7, 5600, 5590, 1148), HskLevelInfo(3, 0, 0, 0))
        val levels = hskLevelCounts(infos)
        assertEquals(listOf(HskLevelCount(1, 300, 246), HskLevelCount(2, 200, 0), HskLevelCount(7, 5600, 1148)), levels)
        assertNull(levels[0].of(HskSection.GRAMMAR))
        // HSK-021: the syllabus count, not the number of cards.
        assertEquals(300, levels[0].of(HskSection.WORDS))
        assertEquals(246, levels[0].of(HskSection.CHARACTERS))
        val counted = withGrammar(levels, listOf(point(1, 1, "Nouns"), point(2, 1, "Verbs"), point(3, 7, "Verbs")))
        assertEquals(listOf(2, 0, 1), counted.map { it.of(HskSection.GRAMMAR) })
    }

    @Test
    fun letterStopsListOnlyPresentInitials() = runTest {
        val base = entries(1).first()
        fun row(n: Int, reading: String) = base.copy(
            key = "k$n", card = base.card.copy(reading = base.card.reading.copy(canonical = reading), noReading = reading.isEmpty()),
        )
        val model = buildHskGrid(identity, listOf(row(1, "ai4"), row(2, "ba1"), row(3, "bei1 zi5"), row(4, "zai4"), row(5, "")))
        assertEquals(listOf(RailStop("A", 0), RailStop("B", 1), RailStop("Z", 3), RailStop("#", 4)), model.letters)
    }

    @Test
    fun grammarPointsSitUnderTheirCategoryWithoutLetters() {
        val model = buildHskGrid(identity.copy(section = HskSection.GRAMMAR), grammarItems(listOf(point(1, 1, "Nouns"), point(2, 1, "Nouns"), point(3, 1, "Verbs"))))
        assertEquals(
            listOf("Nouns", "1", "2", "Verbs", "3"),
            model.items.map { if (it is HskGridItem.Category) it.name.en else (it as HskGridItem.Point).point.id.toString() },
        )
        assertTrue(model.letters.isEmpty())
    }

    @Test
    fun keysAreUniqueAndDuplicateRowsAreDropped() = runTest {
        val one = entries(1)
        val model = buildHskGrid(identity, one + one.take(2))
        assertEquals(one.map { it.key }, model.items.map { it.key })
    }

    @Test
    fun characterCardsAreKeyedPerLevel() = runTest {
        val cards = FakeDictionary().hskChars(1..2, Script.SIMPLIFIED)
        val items = hskCharItems(cards)
        assertEquals(cards.size, items.map { it.key }.toSet().size)
        assertTrue(items.all { it.card.hskLevels.isEmpty() })
    }

    @Test
    fun columnsOfAtLeast270Dp() {
        assertEquals(listOf(1, 1, 2, 3, 4, 4), listOf(360f, 590f, 592f, 870f, 1148f, 2000f).map(::hskColumnCount))
        assertEquals(listOf(138, 164, 124, 178, 146, 156, 132, 172), HskSkeletonHeights)
    }

    @Test
    fun phaseShowsSkeletonOnlyBeforeFirstContent() = runTest {
        val model = buildHskGrid(identity, entries(1))
        assertEquals(HskPhase.LOADING, hskPhase(loading = true, model = null))
        assertEquals(HskPhase.CONTENT, hskPhase(loading = true, model = model))
        assertEquals(HskPhase.EMPTY, hskPhase(loading = false, model = null))
        assertEquals(HskPhase.EMPTY, hskPhase(loading = false, model = buildHskGrid(identity, emptyList())))
    }

    // ---- widget projection and daily pick (SET-063, SET-066) ----

    private val rows = listOf(
        WidgetRow(30, "00000000000000aa", listOf(1), "爱", "愛", "ài", listOf("to love")),
        WidgetRow(10, "00000000000000bb", listOf(2, 4), "半", "半", "bàn", listOf("half")),
        WidgetRow(30, "00000000000000aa", listOf(1), "爱", "愛", "ài", listOf("to love")),
        WidgetRow(20, "00000000000000cc", listOf(7), "女儿", "女兒", "nǚ ér", listOf("daughter")),
    )

    @Test
    fun dailyPickMatchesTheSharedFunction() {
        assertNull(WidgetPick.pick(rows, 0, 20736))
        assertNull(WidgetPick.pick(rows, 0b0100, 20736))   // no row in level 3
        for (day in listOf(-1L, 0L, 20736L, 20737L)) {
            val all = WidgetPick.pick(rows, 0x7F, day)
            // Candidates: de-duplicated by entry id, sorted by entry id.
            assertEquals(listOf(10, 20, 30)[DailyPick.index(day, 0x7F, 3)], all?.id)
            assertEquals(WidgetPick.pick(rows, 0x7F, day), all)
        }
        assertEquals(30, WidgetPick.pick(rows, 0b0001, 5)?.id)
        assertEquals(10, WidgetPick.pick(rows, 0b1000, 5)?.id)  // extra level counts
        assertEquals(0b101, WidgetPick.toggle(0b001, 3))
        assertTrue(WidgetPick.contains(0x40, 7))
        assertFalse(WidgetPick.contains(0x40, 8))
        assertEquals("https://szdict.com/yue/word/00000000000000cc", WidgetPick.url(DictMode.CANTONESE, rows[3]))
    }

    @Test
    fun projectionParsesTheContractFormat() {
        val json = """{"dataset_version":"2026.11","rows":[{"id":1,"key":"0123456789abcdef","levels":[1],"simp":"爱","trad":"愛","reading":"ài","senses":["to love; affection","love"],"future":true}]}"""
        val projection = assertNotNull(WidgetProjection.parse(json))
        assertEquals("2026.11", projection.datasetVersion)
        assertEquals(WidgetRow(1, "0123456789abcdef", listOf(1), "爱", "愛", "ài", listOf("to love; affection", "love")), projection.rows.single())
        assertEquals("to love; affection; love", projection.rows.single().gloss)
        // A projection from before senses were kept apart still reads, as one sense.
        val legacy = assertNotNull(WidgetProjection.parse("""{"rows":[{"id":1,"gloss":"to love; affection"}]}""")).rows.single()
        assertEquals("to love; affection", legacy.gloss)
        assertEquals(listOf("to love", "affection"), WidgetMeanings.of(legacy))
        assertNull(WidgetProjection.parse("not json"))
        assertEquals("mandarin-widget.json", WidgetProjection.assetName(DictMode.MANDARIN))
        assertEquals("cantonese-widget.json", WidgetProjection.assetName(DictMode.CANTONESE))
    }

    @Test
    fun readingYieldsTonesAndAudioKeys() {
        val pinyin = WidgetReading.syllables(DictMode.MANDARIN, "nǚ ér")
        assertEquals(listOf(3, 2), pinyin.map { it.tone })
        assertEquals(listOf("nv3", "er2"), pinyin.map { it.audioKey })
        assertEquals(listOf("peng2", "you5"), WidgetReading.syllables(DictMode.MANDARIN, "péng you").map { it.audioKey })
        assertEquals(listOf("zhong1", "guo2"), WidgetReading.syllables(DictMode.MANDARIN, "Zhōng guó").map { it.audioKey })
        assertEquals(listOf(listOf("cmn-word/peng2_you5"), listOf("cmn-syl/peng2", "cmn-syl/you5")),
            WidgetReading.clipCandidates(DictMode.MANDARIN, "péng you"))
        val jyutping = WidgetReading.syllables(DictMode.CANTONESE, "nei5 hou2")
        assertEquals(listOf(5, 2), jyutping.map { it.tone })
        assertEquals(listOf(listOf("yue-syl/nei5", "yue-syl/hou2")), WidgetReading.clipCandidates(DictMode.CANTONESE, "nei5 hou2"))
        assertTrue(WidgetReading.clipCandidates(DictMode.MANDARIN, "").isEmpty())
    }

    @Test
    fun widgetMeaningsSplitOnSemicolonsOutsideBrackets() {
        assertEquals(listOf("idea", "opinion", "token of appreciation, affection etc"), WidgetMeanings.split("idea; opinion; token of appreciation, affection etc"))
        assertEquals(listOf("to treat (sb; a certain way)", "to face"), WidgetMeanings.split("to treat (sb; a certain way); to face"))
        assertEquals(listOf("hello"), WidgetMeanings.split(" hello ;; "))
        assertEquals(emptyList(), WidgetMeanings.split(""))
    }

    @Test
    fun widgetMeaningsNumberSensesAndSplitOnlyASingleOne() {
        val two = WidgetRow(1, senses = listOf("to create; to produce; to write", "a creative work; a creation"))
        assertEquals(two.senses, WidgetMeanings.of(two))
        val one = WidgetRow(2, senses = listOf("to choke; to stifle; to suffocate"))
        assertEquals(listOf("to choke", "to stifle", "to suffocate"), WidgetMeanings.of(one))
        assertEquals(emptyList(), WidgetMeanings.of(WidgetRow(3)))
    }

    @Test
    fun projectionCarriesSenseTagsAndTheirLabels() {
        val json = """{"dataset_version":"2026.12","labels":{"bound_form":{"en":"Bound form","zh_hans":"构词成分","zh_hant":"構詞成分"},""" +
            """"measure_word":{"en":"Classifier","zh_hans":"量词","zh_hant":"量詞"}},"rows":[""" +
            """{"id":1,"key":"a","levels":[1],"simp":"本","trad":"本","reading":"běn","senses":["root; stem","for books etc","original"],""" +
            """"tags":[["bound_form"],["measure_word","pos_unknown"],[]]},""" +
            """{"id":2,"key":"b","levels":[1],"simp":"爱","trad":"愛","reading":"ài","senses":["to love"]}]}"""
        val projection = assertNotNull(WidgetProjection.parse(json))
        val ben = projection.rows[0]
        assertEquals(listOf(listOf("bound_form"), listOf("measure_word", "pos_unknown"), emptyList()), ben.tags)
        // Each tagged row holds the labels of its own tags; an untagged row none.
        assertEquals(setOf("bound_form", "measure_word"), ben.labels.keys)
        assertTrue(projection.rows[1].labels.isEmpty() && projection.rows[1].tags.isEmpty())
        assertEquals(
            listOf(WidgetMeanings.Meaning("root; stem", listOf("Bound form")), WidgetMeanings.Meaning("for books etc", listOf("Classifier", "pos_unknown")),
                WidgetMeanings.Meaning("original")),
            WidgetMeanings.tagged(ben, UiLang.EN),
        )
        assertEquals(listOf("量词", "pos_unknown"), WidgetMeanings.tagged(ben, UiLang.ZH_HANS)[1].tags)
        assertEquals(listOf("構詞成分"), WidgetMeanings.tagged(ben, UiLang.ZH_HANT)[0].tags)
        // A picked row survives the widget's row cache with its tags and labels.
        val cached = kotlinx.serialization.json.Json.decodeFromString(WidgetRow.serializer(),
            kotlinx.serialization.json.Json.encodeToString(WidgetRow.serializer(), ben))
        assertEquals(ben, cached)
    }

    @Test
    fun aSingleTaggedSenseCarriesItsTagsOnItsFirstGloss() {
        val row = WidgetRow(1, senses = listOf("father; dad"), tags = listOf(listOf("colloquial")),
            labels = mapOf("colloquial" to WidgetLabel("Colloquial", "口语", "口語")))
        assertEquals(listOf(WidgetMeanings.Meaning("father", listOf("口语")), WidgetMeanings.Meaning("dad")), WidgetMeanings.tagged(row, UiLang.ZH_HANS))
    }

    @Test
    fun projectionsWithoutTagsReadAsUntagged() {
        // Before 2026-12: no `labels`, no `tags`; and the single-gloss format before that.
        val old = assertNotNull(WidgetProjection.parse("""{"rows":[{"id":1,"senses":["to love","affection"]}]}""")).rows.single()
        assertEquals(listOf(WidgetMeanings.Meaning("to love"), WidgetMeanings.Meaning("affection")), WidgetMeanings.tagged(old, UiLang.EN))
        val legacy = assertNotNull(WidgetProjection.parse("""{"rows":[{"id":1,"gloss":"to love; affection"}]}""")).rows.single()
        assertEquals(listOf(WidgetMeanings.Meaning("to love"), WidgetMeanings.Meaning("affection")), WidgetMeanings.tagged(legacy, UiLang.EN))
        // Tags whose projection carries no labels show their keys.
        val bare = assertNotNull(WidgetProjection.parse("""{"rows":[{"id":1,"senses":["a","b"],"tags":[["slang"],[]]}]}""")).rows.single()
        assertEquals(listOf("slang"), WidgetMeanings.tagged(bare, UiLang.EN)[0].tags)
    }
}
