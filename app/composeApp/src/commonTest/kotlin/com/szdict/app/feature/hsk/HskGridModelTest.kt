package com.szdict.app.feature.hsk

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
    private val identity = HskIdentity(DictMode.MANDARIN, Script.SIMPLIFIED, HskSection.WORDS, 0)

    private suspend fun entries(level: Int) = hskWordItems(FakeDictionary().hsk(level..level, Script.SIMPLIFIED))

    @Test
    fun levelCountsUseTheSectionCountAndDropEmptyLevels() {
        val infos = listOf(HskLevelInfo(2, 200, 198, 0), HskLevelInfo(1, 300, 300, 246), HskLevelInfo(7, 5600, 5590, 1148), HskLevelInfo(3, 0, 0, 0))
        assertEquals(listOf(HskLevelCount(1, 300), HskLevelCount(2, 200), HskLevelCount(7, 5600)), hskLevelCounts(infos, HskSection.WORDS))
        assertEquals(listOf(HskLevelCount(1, 246), HskLevelCount(7, 1148)), hskLevelCounts(infos, HskSection.CHARACTERS))
    }

    @Test
    fun groupsCardsUnderAscendingLevelHeadersInStorageOrder() = runTest {
        val levels = listOf(HskLevelCount(1, 300), HskLevelCount(2, 200), HskLevelCount(3, 500))
        val loaded = mapOf(1 to entries(1), 2 to entries(2), 3 to entries(3))
        val model = buildHskGrid(identity, levels, loaded)
        assertTrue(model.complete)
        assertEquals(listOf(1, 2, 3), model.headerIndexByLevel.keys.toList())
        assertEquals(0, model.headerIndexByLevel[1])
        for ((level, index) in model.headerIndexByLevel) {
            val header = model.items[index] as HskGridItem.LevelHeader
            assertEquals(level, header.level)
            // HSK-021: the header reports the syllabus count, not the number of cards.
            assertEquals(levels.first { it.level == level }.count, header.count)
        }
        // Levels ascend and each card sits under its own level's header, in the given order.
        assertEquals(model.items.map { it.level }, model.items.map { it.level }.sorted())
        val levelOne = model.items.filterIsInstance<HskGridItem.Entry>().filter { it.level == 1 }
        assertEquals(loaded.getValue(1).map { it.key }, levelOne.map { it.key })
        assertEquals(1 + loaded.getValue(1).size, model.headerIndexByLevel[2])
        assertEquals(2, model.levelAt(model.headerIndexByLevel.getValue(2)))
    }

    @Test
    fun letterStopsListOnlyPresentInitialsPerLevel() = runTest {
        val base = entries(1).first()
        fun row(n: Int, level: Int, reading: String) = base.copy(
            key = "k$n", level = level,
            card = base.card.copy(reading = base.card.reading.copy(canonical = reading), noReading = reading.isEmpty()),
        )
        val one = listOf(row(1, 1, "ai4"), row(2, 1, "ba1"), row(3, 1, "bei1 zi5"), row(4, 1, "zai4"), row(5, 1, ""))
        val two = listOf(row(6, 2, "ba3"), row(7, 2, "Chang2 Cheng2"))
        val model = buildHskGrid(identity, listOf(HskLevelCount(1, 5), HskLevelCount(2, 2)), mapOf(1 to one, 2 to two))
        // The first letter of a level leads to its header, the others to their first card.
        assertEquals(listOf(HskLetterStop('A', 0), HskLetterStop('B', 2), HskLetterStop('Z', 4), HskLetterStop('#', 5)), model.lettersByLevel[1])
        assertEquals(listOf(HskLetterStop('B', 6), HskLetterStop('C', 8)), model.lettersByLevel[2])
    }

    @Test
    fun grammarPointsSitUnderTheirCategoryWithoutLetters() {
        fun label(text: String) = Label(text, text, text, text)
        fun point(id: Int, level: Int, category: String) = GrammarPoint(id, level, label(category), "把", "把", label("g"), emptyList())
        val points = listOf(point(1, 1, "Nouns"), point(2, 1, "Nouns"), point(3, 1, "Verbs"), point(4, 2, "Verbs"))
        val levels = grammarLevelCounts(points)
        assertEquals(listOf(HskLevelCount(1, 3), HskLevelCount(2, 1)), levels)
        val model = buildHskGrid(identity.copy(section = HskSection.GRAMMAR), levels, points.groupBy { it.level }.mapValues { grammarItems(it.value) })
        assertEquals(
            listOf("header", "Nouns", "1", "2", "Verbs", "3", "header", "Verbs", "4"),
            model.items.map {
                when (it) {
                    is HskGridItem.LevelHeader -> "header"
                    is HskGridItem.Category -> it.name.en
                    is HskGridItem.Point -> it.point.id.toString()
                    is HskGridItem.Entry -> "entry"
                }
            },
        )
        assertEquals(6, model.headerIndexByLevel[2])
        assertTrue(model.lettersByLevel.values.all { it.isEmpty() })
        assertTrue(HskSection.GRAMMAR in hskSections(DictMode.MANDARIN))
        assertFalse(HskSection.GRAMMAR in hskSections(DictMode.CANTONESE))
    }

    @Test
    fun keysAreUniqueAndDuplicateRowsAreDropped() = runTest {
        val one = entries(1)
        val model = buildHskGrid(identity, listOf(HskLevelCount(1, 300)), mapOf(1 to one + one.take(2)))
        val keys = model.items.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(1 + one.size, model.items.size)
    }

    @Test
    fun emptyOrUnloadedLevelsGetNoHeader() = runTest {
        val levels = listOf(HskLevelCount(1, 300), HskLevelCount(2, 200), HskLevelCount(4, 1000))
        val partial = buildHskGrid(identity, levels, mapOf(1 to entries(1)))
        assertFalse(partial.complete)
        assertEquals(listOf(1), partial.headerIndexByLevel.keys.toList())
        // Unloaded levels stay in the selector; a level loaded with no rows is omitted (HSK-081).
        assertEquals(listOf(1, 2, 4), partial.levels.map { it.level })
        val whole = buildHskGrid(identity, levels, mapOf(1 to entries(1), 2 to emptyList(), 4 to entries(4)))
        assertTrue(whole.complete)
        assertEquals(listOf(1, 4), whole.levels.map { it.level })
        assertEquals(listOf(1, 4), whole.headerIndexByLevel.keys.toList())
        assertTrue(buildHskGrid(identity, emptyList(), emptyMap()).items.isEmpty())
    }

    @Test
    fun characterCardsAreKeyedPerLevel() = runTest {
        val cards = FakeDictionary().hskChars(1..2, Script.SIMPLIFIED)
        val items = hskCharItems(cards)
        assertEquals(cards.size, items.map { it.key }.toSet().size)
        assertTrue(items.all { it.card.hskLevels.isEmpty() })
    }

    @Test
    fun secondColumnNeedsA580DpListPaneInSplitLayout() {
        assertEquals(1, hskColumnCount(759f, twoPane = false))
        assertEquals(1, hskColumnCount(339f, twoPane = true))
        assertEquals(1, hskColumnCount(579.9f, twoPane = true))
        assertEquals(2, hskColumnCount(580f, twoPane = true))
        assertEquals(2, hskColumnCount(600f, twoPane = true))
        assertEquals(listOf(138, 164, 124, 178, 146, 156, 132, 172), HskSkeletonHeights)
    }

    @Test
    fun phaseShowsSkeletonOnlyBeforeFirstContent() = runTest {
        val model = buildHskGrid(identity, listOf(HskLevelCount(1, 300)), mapOf(1 to entries(1)))
        assertEquals(HskPhase.LOADING, hskPhase(loading = true, model = null))
        assertEquals(HskPhase.CONTENT, hskPhase(loading = true, model = model))
        assertEquals(HskPhase.EMPTY, hskPhase(loading = false, model = null))
        assertEquals(HskPhase.EMPTY, hskPhase(loading = false, model = buildHskGrid(identity, emptyList(), emptyMap())))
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
