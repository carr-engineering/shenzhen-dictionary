package com.szdict.core

import com.szdict.core.api.BookPage
import com.szdict.core.api.PageColor
import com.szdict.core.api.DailyPick
import com.szdict.core.api.DictMode
import com.szdict.core.api.FakeDictionary
import com.szdict.core.api.InputMethod
import com.szdict.core.api.LatestOnly
import com.szdict.core.api.PassageSettings
import com.szdict.core.api.QueryKind
import com.szdict.core.api.Reading
import com.szdict.core.api.Romanisation
import com.szdict.core.api.Route
import com.szdict.core.api.Routes
import com.szdict.core.api.Script
import com.szdict.core.api.SearchSide
import com.szdict.core.api.SectionKind
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.Settings
import com.szdict.core.api.SettingsCodec
import com.szdict.core.api.WordWindowPlace
import com.szdict.core.api.SettingsKeys
import com.szdict.core.api.ThemeMode
import com.szdict.core.api.UiLang
import com.szdict.core.api.UiLanguageSetting
import com.szdict.core.api.VoiceLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutesTest {
    @Test
    fun parseTable() {
        assertEquals(Route.Home(null), Routes.parse("/"))
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh"))
        assertEquals(Route.Home(DictMode.CANTONESE), Routes.parse("/yue/"))
        assertEquals(Route.Search(DictMode.MANDARIN, "你好 nh", SearchSide.CHINESE), Routes.parse("/zh/search?q=%E4%BD%A0%E5%A5%BD+nh&side=zh"))
        assertEquals(Route.Search(DictMode.CANTONESE, "walk", null), Routes.parse("https://szdict.com/yue/search?q=walk&side=bogus#frag"))
        assertEquals(Route.Word(DictMode.MANDARIN, "528f8af3bfdae027"), Routes.parse("https://szdict.com/zh/word/528f8af3bfdae027"))
        assertEquals(Route.WordRef(DictMode.MANDARIN, Script.SIMPLIFIED, "电脑", "dian4-nao3"),
            Routes.parse("https://szdict.com/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3"))
        assertEquals(Route.WordRef(DictMode.CANTONESE, Script.TRADITIONAL, "唔該", "m4-goi1"), Routes.parse("/yue-hant/word/唔該/m4-goi1"))
        assertEquals(Route.WordRef(DictMode.MANDARIN, Script.TRADITIONAL, "乾", "gan1"), Routes.parse("/zh-hant/word/乾/gan1/"))
        // A headword without its reading searches for it (GLB-110).
        assertEquals(Route.Search(DictMode.MANDARIN, "恨不得", null), Routes.parse("https://szdict.com/zh-hans/word/%E6%81%A8%E4%B8%8D%E5%BE%97"))
        assertEquals(Route.Search(DictMode.CANTONESE, "行", null), Routes.parse("/yue-hant/word/行/"))
        assertEquals(Route.Hsk(DictMode.MANDARIN, null), Routes.parse("/zh/hsk"))
        assertEquals(Route.Hsk(DictMode.CANTONESE, 7), Routes.parse("/yue/hsk/7"))
        assertEquals(Route.Lesson("ao4j4x", "using-ba-sentences"), Routes.parse("https://szdict.com/zh/grammar/using-ba-sentences-ao4j4x"))
        assertEquals(Route.Lesson("ao4j4x"), Routes.parse("/zh/grammar/ao4j4x"))
        assertEquals(Route.Lesson("ao4j4x", "using-ba-sentences", DictMode.CANTONESE), Routes.parse("/yue/grammar/using-ba-sentences-ao4j4x"))
        assertEquals(Route.Reading, Routes.parse("/reading"))
        assertEquals(Route.Ocr, Routes.parse("/ocr"))
        assertEquals(Route.Voice, Routes.parse("/voice"))
        assertEquals(Route.Settings, Routes.parse("/settings"))
        assertEquals(Route.Privacy, Routes.parse("https://szdict.com/privacy"))
    }

    @Test
    fun fallbacks() {
        // GLB-112: unknown under a valid mode → that mode's Search; anything else → "/".
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh/unknown/thing"))
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh/word/NOT-A-KEY"))
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh/hsk/9"))
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh/grammar"))
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh/grammar/using-ba"))
        assertEquals(Route.Home(DictMode.CANTONESE), Routes.parse("/yue/grammar/using-ba"))
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh/search"))
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh/search?q=%20"))
        assertEquals(Route.Home(null), Routes.parse("/fr/word/528f8af3bfdae027"))
        assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("/zh-hans/word"))
        assertEquals(Route.Home(DictMode.CANTONESE), Routes.parse("/yue-hans"))
        assertEquals(Route.Home(null), Routes.parse("/zh-latn/word/电脑/dian4-nao3"))
        assertEquals(Route.Home(null), Routes.parse("/reading/extra"))
        assertEquals(Route.Home(null), Routes.parse("/voice", voiceAvailable = false))
        assertEquals(Route.Home(null), Routes.parse(""))
        assertEquals("a b", (Routes.parse("/zh/search?q=a%0Ab") as Route.Search).query)
    }

    @Test
    fun buildRoundTrips() {
        val routes = listOf(
            Route.Home(null), Route.Home(DictMode.CANTONESE), Route.Search(DictMode.MANDARIN, "你好 & nǐ=hǎo?", SearchSide.ENGLISH),
            Route.Search(DictMode.CANTONESE, "nei5 hou2"), Route.Word(DictMode.CANTONESE, "0123456789abcdef"),
            Route.WordRef(DictMode.MANDARIN, Script.TRADITIONAL, "電腦", "dian4-nao3"),
            Route.WordRef(DictMode.CANTONESE, Script.SIMPLIFIED, "一系...一系", "jat1-hai6-jat1-hai6"),
            Route.Hsk(DictMode.MANDARIN), Route.Hsk(DictMode.MANDARIN, 3),
            Route.Lesson("ao4j4x", "using-ba-sentences"), Route.Lesson("ao4j4x"), Route.Lesson("ao4j4x", "x", DictMode.CANTONESE), Route.Reading, Route.Ocr, Route.Voice, Route.Settings, Route.Privacy,
        )
        for (r in routes) assertEquals(r, Routes.parse(Routes.build(r)), Routes.build(r))
        assertEquals("/zh/search?q=%E4%BD%A0%E5%A5%BD&side=zh", Routes.build(Route.Search(DictMode.MANDARIN, "你好", SearchSide.CHINESE)))
        assertEquals("https://szdict.com/yue/word/0123456789abcdef", Routes.url(Route.Word(DictMode.CANTONESE, "0123456789abcdef")))
        assertEquals("/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3",
            Routes.build(Routes.word(DictMode.MANDARIN, Script.SIMPLIFIED, "电脑", "電腦", "dian4 nao3")))
        assertEquals("nv3-ren2", Routes.readingSlug("nü3 ren2"))
        assertEquals("lv4", Routes.readingSlug("lu:4"))
        assertEquals("yi1-shi4-yi1-er4-shi4-er4", Routes.readingSlug("yi1 shi4 yi1 , er4 shi4 er4"))
        assertEquals("Wang2", Routes.readingSlug("Wang2"))
        assertEquals("_", Routes.readingSlug(""))
    }

    @Test
    fun listPagesHaveAddresses() {
        for ((path, route) in listOf(
            "/zh/hsk/more" to Route.Hsk(DictMode.MANDARIN, Routes.BEYOND_HSK),
            "/zh/radicals" to Route.Radicals(DictMode.MANDARIN),
            "/zh/history" to Route.History(DictMode.MANDARIN),
            "/yue/radicals/85" to Route.Radicals(DictMode.CANTONESE, 85),
        )) {
            assertEquals(route, Routes.parse("https://szdict.com$path"))
            assertEquals(path, Routes.build(route))
        }
        for (path in listOf("/zh/hsk/0", "/zh/radicals/0", "/zh/radicals/215", "/zh/radicals/085")) assertEquals(Route.Home(DictMode.MANDARIN), Routes.parse("https://szdict.com$path"))
    }
}

class DailyPickTest {
    @Test
    fun specVectors() {
        assertEquals(0xE220A8397B1DCDAFuL, DailyPick.splitmix64(0uL))
        assertEquals(0x67C657EB0895804CuL, DailyPick.splitmix64(0x0000007F00005100uL))
        assertEquals(0x19BA2418AFBBFAE1uL, DailyPick.splitmix64(0xFFFFFFFEFFFFFFFFuL))
        assertEquals(0x0000187F00005100uL, DailyPick.seed(20736, 0x7F))
        assertEquals(0xFFFFE7FEFFFFFFFFuL, DailyPick.seed(-1, 0x01))
        assertEquals(listOf(7, 9, 8, 3, 6, 4, 5, 1, 0, 2), DailyPick.deck(0, 0x7F, 10).toList())
        assertEquals(listOf(8, 3, 6, 2, 1, 7, 4, 0, 9, 5), DailyPick.deck(-1, 0x01, 10).toList())
        assertEquals(5411, DailyPick.index(20736, 0x7F, 11000))
        assertEquals(497677L, DailyPick.slot(20736, 13, 1))
        assertEquals(202, DailyPick.index(497677, 0x07, 1010, 1))
        assertEquals(4, DailyPick.index(-3, 0x7F, 7))
    }

    @Test
    fun slotsLineUpWithLocalMidnight() {
        assertEquals(20736L, DailyPick.slot(20736, 0))
        assertEquals(20736L, DailyPick.slot(20736, 23))
        assertEquals(20736L * 2 + 1, DailyPick.slot(20736, 12, 12))
        assertEquals(-1L, DailyPick.slot(-1, 23, 24))
        assertEquals(-3L, DailyPick.slot(-1, 0, 8))
        assertEquals(DailyPick.DAY_HOURS, DailyPick.INTERVALS.last())
        assertTrue(DailyPick.INTERVALS.all { DailyPick.DAY_HOURS % it == 0 })
    }

    @Test
    fun everyWordOncePerCycle() {
        for (n in listOf(3, 7, 50, 1010)) for (cycle in -2L..2L) {
            val picks = (0 until n).map { DailyPick.index(cycle * n + it, 0x07, n) }
            assertEquals((0 until n).toSet(), picks.toSet(), "n=$n cycle=$cycle")
        }
    }

    @Test
    fun noRepeatAcrossCycles() {
        for (n in listOf(2, 3, 4, 5, 10)) for (interval in listOf(1, 24)) for (cycle in -40L..40L) {
            val last = DailyPick.index(cycle * n - 1, 0x7F, n, interval)
            val first = DailyPick.index(cycle * n, 0x7F, n, interval)
            assertTrue(last != first, "n=$n interval=$interval cycle=$cycle")
        }
    }

    @Test
    fun variantsSpreadAcrossTheDeck() {
        assertEquals(listOf(0, 50, 25, 75, 12, 62, 37, 87), (0..7).map { DailyPick.offset(it, 100) })
        assertEquals(0, DailyPick.offset(-1, 100))
        assertEquals(0, DailyPick.offset(3, 0))
    }

    @Test
    fun variantsNeverShareAWord() {
        for (n in listOf(4, 7, 50, 1010)) for (slot in -30L..30L) {
            val picks = (0 until 4).map { DailyPick.index(slot, 0x07, n, variant = it) }
            assertEquals(4, picks.toSet().size, "n=$n slot=$slot")
        }
        for (slot in -5L..5L) assertTrue(DailyPick.index(slot, 0x7F, 2) != DailyPick.index(slot, 0x7F, 2, variant = 1))
    }

    @Test
    fun everyVariantShowsEveryWordOncePerCycle() {
        for (n in listOf(3, 7, 50)) for (variant in 0..5) {
            val picks = (0 until n).map { DailyPick.index(n.toLong() + it, 0x07, n, variant = variant) }
            assertEquals((0 until n).toSet(), picks.toSet(), "n=$n variant=$variant")
        }
    }

    @Test
    fun variantZeroIsThePlainPick() {
        for (slot in -5L..5L) assertEquals(DailyPick.index(slot, 0x7F, 1000), DailyPick.index(slot, 0x7F, 1000, variant = 0))
    }

    @Test
    fun indexIsStableAndBounded() {
        assertEquals(-1, DailyPick.index(1, 0x7F, 0))
        assertEquals(0, DailyPick.index(-9, 0x7F, 1))
        val n = 11000
        assertEquals(DailyPick.index(20736, 0x7F, n), DailyPick.index(20736, 0x7F, n))
        assertTrue((-5L..5L).all { DailyPick.index(it, 0x7F, n) in 0 until n })
        // Changing the mask or the interval changes the sequence.
        assertTrue((0L..20L).any { DailyPick.index(it, 0x7F, n) != DailyPick.index(it, 0x01, n) })
        assertTrue((0L..20L).any { DailyPick.index(it, 0x7F, n, 24) != DailyPick.index(it, 0x7F, n, 12) })
    }
}

class SettingsTest {
    @Test
    fun defaults() {
        val s = SettingsCodec.decode(emptyMap())
        assertEquals(Settings(), s)
        assertEquals(DictMode.MANDARIN, s.dictionaryMode)
        assertEquals(Script.SIMPLIFIED, s.script)
        assertEquals(Script.TRADITIONAL, s.script(DictMode.CANTONESE))
        assertEquals(SearchSide.ENGLISH, s.searchSide)
        assertTrue(s.voiceAutoStart)
        assertEquals(VoiceLanguage.MANDARIN, s.voiceLanguage)
        assertTrue(s.toneColors && s.showPronunciation && s.showBoundaries && !s.cameraAutoSave)
    }

    @Test
    fun voiceLanguageFollowsDictionaryOnlyWhenItsPreferenceChanges() {
        val stored = mapOf(SettingsKeys.DICTIONARY_MODE to "cantonese")
        assertEquals(VoiceLanguage.CANTONESE, SettingsCodec.decode(stored).voiceLanguage)
        val english = SettingsCodec.decode(stored).copy(voiceLanguage = VoiceLanguage.ENGLISH, voiceAutoStart = false)
        assertEquals(english, SettingsCodec.decode(SettingsCodec.encode(english)))
        assertEquals(english, english.withDictionaryModePreference(DictMode.CANTONESE))
        assertEquals(VoiceLanguage.MANDARIN, english.withDictionaryModePreference(DictMode.MANDARIN).voiceLanguage)
    }

    @Test
    fun roundTrip() {
        val s = Settings(
            DictMode.CANTONESE, Script.TRADITIONAL, Script.SIMPLIFIED, UiLanguageSetting.ZH_HANT, ThemeMode.DARK, false, false, false,
            InputMethod.HANDWRITING, SearchSide.CHINESE, "你好", "nei5 hou2", true,
        )
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
        assertEquals(SettingsKeys.all.toSet(), SettingsCodec.encode(s).keys)
        assertEquals(mapOf(SettingsKeys.TONE_COLORS to "true"), SettingsCodec.diff(s, s.copy(toneColors = true)))
    }

    @Test
    fun readingSettingsRoundTripAndRejectCorruptValues() {
        val s = Settings(hskLevel = 3, bookTextSize = 5, bookVoiceChinese = "mei", bookVoiceEnglish = "oscar", voiceSpeed = 130, sentencePause = 7, matchSentenceLength = true, naturalVoicesDeclined = true, bookFolderAsked = true)
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
        val bad = SettingsCodec.decode(mapOf(SettingsKeys.HSK_LEVEL to "9", SettingsKeys.BOOK_TEXT_SIZE to "-1", SettingsKeys.VOICE_SPEED to "3", SettingsKeys.SENTENCE_PAUSE to "21"))
        assertEquals(Settings(), bad)
        // The quarter steps of earlier versions.
        assertEquals(listOf(80, 100, 130, 150, 180), listOf("75", "100", "125", "150", "175").map { SettingsCodec.decode(mapOf(SettingsKeys.VOICE_SPEED to it)).voiceSpeed })
    }

    @Test
    fun thePageColourOfBooksIsKept() {
        for (page in BookPage.entries) assertEquals(page, SettingsCodec.decode(SettingsCodec.encode(Settings(bookPage = page))).bookPage)
        assertEquals(BookPage.PAPER, SettingsCodec.decode(mapOf(SettingsKeys.BOOK_PAGE to "pink")).bookPage)
        val own = Settings(bookPage = BookPage.CUSTOM, bookPageColor = PageColor(300, 20, 100))
        assertEquals(own, SettingsCodec.decode(SettingsCodec.encode(own)))
        for (bad in listOf("", "1,2", "360,0,0", "a,b,c", "10,101,0")) assertEquals(null, PageColor.decode(bad), bad)
    }

    @Test
    fun booksFollowTheAppUntilASettingIsChangedInABook() {
        val app = Settings(showPronunciation = false, onlyUnknown = false, showBoundaries = false)
        assertEquals(app.passages, app.bookPassages)
        // One setting changed in a book: that one is the books' own, the others still follow, and the app keeps its values.
        val own = app.copy(bookOnlyUnknown = true)
        assertEquals(PassageSettings(false, true, true, false), own.bookPassages)
        assertEquals(app.passages, own.passages)
        assertEquals(PassageSettings(true, true, true, true), own.copy(showPronunciation = true, onlyUnknown = false, showBoundaries = true).bookPassages)
        // The same value as the app's is a choice too.
        assertEquals(false, own.copy(bookShowBoundaries = false).copy(showBoundaries = true).bookPassages.showBoundaries)
        for (s in listOf(app, own, own.copy(bookShowPronunciation = true, bookShowBoundaries = false))) assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
        // Tone colours can go in books alone.
        val plain = app.copy(bookToneColors = false)
        assertEquals(listOf(false, true), listOf(plain.bookPassages.toneColors, plain.passages.toneColors))
        assertEquals(plain, SettingsCodec.decode(SettingsCodec.encode(plain)))
        assertEquals(null, SettingsCodec.decode(mapOf(SettingsKeys.BOOK_ONLY_UNKNOWN to "9")).bookOnlyUnknown)
    }

    @Test
    fun theChoiceOutlivesHidingTheReadings() {
        fun reload(s: Settings) = SettingsCodec.decode(SettingsCodec.encode(s))
        val hidden = reload(Settings(onlyUnknown = false, bookOnlyUnknown = true).copy(showPronunciation = false, bookShowPronunciation = false))
        val shown = reload(hidden.copy(showPronunciation = true, bookShowPronunciation = true))
        assertEquals(false, shown.passages.onlyUnknown)
        assertEquals(true, shown.bookPassages.onlyUnknown)
    }

    @Test
    fun wordWindowPlaceRoundTripsAndRejectsCorruptValues() {
        val place = WordWindowPlace(fromRight = true, x = 12.5f, fromBottom = false, y = 80f)
        val s = Settings(wordWindowPlace = place)
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
        assertEquals(null, SettingsCodec.decode(SettingsCodec.encode(Settings())).wordWindowPlace)
        for (bad in listOf("", "right,12", "up,1,top,2", "left,-3,top,2", "left,NaN,top,2", "left,1,middle,2")) {
            assertEquals(null, WordWindowPlace.decode(bad), bad)
        }
    }

    @Test
    fun textSizeRoundTripsAndFallsBack() {
        for (size in com.szdict.core.api.TextSize.entries) assertEquals(size, SettingsCodec.decode(SettingsCodec.encode(Settings(textSize = size))).textSize)
        assertEquals(com.szdict.core.api.TextSize.DEFAULT, SettingsCodec.decode(mapOf(SettingsKeys.TEXT_SIZE to "huge")).textSize)
    }

    @Test
    fun corruptValuesFallBackPerKey() {
        val stored = mapOf(
            SettingsKeys.DICTIONARY_MODE to "klingon", SettingsKeys.script(DictMode.MANDARIN) to "traditional", SettingsKeys.TONE_COLORS to "maybe",
            SettingsKeys.SHOW_BOUNDARIES to "false", SettingsKeys.THEME_MODE to "", SettingsKeys.SEARCH_SIDE to null,
            SettingsKeys.lastSearchQuery(DictMode.MANDARIN) to "a\r\nb c", "unknown_key" to "x",
        )
        val s = SettingsCodec.decode(stored)
        assertEquals(DictMode.MANDARIN, s.dictionaryMode)   // corrupt → default
        assertEquals(Script.TRADITIONAL, s.scriptMandarin)  // valid neighbours survive
        assertTrue(s.toneColors)
        assertEquals(false, s.showBoundaries)
        assertEquals(ThemeMode.SYSTEM, s.themeMode)
        assertEquals(SearchSide.ENGLISH, s.searchSide)
        assertEquals("a b c", s.lastQueryMandarin)
    }

    @Test
    fun perModeValues() {
        val s = Settings().withScript(DictMode.CANTONESE, Script.SIMPLIFIED).withLastQuery(DictMode.CANTONESE, "ngo5")
        assertEquals(Script.SIMPLIFIED, s.script(DictMode.CANTONESE))
        assertEquals(Script.SIMPLIFIED, s.script(DictMode.MANDARIN))
        assertEquals("", s.lastQuery(DictMode.MANDARIN))
        assertEquals("ngo5", s.copy(dictionaryMode = DictMode.CANTONESE).lastSearchQuery)
        assertEquals(UiLang.ZH_HANT, UiLanguageSetting.SYSTEM.resolve("zh-HK"))
        assertEquals(UiLang.ZH_HANS, UiLanguageSetting.SYSTEM.resolve("zh_CN"))
        assertEquals(UiLang.ZH_HANS, UiLanguageSetting.SYSTEM.resolve("zh-Hans-HK"))
        assertEquals(UiLang.EN, UiLanguageSetting.SYSTEM.resolve("ja-JP"))
        assertEquals(UiLang.EN, UiLanguageSetting.EN.resolve("zh-TW"))
    }
}

class RomanisationTest {
    @Test
    fun toneMarkPlacement() {
        val cases = mapOf(
            "hao3" to "hǎo", "mei2" to "méi", "xie3" to "xiě", "lüe4" to "lüè", "lu:e4" to "lüè", "dou1" to "dōu", "gui4" to "guì",
            "liu2" to "liú", "duo1" to "duō", "jiong3" to "jiǒng", "nü3" to "nǚ", "nv3" to "nǚ", "ma5" to "ma", "Ou1" to "Ōu",
            "m2" to "\u1E3F", "n3" to "\u0148", "ng2" to "\u0144g", "m4" to "m\u0300", "n1" to "n\u0304", "ng4" to "\u01F9g", "r5" to "r", "xx" to "xx",
        )
        for ((numbered, marked) in cases) assertEquals(marked, Romanisation.pinyinSyllableToMarked(numbered), numbered)
        assertEquals("nǐ hǎo", Romanisation.pinyinToMarked("ni3 hao3"))
        assertEquals("Zhōng guó", Romanisation.pinyinToMarked("Zhong1 guo2"))
        assertEquals("nǐhǎo", Romanisation.pinyinToMarked("ni3hao3"))
        assertEquals("nei5 hou2", Romanisation.display(DictMode.CANTONESE, "nei5 hou2"))
    }

    @Test
    fun toneColours() {
        assertEquals(listOf("ni", "hao") to listOf(3, 3), Romanisation.parseCanonical("ni3 hao3"))
        assertEquals(listOf("lü", "t") to listOf(4, 0), Romanisation.parseCanonical("lu:4 T"))
        assertEquals(2, Romanisation.toneColourIndex(3, DictMode.MANDARIN))
        assertEquals(-1, Romanisation.toneColourIndex(6, DictMode.MANDARIN))
        assertEquals(5, Romanisation.toneColourIndex(6, DictMode.CANTONESE))
        assertEquals(-1, Romanisation.toneColourIndex(0, DictMode.CANTONESE))
        val r = Reading("nǐ hǎo", "ni3 hao3", listOf("ni", "hao"), listOf(3, 3))
        assertEquals(listOf(2, 2), Romanisation.toneColourSlots("你好", r, DictMode.MANDARIN))
        assertNull(Romanisation.toneColourSlots("T恤衫", r, DictMode.MANDARIN))
        assertEquals(listOf(2, 2), Romanisation.toneColourSlots("𠀀好", r, DictMode.MANDARIN))
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LatestOnlyTest {
    @Test
    fun slowSupersededQueryNeverOverwritesNewerResult() = runTest {
        val applied = ArrayList<String>()
        val runner = LatestOnly<String, String>(backgroundScope, work = { q -> delay(if (q == "slow") 1000 else 10); "r:$q" }) { _, r -> applied.add(r.getOrThrow()) }
        runner.submit("slow")
        advanceTimeBy(100)
        runner.submit("fast")
        advanceTimeBy(60_000); runCurrent()
        assertEquals(listOf("r:fast"), applied)
    }

    @Test
    fun tenKeystrokesAndBackspacesCompleteExactlyOneSearch() = runTest {
        var started = 0
        var completed = 0
        val applied = ArrayList<String>()
        val runner = LatestOnly<String, String>(backgroundScope, work = { q -> started++; delay(50); completed++; q }) { _, r -> applied.add(r.getOrThrow()) }
        val typed = "nihaoshiji"
        for (i in 1..typed.length) { runner.submit(typed.take(i)); advanceTimeBy(5) }
        for (i in typed.length - 1 downTo 1) { runner.submit(typed.take(i)); advanceTimeBy(5) }
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, completed)
        assertEquals(listOf("n"), applied)
        assertTrue(started >= 1)
    }

    @Test
    fun nonCooperativeOperationCannotClobberNewerState() = runTest {
        val applied = ArrayList<String>()
        // The first operation ignores cancellation and still returns a value.
        val runner = LatestOnly<String, String>(backgroundScope, work = { q ->
            if (q == "stubborn") withContext(NonCancellable) { delay(500) } else delay(10)
            q
        }) { _, r -> applied.add(r.getOrThrow()) }
        runner.submit("stubborn")
        advanceTimeBy(50)
        runner.submit("new")
        advanceTimeBy(60_000); runCurrent()
        assertEquals(listOf("new"), applied)
    }

    @Test
    fun invalidateDropsInFlightAndErrorsAreDelivered() = runTest {
        val applied = ArrayList<String>()
        val runner = LatestOnly<String, String>(backgroundScope, work = { q -> delay(20); if (q == "boom") error("failed") else q }) { q, r ->
            applied.add(r.fold({ it }, { "error:$q" }))
        }
        val g = runner.submit("ni")
        advanceTimeBy(5)
        assertTrue(runner.invalidate() > g) // blank query: the empty state is applied by the caller at once
        advanceTimeBy(60_000); runCurrent()
        assertTrue(applied.isEmpty())
        runner.submit("boom")
        advanceTimeBy(60_000); runCurrent()
        runner.submit("ok")
        advanceTimeBy(60_000); runCurrent()
        assertEquals(listOf("error:boom", "ok"), applied) // a failure leaves the runner usable (SRCH-172)
        runner.close()
    }

    @Test
    fun cancellationIsNotAnError() = runTest {
        val applied = ArrayList<Result<String>>()
        val runner = LatestOnly<String, String>(backgroundScope, work = { throw CancellationException("stop") }) { _, r -> applied.add(r) }
        runner.submit("x")
        advanceTimeBy(60_000); runCurrent()
        assertTrue(applied.isEmpty())
    }
}

class FakeDictionaryTest {
    private val dict = FakeDictionary()
    private val s = Script.SIMPLIFIED

    @Test
    fun sampleEntries() = runTest {
        val r = dict.search("你好", s)
        assertEquals(QueryKind.HANZI, r.kind)
        assertEquals("你好", r.chinese.sections.first().groups.single().cards.single().headword)
        assertEquals("研究生", dict.search("graduate student", s).english.sections.single().cards.first().headword)
        assertEquals("我們", dict.search("women", Script.TRADITIONAL).chinese.sections.first().cards.first().headword)
        val sentence = dict.search("我们研究生命科学", s)
        assertTrue(sentence.chinese.isSentence)
        assertEquals(SectionKind.GROUPS, sentence.chinese.sections.first().kind)
        val p = dict.analyse("我们 你好", SegmentationMode.HANZI)
        assertEquals(2, p.segments.size)
        assertTrue(dict.spansAt(p, 3, s).candidates.isNotEmpty())
        val d = dict.entryDetail(r.chinese.sections.first().groups[0].cards[0].id, s)
        assertEquals(listOf("你", "好"), d.characters)
        assertEquals(d.id, dict.entryDetailByKey(d.naturalKey, s).id)
        assertTrue(dict.popular(s).isNotEmpty() && dict.hsk(1..7, s).isNotEmpty())
        assertEquals(dict.wordOfTheDay(100, s)?.id, dict.wordOfTheDay(100, s)?.id)
    }
}
