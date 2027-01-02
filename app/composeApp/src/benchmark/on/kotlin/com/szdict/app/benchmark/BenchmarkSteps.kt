package com.szdict.app.benchmark

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.szdict.app.AppSession
import com.szdict.app.Destination
import com.szdict.app.DetailRoute
import com.szdict.app.WordsPage
import com.szdict.app.feature.books.BookLibrary
import com.szdict.app.feature.books.BookPlace
import com.szdict.app.feature.books.BookReader
import com.szdict.app.feature.books.BookSamples
import com.szdict.app.feature.handwriting.HandwritingState
import com.szdict.app.feature.hsk.HskSection
import com.szdict.app.feature.hsk.HskStates
import com.szdict.app.feature.ocr.ImageInput
import com.szdict.app.feature.ocr.ImageOrigin
import com.szdict.app.feature.ocr.ImageRef
import com.szdict.app.feature.ocr.OcrStateHolder
import com.szdict.app.feature.reading.ReadingStateHolder
import com.szdict.app.feature.search.SearchStateHolder
import com.szdict.app.feature.voice.VoiceStateHolder
import com.szdict.core.api.DictMode
import com.szdict.core.api.InputMethod
import com.szdict.core.api.Script
import com.szdict.core.api.ThemeMode
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Every screen and what is done on it, always in this order and from the same settings. The names are
 * what the saved results are compared by: keep them when a step's code changes.
 */
internal class BenchmarkSteps(private val session: AppSession, private val run: BenchmarkRun) {
    private fun ready(name: String) = Probes.ready[name]?.second == true
    private suspend fun act(name: String, index: Int = 0) { Probes.actions.getValue(name)(index) }

    suspend fun all() {
        while (!session.settingsLoaded) delay(5)
        val kept = session.settings.value
        try {
            session.updateSettings {
                it.copy(dictionaryMode = DictMode.MANDARIN, scriptMandarin = Script.SIMPLIFIED, themeMode = ThemeMode.LIGHT,
                    showPronunciation = true, toneColors = true, showBoundaries = true, inputMethod = InputMethod.KEYBOARD, voiceAutoStart = false)
            }
            for (part in listOf(::search, ::reading, ::word, ::hsk, ::books, ::voice, ::photo, ::settings)) try {
                part()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                println("SZBENCH|error|${part.name}: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()}")
            }
        } finally {
            session.clearRoutes()
            session.updateSettings { kept }
            session.flushNow()
        }
    }

    private suspend fun search() {
        val holder = SearchStateHolder.of(session)
        session.selectDestination(Destination.SEARCH)
        holder.clear()
        run.step("search: start page", { holder.wordOfDay != null && holder.popular.isNotEmpty() }) {}
        println("SZBENCH|started")
        fun found(query: String) = { holder.displayed?.result?.query == query && !holder.searching && holder.displayed?.result?.combinationsPending != true }
        run.step("search: pinyin", found("xuexi")) { holder.paste("xuexi") }
        run.scroll("search: scroll results", "search")
        run.step("search: characters", found("中国人")) { holder.paste("中国人") }
        run.step("search: English", found("to study")) { holder.paste("to study") }
        run.step("search: letters of words", found("wmqcf")) { holder.paste("wmqcf") }
        run.step("search: clear") { holder.clear() }
        run.step("handwriting: open", { session.handwritingVisible }) { session.handwritingSink = holder.handwritingSink; session.handwritingVisible = true }
        val ink = HandwritingState.of(session)
        run.step("handwriting: recognise", { ink.candidates.isNotEmpty() && !ink.busy }) {
            ink.setArea(300f, 300f)
            fun line(x0: Float, y0: Float, x1: Float, y1: Float, t: Long) {
                ink.beginStroke(x0, y0, t)
                for (i in 1..12) ink.extendStroke(x0 + (x1 - x0) * i / 12, y0 + (y1 - y0) * i / 12, t + i * 12)
                ink.endStroke()
            }
            line(50f, 140f, 250f, 135f, 0)
            line(150f, 40f, 148f, 260f, 400)
        }
        run.step("handwriting: close") { session.handwritingVisible = false }
        holder.clear()
    }

    private suspend fun idOf(word: String): Int =
        session.dictionary().search(word, session.script).let { r -> r.chinese.sections.flatMap { s -> s.groups.flatMap { it.cards } + s.cards }.first { it.simplified == word }.id }

    private suspend fun word() {
        val study = idOf("学习")
        val long = idOf("行")
        run.step("word: open", { ready("entry") }) { session.openEntry(study) }
        run.scroll("word: scroll", "entry", 40)
        run.step("word: strokes tab", { ready("entry") }) { act("entry.tab", 1) }
        run.step("word: words tab", { ready("entry") }) { act("entry.tab", 2) }
        run.step("word: open one with many meanings", { ready("entry") }) { session.openEntry(long, nested = true) }
        run.step("word: back") { session.popRoute(session.routes.last().key) }
        run.step("word: close") { session.clearRoutes() }
        run.step("word: English page", { ready("english") }) { session.openEnglish("study") }
        session.clearRoutes()
    }

    private suspend fun hsk() {
        val state = HskStates.of(session)
        fun loaded(s: HskSection) = { state.slot(s).model != null && !state.slot(s).loading }
        run.step("HSK: words", loaded(HskSection.WORDS)) { state.section = HskSection.WORDS; session.openHsk() }
        run.step("HSK: characters", loaded(HskSection.CHARACTERS)) { state.section = HskSection.CHARACTERS }
        run.step("HSK: grammar", loaded(HskSection.GRAMMAR)) { state.section = HskSection.GRAMMAR }
        state.section = HskSection.WORDS
        Probes.scrolls["hsk"] = state.slot(HskSection.WORDS).grid
        run.scroll("HSK: scroll words", "hsk")
        val lesson = session.dictionary().grammarPoints().first { it.lessons.isNotEmpty() }.lessons.first()
        run.step("HSK: grammar lesson", { ready("lesson") }) { session.openLesson(lesson.id, "lesson") }
        session.clearRoutes()
    }

    private suspend fun reading() {
        val holder = ReadingStateHolder.of(session)
        run.step("reading: open", { BookLibrary.of(session).loaded }) { session.selectDestination(Destination.READING) }
        fun read(text: String) = { holder.conversion.passage?.text == text && !holder.conversion.busy }
        for ((name, text) in listOf("300" to BenchmarkText.passage(300), "2,000" to BenchmarkText.passage(2000), "2,000 unbroken" to BenchmarkText.passage(2000).replace("\n", ""), "10,000" to BenchmarkText.passage(10_000))) {
            run.step("reading: paste $name characters", read(text)) { holder.replaceDraft(text) }
            if (name == "300") continue
            run.scroll("reading: scroll $name characters", "reading")
            run.step("reading: tap a word in $name characters", { ready("wordsheet") }) { holder.onPassageTap(text.indexOf("公园")) }
            run.step("reading: close the word in $name characters") { session.closeWordSheet() }
            val typed = text + "好"
            run.step("reading: type into $name characters", read(typed)) { holder.onDraftChange(TextFieldValue(typed, TextRange(typed.length))) }
            run.step("reading: hide pinyin in $name characters") { session.updateSettings { it.copy(showPronunciation = false) } }
            run.step("reading: show pinyin in $name characters") { session.updateSettings { it.copy(showPronunciation = true) } }
        }
        run.step("reading: convert to Traditional", { holder.conversion.converted != null && !holder.conversion.busy }) { holder.conversion.toggle() }
        run.step("reading: clear") { holder.clear() }
    }

    private suspend fun books() {
        val library = BookLibrary.of(session)
        run.step("books: library", { library.loaded }) { session.openLibrary() }
        val file = BookSamples.all.first { it.file !in library.removedSamples.map { r -> r.file } }.file
        val reader = BookReader.of(session, file)
        run.step("books: open", { reader.shown != null }) { session.openBook(file) }
        run.scroll("books: scroll", "book")
        run.step("books: another chapter", { reader.shown != null }) { reader.open(BookPlace((reader.content?.chapters?.lastIndex ?: 0).coerceAtMost(1), 0, 0)) }
        run.step("books: words to study", { ready("bookwords") }) { session.openBookWords(file, null) }
        run.step("books: word list", { ready("bookwords") }) { session.pushBookWords(file, WordsPage.LIST) }
        run.step("books: export page") { session.pushBookWords(file, WordsPage.EXPORT) }
        run.step("books: close") { session.clearRoutes() }
    }

    private suspend fun voice() {
        val holder = VoiceStateHolder.of(session)
        run.step("voice: open") { session.selectDestination(Destination.VOICE) }
        run.step("voice: a minute of speech", { !holder.showStop && holder.live == null && holder.utterances.size == BenchmarkVoice.LINES && holder.utterances.all { it.settled } }) { holder.startListening() }
        run.step("voice: tap a word", { ready("wordsheet") }) { holder.onTap(holder.utterances.last().id, 0) }
        session.closeWordSheet()
        holder.clear()
    }

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun photo() {
        val holder = OcrStateHolder.of(session)
        run.step("photo: open") { session.selectDestination(Destination.OCR) }
        run.step("photo: read the text", { holder.lines.isNotEmpty() && !holder.recognising && !holder.busy }) {
            holder.submit(ImageInput(ImageOrigin.PICK, ImageRef.Encoded(Base64.decode(BenchmarkText.PHOTO))))
        }
        run.step("photo: tap a character", { ready("wordsheet") }) { holder.tapText(0, 0) }
        session.closeWordSheet()
        holder.backToInput()
    }

    private suspend fun settings() {
        session.selectDestination(Destination.SEARCH)
        run.step("settings: open") { session.openSettings() }
        run.scroll("settings: scroll", "settings", 60)
        run.step("settings: dark theme") { session.updateSettings { it.copy(themeMode = ThemeMode.DARK) } }
        run.step("settings: Traditional characters") { session.updateSettings { it.copy(scriptMandarin = Script.TRADITIONAL) } }
        run.step("settings: Cantonese") { session.updateSettings { it.copy(dictionaryMode = DictMode.CANTONESE) } }
        run.step("settings: attribution", { session.routes.last() is DetailRoute.Attribution }) { session.openAttribution() }
        run.step("settings: privacy policy", { session.routes.last() is DetailRoute.Privacy }) { session.openPrivacy() }
        session.clearRoutes()
    }
}
