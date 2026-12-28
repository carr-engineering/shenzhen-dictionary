package com.szdict.app.feature.settings

import com.szdict.app.i18n.AppStrings
import com.szdict.core.api.UiLang
import kotlin.test.Test
import kotlin.test.assertEquals

/** What Settings says about the dictionaries stored in the browser (SET-038). */
class DictionariesTest {
    private val sizes = DictionaryDownload.entries.flatMap { it.files }.associateWith { 10_000_000L }
    private val mandarin = DictionaryDownload.MANDARIN

    private fun line(
        stored: Set<String> = emptySet(), sizes: Map<String, Long> = this.sizes, loaded: Map<String, Long> = emptyMap(),
        requested: Set<String> = emptySet(), arrived: Set<String> = emptySet(), failed: Set<String> = emptySet(), persistent: Boolean = true,
        asked: Set<DictionaryDownload> = setOf(mandarin),
    ) = dictionaryLine(AppStrings(UiLang.EN), dictionaryState(mandarin, DictionaryFiles(asked, stored, sizes, loaded, requested, arrived, failed, persistent)))

    @Test
    fun saysWhatIsStoredAndWhatIsLeft() {
        assertEquals("Not downloaded, 50 MB" to "Download", line())
        assertEquals("Partly downloaded, 40 MB left" to "Download", line(stored = setOf("mandarin.db")))
        // A shared part that came with the other dictionary is not this dictionary.
        assertEquals("Not downloaded, 40 MB" to "Download", line(stored = setOf("packs/grammar.db")))
        assertEquals("Downloaded" to null, line(stored = mandarin.files.toSet()))
    }

    @Test
    fun offlineTheSizeIsLeftOut() {
        assertEquals("Not downloaded" to "Download", line(sizes = emptyMap()))
        assertEquals("Partly downloaded" to "Download", line(stored = setOf("mandarin.db"), sizes = emptyMap()))
    }

    @Test
    fun aFileTheReleaseDoesNotHaveIsNotMissing() {
        assertEquals("Downloaded" to null, line(stored = setOf("mandarin.db"), sizes = mapOf("mandarin.db" to 1L)))
    }

    @Test
    fun progressCoversWhatIsBeingDownloaded() {
        val rest = mandarin.files.drop(1).toSet()
        assertEquals("Downloading… 12%" to null, line(stored = setOf("mandarin.db"), requested = rest, loaded = mapOf("mandarin-lm.db" to 5_000_000L)))
    }

    @Test
    fun progressDoesNotGoBackWhenAFileArrives() {
        val first = setOf("mandarin.db")
        val rest = mandarin.files.drop(1).toSet()
        assertEquals("Downloading… 20%" to null, line(requested = first + rest, arrived = first))
        assertEquals("Downloading… 20%" to null, line(stored = first, requested = rest, arrived = first))
    }

    @Test
    fun aFailureCanBeRetriedOnceNothingRuns() {
        assertEquals("The download failed" to "Retry", line(failed = setOf("mandarin.db")))
        assertEquals("Downloading… 0%" to null, line(failed = setOf("mandarin.db"), requested = setOf("mandarin-lm.db")))
    }

    @Test
    fun aSharedFileOfAnotherDownloadIsNotThisDictionarys() {
        val cantonese = setOf(DictionaryDownload.CANTONESE)
        val shared = setOf("packs/grammar.db")
        assertEquals("Not downloaded, 50 MB" to "Download", line(asked = cantonese, requested = shared, loaded = mapOf("packs/grammar.db" to 1L)))
        assertEquals("Not downloaded, 50 MB" to "Download", line(asked = cantonese, failed = shared))
        // Its own files show also when a feature asked for them.
        assertEquals("Downloading… 50%" to null, line(asked = emptySet(), loaded = mapOf("mandarin-lm.db" to 5_000_000L)))
    }

    @Test
    fun withoutStorageThereIsNoButton() {
        assertEquals("Cannot be stored in this tab. Close other tabs of this site or free some space, then reload." to null, line(persistent = false))
        assertEquals("Partly downloaded. To download the rest, close other tabs of this site or free some space, then reload." to null, line(stored = setOf("mandarin.db"), persistent = false))
        assertEquals("Downloaded" to null, line(stored = mandarin.files.toSet(), persistent = false))
    }
}
