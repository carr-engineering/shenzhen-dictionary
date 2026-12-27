package com.szdict.app.feature.voice

import com.szdict.core.api.VoiceLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tracks each locale for the app session, independently of the selected language or visible screen. */
internal class LanguageVoiceAssets(
    private val update: (language: VoiceLanguage, download: Boolean, report: (VoicePackState) -> Unit) -> Unit,
) : LanguageVoiceModelPack {
    private val states = VoiceLanguage.entries.associateWith { MutableStateFlow<VoicePackState>(VoicePackState.Checking) }
    private val pending = mutableSetOf<VoiceLanguage>()
    private val current = MutableStateFlow<VoicePackState>(VoicePackState.Checking)
    override val state = current.asStateFlow()
    override val source get() = VoicePackSource.SYSTEM

    var language = VoiceLanguage.MANDARIN
        private set

    override fun selectLanguage(language: VoiceLanguage) {
        this.language = language
        current.value = states.getValue(language).value
    }

    override fun refresh() = update(language, download = false)

    override fun request() = update(language, download = true)

    override fun pack(language: VoiceLanguage): VoiceModelPack = object : VoiceModelPack {
        override val state: StateFlow<VoicePackState> = states.getValue(language)
        override val source get() = VoicePackSource.SYSTEM
        override fun refresh() = update(language, download = false)
        override fun request() = update(language, download = true)
    }

    private fun update(selected: VoiceLanguage, download: Boolean) {
        val before = states.getValue(selected).value
        if (download && before !is VoicePackState.Missing && before !is VoicePackState.Failed) return
        if (!pending.add(selected)) return
        record(selected, VoicePackState.Checking)
        update(selected, download) { state ->
            if (state !is VoicePackState.Downloading) pending.remove(selected)
            record(selected, state)
        }
    }

    private fun record(language: VoiceLanguage, state: VoicePackState) {
        states.getValue(language).value = state
        if (this.language == language) current.value = state
    }
}
