package com.szdict.app.feature.books

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.texts
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.app.feature.conversion.analyseChunked
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.PassageSegment
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.Settings
import com.szdict.core.api.WordForms
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What was counted in a chapter: how often each word and character occurs, in order of appearance, and its sentences. */
class TextCount(words: Map<String, Int> = emptyMap(), characters: Map<String, Int> = emptyMap(), sentences: Int = 0) {
    val words = LinkedHashMap(words)
    val characters = LinkedHashMap(characters)
    var sentences = sentences
        private set

    /** Adds [text], cut into words by [segments]. */
    fun add(text: String, segments: List<PassageSegment>) {
        for (s in segments) {
            val word = text.substring(s.start, s.end)
            if (!s.matched && word.none(::isHanChar)) continue
            words[word] = (words[word] ?: 0) + 1
        }
        var i = 0
        var inSentence = false
        while (i < text.length) {
            val length = if (text[i].isHighSurrogate() && i + 1 < text.length) 2 else 1
            if (isHanChar(text[i])) {
                val c = text.substring(i, i + length)
                characters[c] = (characters[c] ?: 0) + 1
                inSentence = true
            } else if (text[i] in "。！？!?…\n") {
                if (inSentence) sentences++
                inSentence = false
            }
            i += length
        }
        if (inSentence) sentences++
    }

    operator fun plusAssign(other: TextCount) {
        for ((w, n) in other.words) words[w] = (words[w] ?: 0) + n
        for ((c, n) in other.characters) characters[c] = (characters[c] ?: 0) + n
        sentences += other.sentences
    }
}

private fun isHanChar(c: Char) = c in '㐀'..'䶿' || c in '一'..'鿿' || c in '豈'..'\uFAFF' || c.isHighSurrogate()

/** A word of a book: how often it is used, its level (8 outside HSK), and the entries it may stand for. */
data class StudyWord(val text: String, val count: Int, val level: Int, val entryIds: List<Int>)

/** The numbers of a chapter or of the whole book (TXT-141). Levels 1–6, 7–9 and outside HSK. */
class StudyNumbers(val words: List<StudyWord>, characters: Map<String, Int>, characterLevels: Map<String, Int>, val sentences: Int) {
    val wordTotal = words.sumOf { it.count }
    val characterTotal = characters.values.sum()
    val wordsOnce = words.count { it.count == 1 }
    val wordsRepeated = words.size - wordsOnce
    val characterKinds = characters.size
    val charactersOnce = characters.values.count { it == 1 }
    val charactersRepeated = characterKinds - charactersOnce

    private val wordLevels = tally(words.map { it.level to it.count })
    private val characterTally = tally(characters.map { (c, n) -> (characterLevels[c] ?: 8) to n })

    /** Different words, or characters, of each level; [all] or without the ones used once. */
    fun levels(ofCharacters: Boolean, all: Boolean): List<Int> = (if (ofCharacters) characterTally else wordLevels)[if (all) 0 else 1]

    /** Percent of the running text that words up to [level] make up. */
    fun known(level: Int): Int = if (wordTotal == 0) 0 else (100L * words.sumOf { if (it.level <= level) it.count else 0 } / wordTotal.toDouble()).let { kotlin.math.round(it).toInt() }

    /** Words above [level] used at least [uses] times, the most used first. */
    fun above(level: Int, uses: Int): List<StudyWord> = words.filter { it.level > level && it.count >= uses }

    private fun tally(all: List<Pair<Int, Int>>): List<List<Int>> = listOf(1, 2).map { least ->
        IntArray(8).also { out -> for ((level, n) in all) if (n >= least) out[level.coerceIn(1, 8) - 1]++ }.toList()
    }
}

/** Joins the spellings that stand for the same entries, and sorts by use; words used equally often keep their order in the text. */
internal fun studyWords(words: Map<String, Int>, forms: Map<String, WordForms>): List<StudyWord> {
    val out = LinkedHashMap<Any, StudyWord>()
    for ((text, n) in words) {
        val form = forms[text]
        val key: Any = form?.entryIds ?: text
        val same = out[key]
        out[key] = if (same == null) StudyWord(text, n, form?.hskLevel ?: 8, form?.entryIds.orEmpty()) else same.copy(count = same.count + n)
    }
    return out.values.sortedByDescending { it.count }
}

/** One reading of a word with what it means; a word may have several (TXT-142). */
data class WordReading(val reading: String, val canonical: String, val meaning: String, val level: Int?, val entryId: Int)

/** A word as the list and the flashcards show it: in the user's script, with every reading the spelling may have. */
class WordInfo(val headword: String, val simplified: String, val traditional: String, val readings: List<WordReading>)

/** Entries that are read alike are one reading: 赵 the name and 赵 the old verb. Those without a meaning count only when there is no other. */
internal fun wordInfo(cards: List<EntryCard>): WordInfo? {
    val useful = cards.filter { it.definitions.isNotEmpty() }.ifEmpty { cards }
    val first = useful.firstOrNull() ?: return null
    val readings = useful.groupBy { it.reading.canonical.lowercase() }.map { (canonical, same) ->
        WordReading(
            reading = (same.firstOrNull { !it.isProperNoun } ?: same.first()).reading.display, canonical = canonical,
            meaning = same.flatMap { it.definitions }.distinct().joinToString("; "),
            level = same.flatMap { it.hskLevels }.minOrNull(), entryId = same.first().id,
        )
    }
    return WordInfo(first.headword, first.simplified, first.traditional, readings)
}

/** The words of the book [file] (TXT-140…TXT-144): counted a chapter at a time, the one being read first. */
class BookStudy private constructor(private val session: AppSession, private val file: String) {
    private val library = BookLibrary.of(session)
    val book: BookRecord get() = library.find(file) ?: BookRecord(file, "")

    /** Names of the chapters in the script the book is read in. */
    val titles = mutableStateListOf<String>()
    private val chapters = mutableStateListOf<StudyNumbers?>()
    private var whole by mutableStateOf<StudyNumbers?>(null)
    private val forms = HashMap<String, WordForms>()
    private val levels = HashMap<String, Int>()

    /** Chapters that are counted. */
    var done by mutableIntStateOf(0)
        private set
    var failed by mutableStateOf(false)
        private set

    /** The chapter whose words are shown; null for the whole book. */
    var chapter by mutableStateOf<Int?>(null)
    /** The chapter the user is reading. */
    var here by mutableStateOf<Int?>(null)
        private set
    /** Words above this level are the ones to study; 0 for all. */
    var above by mutableIntStateOf(studyLevel(session.settings.value))
    /** And the ones used at least so often. */
    var uses by mutableIntStateOf(2)

    private var job: Job? = null

    /** Whether there is a choice between chapters: with a single one the whole book is the same thing. */
    val hasChapters: Boolean get() = titles.size > 1

    fun open(chapter: Int?, here: Int?) {
        this.chapter = chapter.takeIf { titles.size != 1 }
        this.here = here
    }

    /** Counts the words unless that was done or is being done. */
    fun start() {
        if (job != null && !failed) return
        failed = false
        done = 0
        titles.clear()
        chapters.clear()
        job = session.scope.launch { count() }
    }

    suspend fun written(format: WordFormat, words: List<StudyWord>, title: String): ByteArray {
        val all = words.map { it to known[it.text] }
        val dictionary = session.mode.name.lowercase()
        return withContext(Dispatchers.Default) { WordExport.write(format, title, all, dictionary, library.now()) }
    }

    private suspend fun count() {
        try {
            // The syllabus lists words of Mandarin, whichever mode the app is in.
            val dictionary = session.dictionary(DictMode.MANDARIN)
            // What the counts depend on: the text, how the app cuts it up, and the dictionary whose entries they name.
            val stamp = listOf(1, session.env.appVersion, dictionary.info().datasetVersion, book.fingerprint, book.source?.name).joinToString("|")
            val kept = library.countedWords(file)?.let { bytes -> withContext(Dispatchers.Default) { CountedWords.read(bytes.decodeToString(), stamp) } }
            if (kept != null) return show(kept)
            val content: BookContent = library.content(file) ?: run { failed = true; return }
            val texts = content.chapters
            val ownTitles = texts.map { it.title.replace('\n', ' ') }
            val names = titlesOf(ownTitles)
            chapters.addAll(List(texts.size) { null })
            titles += names
            if (names.size == 1) chapter = null
            val order = listOfNotNull(here?.takeIf { it in texts.indices }) + texts.indices.filter { it != here }
            val all = TextCount()
            val counted = arrayOfNulls<TextCount>(texts.size)
            val written = book.source?.let { if (it.isSimplified) Script.SIMPLIFIED else Script.TRADITIONAL }
            for (i in order) {
                val count = TextCount().also { counted[i] = it }
                for (block in texts[i].blocks) for (t in block.texts) {
                    if (t.text.isBlank()) continue
                    count.add(t.text, dictionary.analyseChunked(t.text, SegmentationMode.HANZI).segments)
                }
                forms += dictionary.wordForms(count.words.keys.filter { it !in forms }, written)
                levels += dictionary.characterLevels(count.characters.keys.filter { it !in levels })
                chapters[i] = numbersOf(count)
                done++
            }
            // In the order of the book, whichever chapter was counted first.
            for (i in texts.indices) counted[i]?.let { all += it }
            whole = numbersOf(all).also(::keepTotals)
            val result = CountedWords(stamp, ownTitles, counted.filterNotNull(), HashMap(forms), HashMap(levels))
            library.keepCountedWords(file, withContext(Dispatchers.Default) { result.write().encodeToByteArray() })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    /** Shows what was counted on an earlier visit. */
    private suspend fun show(kept: CountedWords) {
        forms += kept.forms
        levels += kept.levels
        val names = titlesOf(kept.titles)
        val numbers = kept.chapters.map { numbersOf(it) }
        whole = numbersOf(TextCount().also { all -> kept.chapters.forEach { all += it } }).also(::keepTotals)
        chapters += numbers
        titles += names
        if (names.size == 1) chapter = null
        done = names.size
    }

    /** For the line under the book in the library (TXT-146). */
    private fun keepTotals(numbers: StudyNumbers) = library.update(file) { it.copy(repeated = numbers.levels(ofCharacters = false, all = false)) }

    private suspend fun titlesOf(own: List<String>): List<String> {
        val pair = book.conversion(session.script, session.mode) ?: return own
        return try {
            ScriptConverters.get(session.env).convert(own.joinToString("\n"), pair.source, pair.target).text.split('\n').takeIf { it.size == own.size } ?: own
        } catch (e: CancellationException) { throw e } catch (_: Exception) { own }
    }

    private suspend fun numbersOf(count: TextCount): StudyNumbers {
        val forms = HashMap(forms)
        val levels = HashMap(levels)
        return withContext(Dispatchers.Default) { StudyNumbers(studyWords(count.words, forms), count.characters, levels, count.sentences) }
    }

    /** The numbers of [chapter], or of the whole book when null; null until they are counted. */
    fun numbers(chapter: Int?): StudyNumbers? = if (chapter == null) whole else chapters.getOrNull(chapter)

    /** By the word as it is spelled in the book; null for one that is not in the dictionary. */
    val known = mutableStateMapOf<String, WordInfo?>()

    /** Readings and meanings of [words], in the user's script and the dictionary of the mode. */
    suspend fun lookUp(words: List<StudyWord>) {
        val missing = words.filter { it.text !in known }
        for (part in missing.chunked(150)) {
            val dictionary = session.dictionary()
            // Cantonese has entries of its own.
            val ids: (StudyWord) -> List<Int> = if (session.mode == DictMode.MANDARIN) ({ it.entryIds }) else dictionary.wordForms(part.map { it.text }, null).let { own -> { w -> own[w.text]?.entryIds.orEmpty() } }
            val cards = HashMap<Int, EntryCard>()
            for (card in dictionary.entryCards(part.flatMap(ids).distinct(), session.script)) for (id in card.memberIds + card.id) cards.getOrPut(id) { card }
            for (w in part) known[w.text] = wordInfo(ids(w).mapNotNull { cards[it] }.distinctBy { it.id })
        }
    }

    companion object {
        private var instance: BookStudy? = null
        private var key: Any? = null

        /** The study of [file], kept until another book, script, mode or dictionary: counting a long book takes a while. */
        fun of(session: AppSession, file: String): BookStudy {
            val now = listOf(session, file, session.script, session.mode, session.dataGeneration, studyLevel(session.settings.value), BookLibrary.of(session).find(file)?.let { it.source to it.target })
            instance?.takeIf { key == now }?.let { return it }
            instance?.job?.cancel()
            return BookStudy(session, file).also { instance = it; key = now }
        }

        /** Counts the words of [file] for the library, beside whatever page is open. */
        internal suspend fun count(session: AppSession, file: String) = BookStudy(session, file).count()

        /** The level above which words are to study at first: the one books show readings above, else 3. */
        internal fun studyLevel(settings: Settings): Int = settings.bookPassages.pronunciationAbove.takeIf { it in 1..6 } ?: 3
    }
}
