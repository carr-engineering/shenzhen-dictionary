package com.szdict.app.feature.books

import com.szdict.app.AppEnv
import com.szdict.app.AppSession
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.app.platform.Clipboard
import com.szdict.app.platform.LinkOpener
import com.szdict.app.platform.NoAudioPlayer
import com.szdict.app.platform.NoSpeaker
import com.szdict.app.platform.SettingsStorage
import com.szdict.app.platform.Translator
import com.szdict.core.api.FakeDictionary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Where play starts (MED-101). */
@OptIn(ExperimentalCoroutinesApi::class)
class BookPlayerTest {
    private val key = TextKey(0, 0)
    private val first = SentenceRef(key, 0, 6)
    private val second = SentenceRef(key, 6, 12)

    private fun TestScope.player(services: Map<String, Any> = emptyMap(), text: SpokenText = book): BookPlayer {
        val env = AppEnv(
            openDictionary = { FakeDictionary(it) },
            settingsStorage = object : SettingsStorage {
                override val values: Flow<Map<String, String>> = flowOf(emptyMap())
                override suspend fun update(changes: Map<String, String?>) {}
                override fun flushBlocking(changes: Map<String, String?>) {}
            },
            audio = NoAudioPlayer,
            speaker = NoSpeaker,
            clipboard = object : Clipboard {
                override val hasText: Flow<Boolean> = flowOf(false)
                override fun refresh() {}
                override fun readText(): String? = null
                override suspend fun writeText(text: String) = true
            },
            translator = object : Translator { override fun translate(text: String, sourceLanguageTag: String) {} },
            links = object : LinkOpener { override fun open(url: String) {} },
            services = services,
        )
        return BookPlayer(AppSession(env, TestScope(UnconfinedTestDispatcher(testScheduler))), text)
    }

    private val book = object : SpokenText {
        override val chinese = true
        override val shownScript: ScriptVariant? = null
        override val page: Any? = null
        override fun sentences() = listOf(first, second)
        override fun voiceText(key: TextKey) = "今天很冷啊。我们回家吧。"
    }

    /** Says nothing and never comes to an end; keeps what it was asked for. */
    private class Speech(chinese: List<BookVoice>) : BookSpeech {
        val said = ArrayList<Triple<String, String?, String>>()
        val ahead = ArrayList<List<String?>>()
        override val voices = MutableStateFlow(chinese + BookVoice("amelia", "Amelia", false))
        override suspend fun speak(sentence: String, following: List<SpokenPiece>, voice: BookVoice?, languageTag: String, speed: Float, pause: Silence, onSilence: (Int) -> Unit, onRange: (SpokenRange) -> Unit): Boolean {
            said += Triple(sentence, voice?.id, languageTag)
            ahead += following.map { it.voice?.id }
            awaitCancellation()
        }
        override fun stop() {}
    }

    /** `请勿触摸` / `Do not touch` / `谢谢` */
    private val sign = object : SpokenText {
        val text = "请勿触摸\nDo not touch\n谢谢"
        val parts = spokenParts(text)
        override val chinese = true
        override fun chinese(sentence: SentenceRef) = parts.first { it.range.first == sentence.start }.chinese
        override val shownScript: ScriptVariant? = null
        override val page: Any? = null
        override fun sentences() = parts.map { SentenceRef(key, it.range.first, it.range.last + 1) }
        override fun voiceText(key: TextKey) = text
    }

    @Test
    fun meiAndAmeliaAreTheVoicesUntilOthersAreChosen() {
        assertEquals(listOf("Mei", "Wei", "Hao"), NeuTtsVoices.filter { it.chinese }.map { it.name })
        assertEquals("Amelia", NeuTtsVoices.first { !it.chinese }.name)
    }

    @Test
    fun everySentenceIsReadAndPreparedByTheVoiceOfItsLanguage() = runTest {
        val speech = Speech(listOf(BookVoice("mei", "Mei", true)))
        val player = player(mapOf(BookSpeech.KEY to speech), sign)
        player.start(sign.sentences().first())
        testScheduler.runCurrent()
        assertEquals(listOf("amelia", "mei"), speech.ahead.single())
        player.next()
        testScheduler.runCurrent()
        assertEquals(listOf(Triple("请勿触摸", "mei", "zh-CN"), Triple("Do not touch", "amelia", "en-US")), speech.said.toList<Triple<String, String?, String>>())
        player.stop()
    }

    @Test
    fun aLanguageWithoutAVoiceOfTheAppIsLeftToTheSystem() = runTest {
        val speech = Speech(emptyList())
        val player = player(mapOf(BookSpeech.KEY to speech), sign)
        player.start(sign.sentences().first())
        testScheduler.runCurrent()
        assertEquals(Triple<String, String?, String>("请勿触摸", null, "zh-CN"), speech.said.single())
        assertEquals(listOf("amelia", null), speech.ahead.single())
        player.stop()
    }

    @Test
    fun aTappedWordIsAPlaceToStartFromBeforeAnythingWasRead() = runTest {
        val player = player()
        assertFalse(player.hasPlace)
        player.tapped(second, 8)
        assertTrue(player.hasPlace)
        assertEquals(second, player.current)
        assertEquals(8f, player.position)
        assertFalse(player.marked, "nothing was read aloud, so nothing stays marked")
    }

    @Test
    fun theWordSheetMovesThePlaceAndAnotherChapterForgetsIt() = runTest {
        val player = player()
        player.tapped(first, 0)
        player.moved(second, 6)
        assertEquals(second, player.current)
        player.reset()
        assertFalse(player.hasPlace)
    }
}
