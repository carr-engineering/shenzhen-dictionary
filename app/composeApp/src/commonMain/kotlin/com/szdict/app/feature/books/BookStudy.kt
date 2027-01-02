package com.szdict.app.feature.books

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Script
import com.szdict.core.user.Knowledge
import com.szdict.app.user.Marked
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A word of a book: how often it is used, its level (8 outside HSK), the entries it may stand for, and its [place] among the words as they first come up.
 * [own]: the level of the word itself; null when only its characters give it one.
 */
data class StudyWord(val text: String, val count: Int, val level: Int, val entryIds: List<Int>, val place: Int = 0, val own: Int? = null) {
    /** Tells apart two words of one spelling, 还 hái and 还 huán. */
    val key: String get() = text + " " + (entryIds.firstOrNull() ?: "")
}

/** What the user knows of a word (TXT-148). Learning: met while reading or as a flashcard, but not known yet. */
enum class WordState { NEW, LEARNING, KNOWN }
typealias Judge = (StudyWord) -> WordState

/** The same rule as for the readings above a text: a spelling with several readings goes by the likeliest one. */
internal fun Knowledge.stateOf(entry: Int?, own: Int?): WordState = when {
    entry == null -> WordState.NEW
    knows(entry, own) -> WordState.KNOWN
    isLearning(entry, own) -> WordState.LEARNING
    else -> WordState.NEW
}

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

    /** Different words, or characters, of each level; [all] or without the ones used once. */
    fun levels(ofCharacters: Boolean, all: Boolean): List<Int> = (if (ofCharacters) characterTally else wordLevels)[if (all) 0 else 1]

    /** The words that are [shown] and used at least [uses] times, the most used first. */
    fun of(shown: Set<WordState>, uses: Int, judge: Judge): List<StudyWord> = words.filter { it.count >= uses && judge(it) in shown }

    /** How many words of each state are used so often ([STUDY_USES]), and last the percent of the running text that is known. */
    internal fun counts(judge: Judge): WordCounts {
        val out = IntArray(WordState.entries.size * STUDY_USES.size)
        var known = 0L
        for (w in words) {
            val state = judge(w)
            if (state == WordState.KNOWN) known += w.count
            for ((i, uses) in STUDY_USES.withIndex()) if (w.count >= uses) out[state.ordinal * STUDY_USES.size + i]++
        }
        return WordCounts(out, if (wordTotal == 0) 0 else kotlin.math.round(100.0 * known / wordTotal).toInt())
    }

    /** Different words used more than once by the level of the word itself, 8 for none: for the line in the library (TXT-146). */
    fun ownLevels(): List<Int> = tally(words.map { (it.own ?: 8) to it.count })[1]

    private fun tally(all: List<Pair<Int, Int>>): List<List<Int>> = listOf(1, 2).map { least ->
        IntArray(8).also { out -> for ((level, n) in all) if (n >= least) out[level.coerceIn(1, 8) - 1]++ }.toList()
    }
}

/** See [StudyNumbers.counts]. [known]: percent of the running text. */
class WordCounts internal constructor(private val counts: IntArray, val known: Int) {
    fun of(state: WordState, uses: Int = 1): Int = counts[state.ordinal * STUDY_USES.size + STUDY_USES.indexOf(uses)]
    fun of(states: Set<WordState>, uses: Int): Int = states.sumOf { of(it, uses) }
}

/** One reading of a word with what it means; a word may have several (TXT-142). */
data class WordReading(val reading: String, val canonical: String, val meaning: String, val level: Int?, val entryId: Int, val marked: Marked? = null)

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
            marked = Marked(
                first.dictionaryMode, same.flatMap { it.memberIds.ifEmpty { listOf(it.id) } }.distinct(), same.flatMap { it.wordIds.ifEmpty { listOf(it.id) } }.distinct(),
                same.flatMap { it.hskLevels }.minOrNull(), first.headword,
            ),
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
    /** By chapter, and of the whole book: how many words are known, learning and new. */
    private val chapterCounts = mutableStateMapOf<Int, WordCounts>()
    private var wholeCounts by mutableStateOf<WordCounts?>(null)
    /** Entries of the words in the Cantonese dictionary, which has its own; empty in Mandarin and until they are looked up. */
    private var cantonese: Map<String, List<Int>> = emptyMap()

    /** What the user knows at this moment, for a whole list of words. */
    fun judge(): Judge {
        val knowledge = session.desk.knowledge()
        val own = cantonese
        return if (session.mode == DictMode.MANDARIN) ({ w -> knowledge.stateOf(w.entryIds.firstOrNull(), w.own) })
        else ({ w -> knowledge.stateOf(own[w.text]?.firstOrNull() ?: w.own?.let { -1 }, w.own) })
    }

    /** The entry that stands for [word] in the dictionary of the mode, the likeliest where there are several; null without one. */
    fun entryOf(word: StudyWord): Int? = if (session.mode == DictMode.MANDARIN) word.entryIds.firstOrNull() else cantonese[word.text]?.firstOrNull()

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
    /** The words that are listed: at first the ones that are not known yet (TXT-148). */
    var showing by mutableStateOf(setOf(WordState.NEW, WordState.LEARNING))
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
        val all = words.map { it to known[it.key] }
        val dictionary = session.mode.name.lowercase()
        return withContext(Dispatchers.Default) { WordExport.write(choice, title, all, dictionary, library.now(), names) }
    }

    private suspend fun count() {
        try {
            // The syllabus lists words of Mandarin, whichever mode the app is in.
            val dictionary = session.dictionary(DictMode.MANDARIN)
            // What the counts depend on: the text, how the app cuts it up, and the dictionary whose entries they name.
            val stamp = listOf(2, session.mode.name, session.env.appVersion, dictionary.info().datasetVersion, book.fingerprint, book.source?.name, book.section).joinToString("|")
            val kept = library.countedWords(file)?.let { bytes ->
                withContext(Dispatchers.Default) { BookWords.read(bytes, stamp)?.let { words -> words to words.numbers(words.whole()) } }
            }
            if (kept != null) {
                name(kept.first.titles)
                whole = kept.second
                return complete(kept.first)
            }
            val content: BookContent = library.content(file) ?: run { failed = true; return }
            val counter = BookCounter(content, dictionary, book.source?.let { if (it.isSimplified) Script.SIMPLIFIED else Script.TRADITIONAL }, choose = session.mode == DictMode.MANDARIN)
            name(counter.book.titles)
            counter.wanted = chapter ?: here
            this.counter = counter
            while (true) {
                // The library counts on when nobody waits for the words of another book.
                while (instance.let { it !== this && it?.job?.isActive == true }) delay(300)
                counter.judge = judge()
                val now = withContext(Dispatchers.Default) { counter.advance() }
                whole = now.whole
                wholeCounts = now.all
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

    private suspend fun complete(words: BookWords) {
        counted = words
        if (session.mode != DictMode.MANDARIN) {
            val dictionary = session.dictionary()
            val found = HashMap<String, List<Int>>()
            for (part in words.words.chunked(1000)) for ((word, forms) in dictionary.wordForms(part, null)) found[word] = forms.entryIds
            cantonese = found
        }
        weigh(words)
        done = words.titles.size
        progress = 1f
        finished = true
        chapter = chapter
        // For the line under the book in the library (TXT-146).
        keepCounts()
        // What the user learns or marks from now on changes the numbers, not the book.
        session.scope.launch {
            snapshotFlow { session.desk.knowledge() }.drop(1).collectLatest {
                if (instance !== this@BookStudy) return@collectLatest
                delay(150)
                weigh(words)
                keepCounts()
            }
        }.also { watch?.cancel(); watch = it }
    }

    private var watch: Job? = null

    private suspend fun weigh(words: BookWords) {
        val judge = judge()
        val (all, each) = withContext(Dispatchers.Default) { words.weigh(judge) }
        wholeCounts = all
        each.forEachIndexed { i, c -> chapterCounts[i] = c }
    }

    private fun keepCounts() {
        val levels = whole?.ownLevels() ?: return
        val left = wholeCounts?.of(setOf(WordState.NEW, WordState.LEARNING), 2) ?: return
        val level = session.settings.value.hskLevel
        library.update(file) { it.copy(repeated = levels, otherwiseKnown = (levels.drop(level).sum() - left).coerceAtLeast(0)) }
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

    /** What is known of [chapter] or, as far as it is counted, of the whole book. */
    fun counts(chapter: Int?): WordCounts? = if (chapter == null) wholeCounts else chapterCounts[chapter]

    /** How many words the list shows for it. */
    fun toStudy(chapter: Int?): Int? = counts(chapter)?.of(showing, uses)

    /** The words of the list. It stays as it is while words in it are ticked. */
    fun listed(numbers: StudyNumbers): List<StudyWord> = numbers.of(showing, uses, judge())

    /** By [StudyWord.key]; null for one that is not in the dictionary. */
    val known = mutableStateMapOf<String, WordInfo?>()

    /** Readings and meanings of [words], in the user's script and the dictionary of the mode. */
    suspend fun lookUp(words: List<StudyWord>) {
        val missing = words.filter { it.key !in known }
        for (part in missing.chunked(150)) {
            val dictionary = session.dictionary()
            // Cantonese has entries of its own.
            val ids: (StudyWord) -> List<Int> = if (session.mode == DictMode.MANDARIN) ({ it.entryIds }) else dictionary.wordForms(part.map { it.text }, null).let { own -> { w -> own[w.text]?.entryIds.orEmpty() } }
            val cards = HashMap<Int, EntryCard>()
            for (card in dictionary.entryCards(part.flatMap(ids).distinct(), session.script)) for (id in card.memberIds + card.id) cards.getOrPut(id) { card }
            for (w in part) known[w.key] = wordInfo(ids(w).mapNotNull { cards[it] }.distinctBy { it.id })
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
            instance?.watch?.cancel()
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
            listOf(session, file, session.script, session.mode, session.dataGeneration, BookLibrary.of(session).find(file)?.let { Triple(it.source, it.target, it.section) })
    }
}
