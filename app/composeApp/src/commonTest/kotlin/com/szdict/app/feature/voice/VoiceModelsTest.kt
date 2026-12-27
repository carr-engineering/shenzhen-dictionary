package com.szdict.app.feature.voice

import com.szdict.app.i18n.AppStrings
import com.szdict.core.api.UiLang
import kotlin.test.Test
import kotlin.test.assertEquals

/** What Settings says about a voice model, and what can be done with it (SET-036). */
class VoiceModelsTest {
    private val strings = AppStrings(UiLang.EN)

    private fun line(state: VoicePackState, source: VoicePackSource = VoicePackSource.DOWNLOAD) =
        voiceModelLine(strings, state, source).let { it.status to it.action }

    @Test
    fun onlyADownloadOfTheAppCanBeDeleted() {
        assertEquals("Downloaded" to VoiceModelLine.Action.DELETE, line(VoicePackState.Present))
        assertEquals("Included in the app" to null, line(VoicePackState.Present, VoicePackSource.APP))
        assertEquals("Downloaded, managed by the system" to null, line(VoicePackState.Present, VoicePackSource.SYSTEM))
    }

    @Test
    fun aRunningDownloadHasNoButtonToStartAnother() {
        assertEquals("Downloading… 45%" to null, line(VoicePackState.Downloading(0.45f)))
        assertEquals("Downloading…" to null, line(VoicePackState.Downloading(null)))
        assertEquals("Waiting for Wi-Fi" to VoiceModelLine.Action.DOWNLOAD_NOW, line(VoicePackState.Downloading(0.1f, waitingForWifi = true)))
    }

    @Test
    fun whatIsMissingSaysHowLargeItIs() {
        assertEquals("Not downloaded, ${formatSize(95_000_000)}" to VoiceModelLine.Action.DOWNLOAD, line(VoicePackState.Missing(95_000_000)))
        assertEquals("Not downloaded" to VoiceModelLine.Action.DOWNLOAD, line(VoicePackState.Missing(null)))
        assertEquals("The download failed" to VoiceModelLine.Action.RETRY, line(VoicePackState.Failed()))
        assertEquals("Not available on this device" to null, line(VoicePackState.Failed(retryable = false)))
    }
}
