package com.szdict.app.feature.voice

import com.szdict.core.api.VoiceLanguage
import kotlin.test.Test
import kotlin.test.assertEquals

class LanguageVoiceAssetsTest {
    @Test
    fun localeDownloadsRequireConsentAndKeepProgressWhenSwitching() {
        val requests = mutableListOf<Pair<VoiceLanguage, Boolean>>()
        val reports = mutableMapOf<VoiceLanguage, (VoicePackState) -> Unit>()
        val assets = LanguageVoiceAssets { language, download, report ->
            requests += language to download
            reports[language] = report
        }

        assets.refresh()
        reports.getValue(VoiceLanguage.MANDARIN)(VoicePackState.Missing(100))
        assertEquals(listOf(VoiceLanguage.MANDARIN to false), requests)
        assertEquals(VoicePackState.Missing(100), assets.state.value)
        assets.request()
        reports.getValue(VoiceLanguage.MANDARIN)(VoicePackState.Downloading(0.2f))

        assets.selectLanguage(VoiceLanguage.CANTONESE)
        assets.refresh()
        reports.getValue(VoiceLanguage.CANTONESE)(VoicePackState.Missing(null))
        reports.getValue(VoiceLanguage.MANDARIN)(VoicePackState.Downloading(0.6f))
        assertEquals(VoicePackState.Missing(null), assets.state.value)
        assets.request()
        reports.getValue(VoiceLanguage.CANTONESE)(VoicePackState.Downloading(0.3f))
        assertEquals(
            listOf(VoiceLanguage.MANDARIN to false, VoiceLanguage.MANDARIN to true,
                VoiceLanguage.CANTONESE to false, VoiceLanguage.CANTONESE to true),
            requests,
        )

        assets.selectLanguage(VoiceLanguage.MANDARIN)
        assets.refresh()
        assets.request()
        assertEquals(4, requests.size)
        assertEquals(VoicePackState.Downloading(0.6f), assets.state.value)
        reports.getValue(VoiceLanguage.MANDARIN)(VoicePackState.Present)
        assertEquals(VoicePackState.Present, assets.state.value)
        assets.selectLanguage(VoiceLanguage.CANTONESE)
        assertEquals(VoicePackState.Downloading(0.3f), assets.state.value)
    }

    @Test
    fun everyLanguageHasItsOwnStateAndIsAskedForOnce() {
        val requests = mutableListOf<Pair<VoiceLanguage, Boolean>>()
        val reports = mutableMapOf<VoiceLanguage, (VoicePackState) -> Unit>()
        val assets = LanguageVoiceAssets { language, download, report -> requests += language to download; reports[language] = report }
        val english = assets.pack(VoiceLanguage.ENGLISH)
        english.refresh()
        reports.getValue(VoiceLanguage.ENGLISH)(VoicePackState.Missing(null))
        english.request()
        english.request()
        reports.getValue(VoiceLanguage.ENGLISH)(VoicePackState.Downloading(0.5f))
        english.request()
        english.refresh()
        assertEquals(listOf(VoiceLanguage.ENGLISH to false, VoiceLanguage.ENGLISH to true), requests)
        assertEquals<VoicePackState>(VoicePackState.Downloading(0.5f), english.state.value)
        assertEquals<VoicePackState>(VoicePackState.Checking, assets.pack(VoiceLanguage.CANTONESE).state.value)
        // Voice shows the same download once the language is chosen there.
        assets.selectLanguage(VoiceLanguage.ENGLISH)
        assertEquals<VoicePackState>(VoicePackState.Downloading(0.5f), assets.state.value)
        assertEquals(VoicePackSource.SYSTEM, english.source)
    }
}
