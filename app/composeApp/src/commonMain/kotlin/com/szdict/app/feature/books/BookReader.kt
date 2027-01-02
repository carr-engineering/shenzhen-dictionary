package com.szdict.app.feature.books

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.SheetSentence
import com.szdict.app.chineseTag
import com.szdict.app.WordSheetRequest
import com.szdict.app.feature.books.format.Block
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.ContentsTree
import com.szdict.app.feature.books.format.BookText
import com.szdict.app.feature.books.format.Sections
import com.szdict.app.feature.books.format.StyleSpan
import com.szdict.app.feature.books.format.TextStyleKind
import com.szdict.app.feature.books.format.looksChinese
import com.szdict.app.feature.books.format.texts
import com.szdict.app.feature.books.format.withTexts
import com.szdict.app.feature.conversion.Converted
import com.szdict.app.feature.conversion.ConversionPair
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.app.feature.conversion.analyseChunked
import com.szdict.app.ui.kit.DisplayPrefs
import com.szdict.core.api.DictMode
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.SegmentationMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The chapter on screen: its blocks in the script they are shown in. [start]: where it opens. */
class ShownChapter(val index: Int, val title: String, val blocks: List<Block>, val start: BookPlace)

/** An open book (TXT-130…): the chapter, its analysed texts, the place and the player. */
class BookReader(private val session: AppSession, val library: BookLibrary, val file: String) : SpokenText {
    val book: BookRecord get() = library.find(file) ?: BookRecord(file, "")
    var content by mutableStateOf<BookContent?>(null)
        private set
    /** The file is gone or cannot be read any more. */
    var failed by mutableStateOf(false)
        private set
    var shown by mutableStateOf<ShownChapter?>(null)
        private set
    /** The script the text is shown in; null when it was never recognised. */
    override var shownScript by mutableStateOf<ScriptVariant?>(null)
        private set
    var displayTitle by mutableStateOf("")
        private set
    var displayAuthor by mutableStateOf("")
        private set
    var titles by mutableStateOf<List<String>>(emptyList())
        private set
    /** The table of contents (TXT-138), in the script on screen. */
    var contents by mutableStateOf(ContentsTree(emptyList()))
        private set
    /** The note whose number was tapped. */
    var note by mutableStateOf<List<Block>?>(null)
    /** Words with a reading and all words of the chapter, for the menu; null until counted. */
    var wordCount by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    private val passages = mutableStateMapOf<TextKey, AnalysedPassage>()
    private val analysis = Mutex()
    private val requested = HashSet<TextKey>()
    private var openJob: Job? = null
    private var sentenceCache: Pair<ShownChapter, List<SentenceRef>>? = null
    private var pair: ConversionPair? = null
    /** [titles] and [contents] are there, in the script of [pair]. */
    private var named = false
    /** Counts openings, so that an analysis of a chapter left meanwhile is dropped. */
    private var visit by mutableIntStateOf(0)
    var place = BookPlace()
        private set

    /** The page on screen, or null while there is none. */
    internal var view: PageView? = null

    /** False while the app is in the background: no page moves then, and the player keeps the place. */
    var onScreen by mutableStateOf(true)
    /** The voice went on out of sight: the page has to catch up. */
    internal var heardAway = false

    val player = BookPlayer(session, this)

    init {
        session.scope.launch {
            val loaded = library.content(file)
            if (loaded == null) { failed = true; return@launch }
            content = loaded
            library.update(file) { it.copy(opened = library.now()) }
            open(book.place)
            // For the player's card; the page does not wait for it.
            BookCovers.load(library, book)
        }
    }

    // ---- chapters ----

    fun open(place: BookPlace, keepPlaying: Boolean = false) {
        openJob?.cancel()
        openJob = session.scope.launch { openNow(place, keepPlaying) }
    }

    private suspend fun openNow(target: BookPlace, keepPlaying: Boolean) {
        val content = content ?: return
        val index = target.chapter.coerceIn(0, content.chapters.lastIndex)
        val chapter = content.chapters[index]
        val conversion = book.conversion(session.script, session.mode)
        val blocks = if (conversion == null) chapter.blocks else convert(chapter.blocks, conversion)
        val block = target.block.coerceIn(0, maxOf(0, blocks.lastIndex))
        if (conversion != pair) named = false
        val title = if (named) titles[index] else convertLines(listOf(chapter.title, book.title, book.author), conversion).let { displayTitle = it[1]; displayAuthor = it[2]; it[0] }
        pair = conversion
        shownScript = conversion?.target ?: book.source
        if (!keepPlaying) player.reset()
        session.closeWordSheetOf(this)
        visit++
        passages.clear()
        requested.clear()
        sentenceCache = null
        wordCount = null
        place = BookPlace(index, block, target.offset)
        val next = ShownChapter(index, title, blocks, place)
        // What is seen first arrives with its readings, not after them.
        var length = 0
        for (b in block until blocks.size) {
            if (length > 500) break
            blocks[b].texts.forEachIndexed { t, text -> length += text.text.length; analyse(TextKey(b, t), text) }
        }
        shown = next
        savePlace(place)
        // A long novel has thousands of titles: the page does not wait for them.
        if (!named) {
            titles = convertLines(content.chapters.map { it.title }, conversion)
            contents = ContentsTree(content.contents.zip(convertLines(content.contents.map { it.title }, conversion)) { e, name -> e.copy(title = name) })
            named = true
        }
    }

    /** The title or author was edited, or the script changed: the same place in the new form. */
    fun refresh() { if (content != null) { named = false; open(place) } }

    /** The book is divided in another way: its contents again, at the place it is at now. */
    fun reload() {
        session.scope.launch {
            content = library.content(file) ?: return@launch
            named = false
            open(book.place)
        }
    }

    /** The app's script or dictionary changed under the open book. */
    fun settingsChanged() {
        if (content == null || shown == null) return
        if (book.conversion(session.script, session.mode) != pair) refresh()
    }

    /** The dictionary changed: every text is looked up again. */
    fun dictionaryChanged() { if (shown != null) open(place) }

    override val chinese: Boolean get() = book.chinese
    override val page: Any? get() = shown

    /** Called by the player at the end of a chapter; false at the end of the book. */
    override suspend fun advance(): Boolean {
        val content = content ?: return false
        val index = shown?.index ?: return false
        if (index >= content.chapters.lastIndex) return false
        openNow(BookPlace(index + 1), keepPlaying = true)
        return true
    }

    private suspend fun convertLines(lines: List<String>, pair: ConversionPair?): List<String> {
        if (pair == null || lines.isEmpty()) return lines
        val joined = try {
            ScriptConverters.get(session.env).convert(lines.joinToString("\n") { it.replace('\n', ' ') }, pair.source, pair.target).text.split('\n')
        } catch (e: CancellationException) { throw e } catch (_: Exception) { return lines }
        return if (joined.size == lines.size) joined else lines
    }

    /** Every text is converted whole, so that words across styles stay together; the styles move with their characters. */
    private suspend fun convert(blocks: List<Block>, pair: ConversionPair): List<Block> = try {
        val converter = ScriptConverters.get(session.env)
        blocks.map { b ->
            val changed = b.texts.map { t -> if (t.isBlank) t else convertText(t, converter.convert(t.text, pair.source, pair.target)) }
            var n = 0
            b.withTexts { changed[n++] }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        session.showNotice("Unable to convert text")
        blocks
    }

    // ---- texts ----

    fun text(key: TextKey): BookText? = shown?.blocks?.getOrNull(key.block)?.texts?.getOrNull(key.text)

    fun passage(key: TextKey): AnalysedPassage? = passages[key]

    /** Asks for the readings and words of a text that comes on screen. */
    fun request(key: TextKey) {
        val text = text(key) ?: return
        if (key in passages || !requested.add(key)) return
        val at = visit
        session.scope.launch { if (at == visit) analyse(key, text, at) }
    }

    private suspend fun analyse(key: TextKey, text: BookText, at: Int = visit) {
        if (text.isBlank || key in passages) return
        val result = try {
            analysis.withLock { if (at != visit) return; session.dictionary().analyseChunked(text.text, SegmentationMode.HANZI) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        if (at == visit) passages[key] = result
    }

    /** The language model arrived (Web, ARCH-143): the texts read so far are read again with it, in place. */
    suspend fun modelArrived() {
        val at = visit
        for (key in passages.keys.toList()) {
            val text = text(key) ?: continue
            val again = try {
                analysis.withLock { if (at != visit) return; session.dictionary().analyseChunked(text.text, SegmentationMode.HANZI) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            if (at == visit) passages[key] = again
        }
    }

    /** Counts the words that show their reading (SET-030) in the whole chapter. */
    suspend fun countWords() {
        val chapter = shown ?: return
        val at = visit
        chapter.blocks.forEachIndexed { b, block -> block.texts.forEachIndexed { t, text -> analyse(TextKey(b, t), text, at) } }
        if (at != visit) return
        val shown = session.settings.value.bookPassages
        val prefs = DisplayPrefs(knowledge = DictMode.entries.map { session.desk.knowledge(it) }).with(shown)
        var all = 0
        var read = 0
        for (p in passages.values) for (s in p.segments) {
            if (!s.matched) continue
            all++
            if (prefs.showsReading(s, p.mode)) read++
        }
        wordCount = read to all
    }

    // ---- sentences ----

    /** Every sentence of the chapter, in reading order. */
    override fun sentences(): List<SentenceRef> {
        val chapter = shown ?: return emptyList()
        sentenceCache?.takeIf { it.first === chapter }?.let { return it.second }
        val out = ArrayList<SentenceRef>()
        chapter.blocks.forEachIndexed { b, block ->
            block.texts.forEachIndexed { t, text ->
                for (r in sentencesOf(text.text, looksChinese(text.text))) out += SentenceRef(TextKey(b, t), r.first, r.last + 1)
            }
        }
        sentenceCache = chapter to out
        return out
    }

    fun sentenceAt(key: TextKey, offset: Int): SentenceRef? {
        val own = sentences().filter { it.key == key }
        return own.firstOrNull { offset < it.end } ?: own.lastOrNull()
    }

    /** Where reading aloud begins when the character [offset] of [key] is the first one seen: with a whole sentence where one starts soon. */
    fun firstSentenceFrom(key: TextKey, offset: Int): Pair<SentenceRef, Int>? {
        val list = sentences()
        val i = list.indexOfFirst { it.key.block > key.block || (it.key.block == key.block && (it.key.text > key.text || (it.key.text == key.text && it.end > offset))) }
        val here = list.getOrNull(i) ?: return null
        if (here.key != key || here.start >= offset) return here to here.start
        val next = list.getOrNull(i + 1)
        return if (next != null && here.end - offset < 60) next to next.start else here to offset
    }

    // ---- taps ----

    fun tap(key: TextKey, offset: Int) {
        val text = text(key) ?: return
        text.spans.firstOrNull { it.kind == TextStyleKind.NOTE && offset in it.start until it.end }?.let { span ->
            val found = span.data?.let { content?.notes?.get(it) }
            if (found != null) {
                player.pause()
                session.scope.launch { note = pair?.let { convert(found, it) } ?: found }
                return
            }
        }
        val passage = passages[key] ?: return
        if (!passage.isCovered(offset)) return
        val at = passage.normaliseOffset(offset)
        val word = passage.segmentAt(at)?.takeIf { it.matched }?.start ?: passage.englishWordAt(at)?.start ?: at
        player.tapped(sentenceAt(key, word), word)
        session.toggleWordSheet(WordSheetRequest(
            owner = this, passage = passage, offset = at, mode = passage.mode, nested = true, restoreOnBack = true,
            onSelectionChanged = { moved -> player.moved(sentenceAt(key, moved), moved) },
            sentence = { sheetSentence(passage.text, sentenceAt(key, it)?.let { s -> s.start until s.end }) },
        ))
    }

    /** The sentence at [range] of [text], for the word sheet; not one whose text has changed meanwhile. */
    internal fun sheetSentence(text: String, range: IntRange?): SheetSentence? {
        if (range == null || range.last >= text.length) return null
        val chinese = looksChinese(text)
        return SheetSentence(text.substring(range.first, range.last + 1).replace('\n', ' '), if (chinese) session.chineseTag(shownScript?.isTraditional != true) else "en")
    }

    // ---- place ----

    fun savePlace(new: BookPlace, atEnd: Boolean = false) {
        val content = content ?: return
        if (shown?.index != new.chapter && shown != null) return
        place = new
        val chapter = content.chapters[new.chapter]
        val before = chapter.starts[new.block.coerceIn(0, chapter.starts.size - 1)] + new.offset
        val progress = if (atEnd && new.chapter == content.chapters.lastIndex) 1f else content.progress(new.chapter, before.coerceAtMost(chapter.length))
        library.update(file) { it.copy(place = new, progress = progress) }
    }

    /** The voice is at [offset] of [sentence]. On screen the page follows and saves the place itself. */
    override fun heard(sentence: SentenceRef, offset: Int, atEnd: Boolean) {
        val chapter = shown ?: return
        if (onScreen) return
        heardAway = true
        savePlace(BookPlace(chapter.index, sentence.key.block, if (sentence.key.text == 0) offset else 0), atEnd)
    }

    /** Without the numbers of notes. */
    override fun voiceText(key: TextKey): String? {
        val text = text(key) ?: return null
        val chars = text.text.toCharArray()
        for (s in text.spans) if (s.kind == TextStyleKind.NOTE) for (i in s.start until s.end) chars[i] = ' '
        return chars.concatToString()
    }

    private var spokenReadings: Pair<AnalysedPassage, SpokenReadings>? = null

    override suspend fun readings(key: TextKey): SpokenReadings? {
        val text = text(key) ?: return null
        analyse(key, text)
        val passage = passages[key] ?: return null
        spokenReadings?.takeIf { it.first === passage }?.let { return it.second }
        return SpokenReadings.of(passage).also { spokenReadings = passage to it }
    }

    override fun card(current: SentenceRef?, playing: Boolean): NowPlaying.Info {
        val list = sentences()
        val name = displayTitle
        // A short story is a book of one chapter with the same name: said once.
        val part = shown?.title?.trim()?.takeIf { it.isNotEmpty() && it != name.trim() && Sections.numberOf(it) == null }
        return NowPlaying.Info(
            book = name,
            title = part ?: name,
            subtitle = listOf(if (part == null) "" else name, displayAuthor).filter { it.isNotBlank() }.joinToString(" · "),
            cover = BookCovers.cached(BookCovers.key(book)),
            color = book.color,
            playing = playing,
            progress = if (list.isEmpty()) 0f else list.indexOf(current).coerceAtLeast(0).toFloat() / list.size,
        )
    }

    fun close() {
        openJob?.cancel()
        player.stop()
        session.closeWordSheetOf(this)
        library.save()
        if (session.interruptBook != null) session.interruptBook = null
        if (instance === this) instance = null
    }

    companion object {
        private var instance: BookReader? = null

        /** The open book; another one closes it. */
        fun of(session: AppSession, file: String): BookReader {
            instance?.takeIf { it.file == file && it.session === session }?.let { return it }
            instance?.close()
            return BookReader(session, BookLibrary.of(session), file).also { instance = it }
        }

        fun closeOpen() { instance?.close() }

        /** The reader of [file] when that book is open. */
        fun openOne(file: String): BookReader? = instance?.takeIf { it.file == file }
    }
}

/** [text] in its [converted] form. */
internal fun convertText(text: BookText, converted: Converted): BookText {
    // Segments can be longer than a character: inside one of the same length every character keeps its place.
    fun at(offset: Int, end: Boolean): Int {
        val range = converted.targetRangeOf(offset) ?: return if (end) converted.text.lastIndex else 0
        val source = converted.sourceRangeOf(range.first) ?: return range.first
        return if (range.last - range.first == source.last - source.first) range.first + offset - source.first else if (end) range.last else range.first
    }
    return BookText(converted.text, text.spans.mapNotNull { span ->
        val start = at(span.start, false).coerceIn(0, converted.text.length)
        val end = (at(span.end - 1, true) + 1).coerceIn(start, converted.text.length)
        if (start < end) span.copy(start = start, end = end) else null
    })
}
