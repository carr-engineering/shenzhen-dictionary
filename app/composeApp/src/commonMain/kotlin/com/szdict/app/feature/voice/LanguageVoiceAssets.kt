package com.szdict.app.feature.voice

import com.szdict.core.api.VoiceLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tracks each locale for the app session, independently of the selected language or visible screen. */
internal class LanguageVoiceAssets(
    private val update: (language: VoiceLanguage, download: Boolean, report: (VoicePackState) -> Unit) -> Unit,
) : LanguageVoiceModelPack {
    private val states = mutableMapOf<VoiceLanguage, VoicePackState>()
    private val pending = mutableSetOf<VoiceLanguage>()
    private val current = MutableStateFlow<VoicePackState>(VoicePackState.Checking)
    override val state = current.asStateFlow()

    var language = VoiceLanguage.MANDARIN
        private set

    override fun selectLanguage(language: VoiceLanguage) {
        this.language = language
        current.value = states[language] ?: VoicePackState.Checking
    }

    override fun refresh() = updateSelected(download = false)

    override fun request() = updateSelected(download = true)

    private fun updateSelected(download: Boolean) {
        val selected = language
        if (download && current.value !is VoicePackState.Missing && current.value !is VoicePackState.Failed) return
        if (!pending.add(selected)) return
        record(selected, VoicePackState.Checking)
        update(selected, download) { state ->
            if (state !is VoicePackState.Downloading) pending.remove(selected)
            record(selected, state)
        }
    }

    private fun record(language: VoiceLanguage, state: VoicePackState) {
        states[language] = state
        if (this.language == language) current.value = state
    }
}
