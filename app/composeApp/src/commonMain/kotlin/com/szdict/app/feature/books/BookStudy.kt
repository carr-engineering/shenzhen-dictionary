package com.szdict.app.feature.books

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Script
import com.szdict.core.api.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A word of a book: how often it is used, its level (8 outside HSK), the entries it may stand for, and its [place] among the words as they first come up. */
data class StudyWord(val text: String, val count: Int, val level: Int, val entryIds: List<Int>, val place: Int = 0)

/** How often a word has to be used to be one to study: the choices there are. */
internal val STUDY_USES = listOf(1, 2, 3, 5, 10)

/** The numbers of a chapter or of the whole book (TXT-141). Levels 1–6, 7–9 and outside HSK; [characters]: level and uses of each. */
class StudyNumbers(val words: List<StudyWord>, characters: List<Pair<Int, Int>>, val sentences: Int) {
    val wordTotal = words.sumOf { it.count }
    val characterTotal = characters.sumOf { it.second }
    val wordsOnce = words.count { it.count == 1 }
    val wordsRepeated = words.size - wordsOnce
    val characterKinds = characters.size
    val charactersOnce = characters.count { it.second == 1 }
    val charactersRepeated = characterKinds - charactersOnce

    private val wordLevels = tally(words.map { it.level to it.count })
    private val characterTally = tally(characters)

    /** How many words there are above each level (0–7) that are used so often ([STUDY_USES]); [toStudy] reads it. */
    internal val counts: IntArray = IntArray(8 * STUDY_USES.size).also { out ->
        for (w in words) for (above in 0 until w.level.coerceAtMost(8)) for ((i, uses) in STUDY_USES.withIndex()) if (w.count >= uses) out[above * STUDY_USES.size + i]++
    }

    /** Different words, or characters, of each level; [all] or without the ones used once. */
    fun levels(ofCharacters: Boolean, all: Boolean): List<Int> = (if (ofCharacters) characterTally else wordLevels)[if (all) 0 else 1]

    /** Percent of the running text that words up to [level] make up. */
    fun known(level: Int): Int = if (wordTotal == 0) 0 else (100L * words.sumOf { if (it.level <= level) it.count else 0 } / wordTotal.toDouble()).let { kotlin.math.round(it).toInt() }

    /** Words above [level] used at least [uses] times, the most used first. */
    fun above(level: Int, uses: Int): List<StudyWord> = words.filter { it.level > level && it.count >= uses }

    private fun tally(all: List<Pair<Int, Int>>): List<List<Int>> = listOf(1, 2).map { least ->
        IntArray(8).also { out -> for ((level, n) in all) if (n >= least) out[level.coerceIn(1, 8) - 1]++ }.toList()
    }

    companion object {
        internal fun toStudy(counts: IntArray, above: Int, uses: Int): Int = counts[above * STUDY_USES.size + STUDY_USES.indexOf(uses)]
    }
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

/** The words of the book [file] (TXT-140…TXT-144): counted a chapter at a time, the one being read first, and shown as they come. */
class BookStudy private constructor(private val session: AppSession, private val file: String) {
    private val library = BookLibrary.of(session)
    val book: BookRecord get() = library.find(file) ?: BookRecord(file, "")

    /** Names of the chapters in the script the book is read in. */
    val titles = mutableStateListOf<String>()
    /** The whole book, or as much of it as is counted. */
    private var whole by mutableStateOf<StudyNumbers?>(null)
    /** The numbers of [chapter], once it is counted. */
    private var shown by mutableStateOf<Pair<Int, StudyNumbers>?>(null)
    /** By chapter: how many words there are to study in it ([StudyNumbers.toStudy]). */
    private val chapterCounts = mutableStateMapOf<Int, IntArray>()

    private var counter: BookCounter? = null
    private var counted: BookWords? = null

    /** Chapters that are counted. */
    var done by mutableIntStateOf(0)
        private set
    /** Part of the text that is counted, 0..1. */
    var progress by mutableFloatStateOf(0f)
        private set
    /** Everything is counted. */
    var finished by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    private var chosen by mutableStateOf<Int?>(null)

    /** The chapter whose words are shown; null for the whole book. */
    var chapter: Int?
        get() = chosen
        set(value) {
            chosen = value
            counter?.wanted = value
            // Later than that a chapter is put together in a moment.
            val book = counted ?: return
            if (value != null && shown?.first != value) shown = book.parts.getOrNull(value)?.let { value to book.numbers(it) }
        }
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
        finished = false
        done = 0
        progress = 0f
        titles.clear()
        job = session.scope.launch { count() }
    }

    suspend fun written(choice: ExportChoice, words: List<StudyWord>, title: String, names: ExportNames): ByteArray {
        val all = words.map { it to known[it.text] }
        val dictionary = session.mode.name.lowercase()
        return withContext(Dispatchers.Default) { WordExport.write(choice, title, all, dictionary, library.now(), names) }
    }

    private suspend fun count() {
        try {
            // The syllabus lists words of Mandarin, whichever mode the app is in.
            val dictionary = session.dictionary(DictMode.MANDARIN)
            // What the counts depend on: the text, how the app cuts it up, and the dictionary whose entries they name.
            val stamp = listOf(1, session.env.appVersion, dictionary.info().datasetVersion, book.fingerprint, book.source?.name).joinToString("|")
            val kept = library.countedWords(file)?.let { bytes ->
                withContext(Dispatchers.Default) { BookWords.read(bytes, stamp)?.let { words -> Triple(words, words.numbers(words.whole()), words.parts.map { words.numbers(it!!).counts }) } }
            }
            if (kept != null) {
                val (words, all, counts) = kept
                name(words.titles)
                counts.forEachIndexed { i, c -> chapterCounts[i] = c }
                whole = all
                return complete(words)
            }
            val content: BookContent = library.content(file) ?: run { failed = true; return }
            val counter = BookCounter(content, dictionary, book.source?.let { if (it.isSimplified) Script.SIMPLIFIED else Script.TRADITIONAL })
            name(counter.book.titles)
            counter.wanted = chapter ?: here
            this.counter = counter
            while (true) {
                // The library counts on when nobody waits for the words of another book.
                while (instance.let { it !== this && it?.job?.isActive == true }) delay(300)
                val now = withContext(Dispatchers.Default) { counter.advance() }
                whole = now.whole
                chapterCounts.putAll(now.chapters)
                now.wanted?.takeIf { it.first == chapter }?.let { shown = it }
                done = now.done
                progress = now.progress
                if (now.finished) break
            }
            this.counter = null
            complete(counter.book)
            library.keepCountedWords(file, withContext(Dispatchers.Default) { counter.book.write(stamp) })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    private suspend fun name(own: List<String>) {
        titles += titlesOf(own)
        if (titles.size == 1) chapter = null
    }

    private fun complete(words: BookWords) {
        counted = words
        done = words.titles.size
        progress = 1f
        finished = true
        chapter = chapter
        // For the line under the book in the library (TXT-146).
        whole?.let { numbers -> library.update(file) { it.copy(repeated = numbers.levels(ofCharacters = false, all = false)) } }
    }

    private suspend fun titlesOf(own: List<String>): List<String> {
        val pair = book.conversion(session.script, session.mode) ?: return own
        return try {
            ScriptConverters.get(session.env).convert(own.joinToString("\n"), pair.source, pair.target).text.split('\n').takeIf { it.size == own.size } ?: own
        } catch (e: CancellationException) { throw e } catch (_: Exception) { own }
    }

    /** The numbers of [chapter], or of the whole book as far as it is counted; null until there are any. */
    val numbers: StudyNumbers? get() = if (chapter == null) whole else shown?.takeIf { it.first == chapter }?.second

    /** [numbers] will not change any more. */
    val complete: Boolean get() = finished || (chapter != null && numbers != null)

    /** How many words there are to study in [chapter] or, as far as it is counted, in the whole book. */
    fun toStudy(chapter: Int?): Int? = (if (chapter == null) whole?.counts else chapterCounts[chapter])?.let { StudyNumbers.toStudy(it, above, uses) }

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
            val now = keyOf(session, file)
            instance?.takeIf { key == now }?.let { return it }
            instance?.job?.cancel()
            // The library may be at this very book: its count goes on, and is shown.
            val study = beside?.second?.takeIf { beside?.first == now } ?: BookStudy(session, file)
            return study.also { instance = it; key = now }
        }

        /** Counts the words of [file] for the library, beside whatever page is open. */
        internal suspend fun count(session: AppSession, file: String) {
            val now = keyOf(session, file)
            val study = instance?.takeIf { key == now } ?: BookStudy(session, file).also { beside = now to it }
            study.start()
            study.job?.join()
            beside = null
        }

        /** The one that counts for the library. */
        private var beside: Pair<Any, BookStudy>? = null

        private fun keyOf(session: AppSession, file: String): Any =
            listOf(session, file, session.script, session.mode, session.dataGeneration, studyLevel(session.settings.value), BookLibrary.of(session).find(file)?.let { it.source to it.target })

        /** The level above which words are to study at first: the one books show readings above, else 3. */
        internal fun studyLevel(settings: Settings): Int = settings.hskLevel.takeIf { it in 1..6 } ?: 3
    }
}
