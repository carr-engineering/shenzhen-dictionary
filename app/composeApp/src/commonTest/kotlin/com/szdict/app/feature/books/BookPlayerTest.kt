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
import kotlinx.coroutines.flow.Flow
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

    private fun TestScope.player(): BookPlayer {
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
        )
        return BookPlayer(AppSession(env, TestScope(UnconfinedTestDispatcher(testScheduler))), object : SpokenText {
            override val chinese = true
            override val shownScript: ScriptVariant? = null
            override val page: Any? = null
            override fun sentences() = listOf(first, second)
            override fun voiceText(key: TextKey) = "今天很冷啊。我们回家吧。"
        })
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
