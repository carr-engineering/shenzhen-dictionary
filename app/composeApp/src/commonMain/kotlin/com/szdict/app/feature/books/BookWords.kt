package com.szdict.app.feature.books

import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.NumberReader
import com.szdict.app.feature.books.format.NumberWriter
import com.szdict.app.feature.books.format.isHan
import com.szdict.app.feature.books.format.texts
import com.szdict.app.feature.conversion.analyseChunked
import com.szdict.core.api.Dictionary
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.WordForms
import com.szdict.core.api.WordSplitter
import kotlinx.coroutines.delay
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** How often each of a growing list of things occurs, by number, and in which order they first came. */
internal class Tally {
    private var counts = IntArray(256)
    private var order = IntArray(256)
    var size = 0
        private set

    fun add(id: Int, times: Int = 1) {
        if (id >= counts.size) counts = counts.copyOf(maxOf(id + 1, counts.size * 2))
        if (counts[id] == 0) {
            if (size == order.size) order = order.copyOf(size * 2)
            order[size++] = id
        }
        counts[id] += times
    }

    fun clear() {
        for (i in 0 until size) counts[order[i]] = 0
        size = 0
    }

    /** Number, count, number, count… */
    fun pairs(): IntArray = IntArray(size * 2) { i -> if (i % 2 == 0) order[i / 2] else counts[order[i / 2]] }
}

internal inline fun IntArray.eachPair(action: (id: Int, times: Int) -> Unit) {
    for (i in indices step 2) action(this[i], this[i + 1])
}

/** What a part of a book holds, as pairs of a number of [BookWords] and how often it is used: words in order of appearance, characters in any. */
internal class PartWords(val words: IntArray, val characters: IntArray, val sentences: Int)

/**
 * The words of a whole book (TXT-145). Every word and character is there once and the chapters point at them by number:
 * a novel of 1,400 chapters has some 50,000 different words but two million places where a chapter uses one.
 */
internal class BookWords(val titles: List<String>) {
    val words = ArrayList<String>()
    /** By word: the entries its sentences chose where the spelling has several words (TXT-149), so 还 may be there twice; otherwise empty. Not kept in the file. */
    val chosen = ArrayList<List<Int>>()
    val characters = ArrayList<String>()
    /** By word, as far as they were looked up: what the dictionary knows of it; null for nothing. */
    val forms = ArrayList<WordForms?>()
    /** By word: the first one that stands for the same entries, such as 裡 for 裏. */
    private val same = ArrayList<Int>()
    /** By character: 1–6, 7–9 as 7, and 8 outside HSK. */
    val levels = ArrayList<Int>()
    val parts = arrayOfNulls<PartWords>(titles.size)
    private val firstOf = HashMap<List<Int>, Int>()
    /** For [numbers]: where a word is in the list being made, + 1. */
    private var places = IntArray(0)

    fun addForms(form: WordForms?) {
        val word = forms.size
        forms += form
        same += if (form == null) word else firstOf.getOrPut(form.entryIds) { word }
    }

    fun numbers(part: PartWords): StudyNumbers {
        if (places.size < words.size) places = IntArray(words.size + words.size / 2)
        val out = ArrayList<StudyWord>(part.words.size / 2)
        part.words.eachPair { id, n ->
            val at = places[same[id]] - 1
            if (at >= 0) out[at] = out[at].let { it.copy(count = it.count + n) }
            else { out += StudyWord(words[id], n, forms[id]?.hskLevel ?: 8, forms[id]?.entryIds.orEmpty(), out.size, forms[id]?.wordLevel); places[same[id]] = out.size }
        }
        part.words.eachPair { id, _ -> places[same[id]] = 0 }
        // Words used equally often keep their order in the text.
        out.sortByDescending { it.count }
        val characters = ArrayList<Pair<Int, Int>>(part.characters.size / 2)
        part.characters.eachPair { id, n -> characters += levels[id] to n }
        return StudyNumbers(out, characters, part.sentences)
    }

    /** What is known of the whole book and of each chapter, for another state of knowledge: a novel of 1,400 chapters in a moment. */
    fun weigh(judge: Judge): Pair<WordCounts, List<WordCounts>> {
        val states = Array(words.size) { id -> if (same[id] == id) judge(StudyWord(words[id], 1, 8, forms[id]?.entryIds.orEmpty(), own = forms[id]?.wordLevel)) else WordState.NEW }
        val uses = IntArray(words.size)
        fun of(part: PartWords): WordCounts {
            val out = IntArray(WordState.entries.size * STUDY_USES.size)
            var all = 0L
            var known = 0L
            part.words.eachPair { id, n -> uses[same[id]] += n; all += n; if (states[same[id]] == WordState.KNOWN) known += n }
            part.words.eachPair { id, _ ->
                val n = uses[same[id]]
                uses[same[id]] = 0
                if (n > 0) for (i in STUDY_USES.indices) if (n >= STUDY_USES[i]) out[states[same[id]].ordinal * STUDY_USES.size + i]++
            }
            return WordCounts(out, if (all == 0L) 0 else kotlin.math.round(100.0 * known / all).toInt())
        }
        return of(whole()) to parts.map { of(it ?: PartWords(IntArray(0), IntArray(0), 0)) }
    }

    /** All chapters that are counted, in the order of the book. */
    fun whole(): PartWords {
        val words = Tally()
        val characters = Tally()
        var sentences = 0
        for (p in parts) if (p != null) {
            p.words.eachPair(words::add)
            p.characters.eachPair(characters::add)
            sentences += p.sentences
        }
        return PartWords(words.pairs(), characters.pairs(), sentences)
    }

    /** Binary, for a long novel is millions of numbers: about three bytes for each word of a chapter. [stamp] names everything the counts depend on. */
    fun write(stamp: String): ByteArray {
        val out = NumberWriter()
        out.text(MAGIC)
        out.text(stamp)
        out.number(words.size)
        for ((i, w) in words.withIndex()) {
            out.text(w)
            val form = forms[i]
            // The number of entries, then the level and that of the word itself (0 for none), and the entries.
            out.number(form?.entryIds?.size ?: 0)
            if (form != null) { out.number(form.hskLevel ?: 0); out.number(form.wordLevel ?: 0); form.entryIds.forEach(out::number) }
        }
        out.number(characters.size)
        for ((i, c) in characters.withIndex()) { out.text(c); out.number(levels[i]) }
        out.number(titles.size)
        for ((i, title) in titles.withIndex()) {
            val part = parts[i] ?: PartWords(IntArray(0), IntArray(0), 0)
            out.text(title)
            out.number(part.sentences)
            out.number(part.words.size)
            part.words.forEach(out::number)
            out.number(part.characters.size)
            part.characters.forEach(out::number)
        }
        return out.bytes()
    }

    companion object {
        private const val MAGIC = "SZ words 4"

        /** What [write] wrote for the same [stamp]; null for anything else, and the book is counted again. */
        fun read(bytes: ByteArray, stamp: String): BookWords? = runCatching {
            val from = NumberReader(bytes)
            if (from.text() != MAGIC || from.text() != stamp) return null
            val words = List(from.number()) {
                val word = from.text()
                val entries = from.number()
                word to if (entries == 0) null else Pair(from.number(), from.number()).let { (level, own) -> WordForms(List(entries) { from.number() }, level.takeIf { it > 0 }, own.takeIf { it > 0 }) }
            }
            val characters = List(from.number()) { from.text() to from.number() }
            val parts = List(from.number()) {
                val title = from.text()
                val sentences = from.number()
                title to PartWords(IntArray(from.number()) { from.number() }, IntArray(from.number()) { from.number() }, sentences)
            }
            check(from.atEnd && parts.isNotEmpty())
            BookWords(parts.map { it.first }).also { book ->
                for ((word, form) in words) { book.words += word; book.addForms(form) }
                for ((c, level) in characters) { book.characters += c; book.levels += level }
                parts.forEachIndexed { i, (_, part) -> book.parts[i] = part }
            }
        }.getOrNull()
    }
}

/** What there is to show after a while of counting. */
internal class Counted(
    /** The chapters counted so far together; the whole book in the end. */
    val whole: StudyNumbers,
    val all: WordCounts,
    /** Newly counted chapters: what is known of each. */
    val chapters: Map<Int, WordCounts>,
    /** The chapter that was asked for, once it is counted. */
    val wanted: Pair<Int, StudyNumbers>?,
    val done: Int,
    /** Part of the text that is counted, 0..1. */
    val progress: Float,
    val finished: Boolean,
)

/**
 * Counts the words of [content] a chapter at a time (TXT-145), the one that is [wanted] first. [advance] is called over
 * and over and comes back with something new to show about twice a second.
 */
internal class BookCounter(
    private val content: BookContent, private val dictionary: Dictionary, private val written: Script?,
    private val between: Duration = 500.milliseconds,
    /** Whether the sentences decide between words of one spelling, where the dictionary can tell. */
    private val choose: Boolean = true,
) {
    val book = BookWords(content.chapters.map { it.title.replace('\n', ' ') })

    /** The chapter to count next and to give the numbers of. */
    @Volatile var wanted: Int? = null
    private var given: Int? = null
    /** What the user knows. */
    @Volatile var judge: Judge = { WordState.NEW }

    private val wordIds = HashMap<String, Int>()
    private val chosenIds = HashMap<Pair<String, List<Int>>, Int>()
    /** By code unit: number of the character + 1. The ones beyond the first 65,536 are looked up by name. */
    private val characterIds = IntArray(1 shl 16)
    private val rareIds = HashMap<String, Int>()
    private val wholeWords = Tally()
    private val wholeCharacters = Tally()
    private val partWords = Tally()
    private val partCharacters = Tally()
    private var sentences = 0
    private var wholeSentences = 0
    private var splitter: WordSplitter? = null
    private var opened = false

    private var part = -1
    private var texts: Iterator<String> = emptyList<String>().iterator()
    private var length = 0L
    private var done = 0
    private val fresh = ArrayList<Int>()
    private var cost = Duration.ZERO

    /** Counts on for a while. */
    suspend fun advance(): Counted {
        if (!opened) { splitter = dictionary.wordSplitter(choose); opened = true }
        val started = TimeSource.Monotonic.markNow()
        var breath = started
        // The first chapter is shown at once. What is shown of a long book takes long to put together: that is done less often.
        val until = maxOf(between, cost * 4)
        while (part >= 0 || done < book.parts.size) {
            if (part < 0) begin()
            while (texts.hasNext()) {
                count(texts.next())
                if (breath.elapsedNow() > BREATH) {
                    // Others get their turn: a browser counts on the thread that draws.
                    delay(1)
                    breath = TimeSource.Monotonic.markNow()
                    if (started.elapsedNow() > until || waiting()) return result()
                }
            }
            end()
            if (done == 1 || waiting()) return result()
        }
        return result()
    }

    private fun waiting() = wanted.let { it != null && it != given && book.parts.getOrNull(it) != null }

    private fun begin() {
        part = wanted?.takeIf { it in book.parts.indices && book.parts[it] == null } ?: book.parts.indexOfFirst { it == null }
        texts = content.chapters[part].blocks.asSequence().flatMap { it.texts }.map { it.text }.iterator()
    }

    private fun end() {
        book.parts[part] = PartWords(partWords.pairs(), partCharacters.pairs(), sentences)
        partWords.clear()
        partCharacters.clear()
        sentences = 0
        fresh += part
        part = -1
        done++
    }

    private suspend fun count(text: String) {
        length += text.length
        if (text.isBlank()) return
        val splitter = splitter
        if (splitter != null) splitter.split(text) { start, end, matched, entries -> word(text, start, end, matched, entries) }
        else for (s in dictionary.analyseChunked(text, SegmentationMode.HANZI).segments) word(text, s.start, s.end, s.matched, emptyList())
        characters(text)
    }

    private fun word(text: String, start: Int, end: Int, matched: Boolean, entries: List<Int>) {
        val word = text.substring(start, end)
        if (!matched && word.none(::isHan)) return
        val id = if (entries.isEmpty()) wordIds.getOrPut(word) { book.words += word; book.chosen += entries; book.words.lastIndex }
        else chosenIds.getOrPut(word to entries) { book.words += word; book.chosen += entries; book.words.lastIndex }
        partWords.add(id)
        wholeWords.add(id)
    }

    private fun characters(text: String) {
        var i = 0
        var inSentence = false
        while (i < text.length) {
            val c = text[i]
            if (isHan(c)) {
                val id = if (c.isHighSurrogate() && i + 1 < text.length) text.substring(i, ++i + 1).let { rare -> rareIds.getOrPut(rare) { character(rare) } }
                else (characterIds[c.code] - 1).let { known -> if (known >= 0) known else character(c.toString()).also { characterIds[c.code] = it + 1 } }
                partCharacters.add(id)
                wholeCharacters.add(id)
                inSentence = true
            } else if (inSentence && c in SENTENCE_ENDS) {
                sentence()
                inSentence = false
            }
            i++
        }
        if (inSentence) sentence()
    }

    private fun character(text: String): Int { book.characters += text; return book.characters.lastIndex }

    private fun sentence() { sentences++; wholeSentences++ }

    private suspend fun result(): Counted {
        val started = TimeSource.Monotonic.markNow()
        val finished = part < 0 && done == book.parts.size
        while (book.forms.size < book.words.size) {
            val next = book.forms.size until minOf(book.words.size, book.forms.size + LOOKED_UP)
            val (usual, chosen) = next.partition { book.chosen[it].isEmpty() }
            val forms = dictionary.wordForms(usual.map(book.words::get), written, oneReading = splitter?.chooses == true)
            val own = if (chosen.isEmpty()) emptyMap() else dictionary.chosenForms(chosen.map(book.chosen::get))
            for (i in next) book.addForms(if (book.chosen[i].isEmpty()) forms[book.words[i]] else own[book.chosen[i]])
        }
        if (book.levels.size < book.characters.size) {
            val next = book.characters.subList(book.levels.size, book.characters.size).toList()
            val levels = dictionary.characterLevels(next)
            for (c in next) book.levels += levels[c] ?: 8
        }
        // Chapters may have been counted in another order than that of the book.
        val whole = book.numbers(if (finished) book.whole() else PartWords(wholeWords.pairs(), wholeCharacters.pairs(), wholeSentences))
        val chapters = fresh.associateWith { book.numbers(book.parts[it]!!).counts(judge) }
        fresh.clear()
        val asked = wanted
        val numbers = asked?.let { book.parts.getOrNull(it) }?.takeIf { asked != given }?.let { asked to book.numbers(it) }
        if (numbers != null) given = asked
        cost = started.elapsedNow()
        return Counted(whole, whole.counts(judge), chapters, numbers, done, if (finished || content.length == 0) 1f else (length.toFloat() / content.length).coerceIn(0f, 1f), finished)
    }

    private companion object {
        val BREATH = 24.milliseconds
        const val LOOKED_UP = 1000
        const val SENTENCE_ENDS = "。！？!?…\n"
    }
}
