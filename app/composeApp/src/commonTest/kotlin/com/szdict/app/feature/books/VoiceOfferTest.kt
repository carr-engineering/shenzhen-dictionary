package com.szdict.app.feature.books

import com.szdict.app.AppEnv
import com.szdict.app.AppSession
import com.szdict.app.feature.voice.VoiceModelPack
import com.szdict.app.feature.voice.VoicePackState
import com.szdict.app.platform.Clipboard
import com.szdict.app.platform.LinkOpener
import com.szdict.app.platform.NoAudioPlayer
import com.szdict.app.platform.NoSpeaker
import com.szdict.app.platform.SettingsStorage
import com.szdict.app.platform.Translator
import com.szdict.core.api.DictMode
import com.szdict.core.api.FakeDictionary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/** The question about the natural voices (MED-113). */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceOfferTest {
    private class Pack(first: VoicePackState) : VoiceModelPack {
        override val state = MutableStateFlow(first)
        var requests = 0
        var refreshes = 0
        var removals = 0
        override fun refresh() { refreshes++ }
        override fun request() { requests++; state.value = VoicePackState.Downloading(null) }
        override fun remove() { removals++; state.value = VoicePackState.Missing(SIZE) }
    }

    private class Speech(override val pack: VoiceModelPack?) : BookSpeech {
        override val voices = MutableStateFlow(emptyList<BookVoice>())
        var stops = 0
        override suspend fun speak(sentence: String, following: List<SpokenPiece>, voice: BookVoice?, languageTag: String, speed: Float, pause: Silence, onSilence: (Int) -> Unit, onRange: (SpokenRange) -> Unit) = true
        override fun stop() { stops++ }
    }

    private fun TestScope.session(pack: VoiceModelPack?): AppSession {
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
            services = mapOf(BookSpeech.KEY to Speech(pack)),
        )
        return AppSession(env, TestScope(UnconfinedTestDispatcher(testScheduler)))
    }

    private var read = 0
    private fun AppSession.tap(chinese: Boolean = true) = voiceOffers.readAloud(chinese) { read++ }

    @Test
    fun theFirstTapAsksAndTheDownloadStartsOnce() = runTest {
        val pack = Pack(VoicePackState.Missing(SIZE))
        val session = session(pack)
        session.tap()
        assertNotNull(session.voiceOffers.open)
        repeat(3) { session.voiceOffers.download() }
        assertEquals(1, pack.requests)
        // Closed while it runs: the next tap shows it again, and asks for nothing new.
        session.voiceOffers.close()
        assertNull(session.voiceOffers.open)
        pack.state.value = VoicePackState.Downloading(0.4f)
        session.tap()
        assertNotNull(session.voiceOffers.open)
        assertEquals(1, pack.requests)
        assertEquals(0, read)
        pack.state.value = VoicePackState.Present
        session.voiceOffers.listen()
        assertEquals(1, read)
        assertNull(session.notice)
        session.tap()
        assertEquals(2, read)
        assertNull(session.voiceOffers.open)
    }

    @Test
    fun whoDeclinesHearsTheSystemVoiceAndIsNotAskedAgain() = runTest {
        val session = session(Pack(VoicePackState.Missing(SIZE)))
        session.tap()
        session.voiceOffers.decline()
        assertEquals(1, read)
        assertTrue(session.settings.value.naturalVoicesDeclined)
        session.tap()
        assertEquals(2, read)
        assertNull(session.voiceOffers.open)
        // The download in Settings still works, and its progress shows here.
        session.voiceOffers.download()
        session.tap()
        assertNotNull(session.voiceOffers.open)
    }

    @Test
    fun closingTheQuestionReadsNothingAndAsksAgain() = runTest {
        val session = session(Pack(VoicePackState.Missing(null)))
        session.tap()
        session.voiceOffers.close()
        assertEquals(0, read)
        session.tap()
        assertNotNull(session.voiceOffers.open)
    }

    @Test
    fun theSystemVoiceReadsWhileTheDownloadGoesOn() = runTest {
        val pack = Pack(VoicePackState.Missing(SIZE))
        val session = session(pack)
        session.tap()
        session.voiceOffers.download()
        session.voiceOffers.readMeanwhile()
        session.tap()
        assertEquals(2, read)
        assertNull(session.voiceOffers.open)
        pack.state.value = VoicePackState.Present
        testScheduler.runCurrent()
        assertEquals("The natural voices are ready", session.notice?.key)
    }

    @Test
    fun wifiAndFailuresCanBeAnswered() = runTest {
        val pack = Pack(VoicePackState.Downloading(0.1f, waitingForWifi = true))
        val session = session(pack)
        session.voiceOffers.download()
        assertEquals(1, pack.requests)
        pack.state.value = VoicePackState.Failed()
        session.tap()
        assertNotNull(session.voiceOffers.open)
        session.voiceOffers.download()
        assertEquals(2, pack.requests)
    }

    @Test
    fun nothingIsAskedWhereTheVoicesWouldNotHelp() = runTest {
        session(null).tap()
        session(Pack(VoicePackState.Present)).tap()
        val offline = Pack(VoicePackState.Failed(retryable = false))
        session(offline).tap()
        assertEquals(1, offline.refreshes)
        val cantonese = session(Pack(VoicePackState.Missing(SIZE)))
        cantonese.updateSettings { it.withDictionaryModePreference(DictMode.CANTONESE) }
        cantonese.tap()
        assertEquals(4, read)
        assertNull(cantonese.voiceOffers.open)
        // An English book in Cantonese mode has a natural voice.
        cantonese.tap(chinese = false)
        assertNotNull(cantonese.voiceOffers.open)
    }

    @Test
    fun deletingSilencesTheVoiceFirstAndDoesNotAskAgain() = runTest {
        val pack = Pack(VoicePackState.Present)
        val session = session(pack)
        var interrupted = false
        session.interruptBook = { interrupted = true }
        session.voiceOffers.delete()
        assertTrue(interrupted)
        assertEquals(1, pack.removals)
        session.tap()
        assertEquals(1, read)
    }

    private companion object { const val SIZE = 95_000_000L }
}
