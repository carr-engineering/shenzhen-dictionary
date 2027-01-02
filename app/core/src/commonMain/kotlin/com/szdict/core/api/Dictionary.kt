package com.szdict.core.api

import com.szdict.core.user.UserWord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/** Typed domain errors (ARCH-120). Cancellation is never an error (ARCH-121). */
sealed class DictError(val message: String) {
    /** The dataset file is missing or cannot be opened. */
    class DatasetUnavailable(val path: String, detail: String = "") :
        DictError("Dataset unavailable: $path${if (detail.isEmpty()) "" else " ($detail)"}")

    /** DATA-003: the dataset's schema version is outside the supported range. */
    class SchemaMismatch(val found: Int, val supported: Int) :
        DictError("Dataset schema version $found is not supported (app supports $supported)")

    /** A linked or requested record does not exist (ARCH-124). */
    class RecordMissing(val what: String) : DictError("Record missing: $what")

    /** An optional pack is not installed (ARCH-123) — not an error for the user, GLB-035. */
    class AssetMissing(val asset: String) : DictError("Asset missing: $asset")

    class IoFailed(detail: String) : DictError("I/O failed: $detail")

    override fun toString(): String = message
}

/** Thrown by [Dictionary] operations; carries the typed [error]. */
class DictException(val error: DictError, cause: Throwable? = null) : Exception(error.message, cause)

/** `Result`-style wrapper for callers that prefer values over exceptions. */
sealed interface DictResult<out T> {
    data class Ok<T>(val value: T) : DictResult<T>
    data class Err(val error: DictError) : DictResult<Nothing>

    fun getOrNull(): T? = (this as? Ok)?.value
}

/** Runs [block], mapping [DictException] (and unexpected failures) to [DictResult.Err]; cancellation propagates. */
suspend fun <T> dictResult(block: suspend () -> T): DictResult<T> = try {
    DictResult.Ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: DictException) {
    DictResult.Err(e.error)
} catch (e: Exception) {
    DictResult.Err(DictError.IoFailed(e.message ?: e.toString()))
}

/**
 * The shared dictionary engine for one mode's dataset. All operations are `suspend`, cancellable
 * and safe to call from any dispatcher: the work runs on the engine's own background dispatchers
 * (ARCH-130). Failures are thrown as [DictException] (wrap with [dictResult] for values).
 *
 * Entry ids are meaningful only within this instance's [generation] (GLB-044); persist natural
 * keys, never ids.
 */
private val NoCompanionChanges = kotlinx.coroutines.flow.MutableStateFlow(0)

interface Dictionary {
    val mode: DictMode

    /** Unique per opened dataset; bumps whenever a dataset is (re)opened (GLB-044). */
    val generation: Long

    /**
     * Bumps when data that is fetched on first need — the language model with the abbreviation and
     * combination data on Web (ARCH-143) — became available: answers given before it may lack
     * combinations, so the current search is run again (GLB-044 keeps [generation] unchanged).
     * Constant where everything is installed with the app.
     */
    val companionGeneration: kotlinx.coroutines.flow.StateFlow<Int> get() = NoCompanionChanges

    suspend fun info(): DatasetInfo

    /** The label table (DATA-060): note kinds, tags, block labels, decomposition labels… */
    suspend fun labels(): Map<String, Label>

    /** Label for [key], or a verbatim fallback when the dataset has none. */
    suspend fun label(key: String): Label

    // ---- Search (docs/03) ----

    /** Full response including combinations. */
    suspend fun search(query: String, script: Script, options: SearchOptions = SearchOptions()): SearchResult

    /**
     * Progressive variant (SRCH-066): emits the single-word results first (with
     * `combinationsPending = true` when a lattice decode is running), then the same response with
     * the Combinations section added. Emits exactly once when no combinations are triggered.
     */
    fun searchProgressive(query: String, script: Script, options: SearchOptions = SearchOptions()): Flow<SearchResult>

    /** Hydrates result rows (windowed hydration, SRCH-152). Unknown ids are skipped. */
    suspend fun cards(refs: List<RowRef>, script: Script): List<EntryCard>

    /** Hydrates cards by entry id, in the given order, merge grouping applied. Unknown ids are skipped. */
    suspend fun entryCards(ids: List<Int>, script: Script): List<EntryCard>

    /** The precomputed popular multi-character words (SRCH-111). */
    suspend fun popular(script: Script): List<EntryCard>

    /**
     * Word of the Day (SRCH-115, SET-063) for the device-local [epochDay] and the 7-bit [levelMask]
     * (bit 0 = HSK 1 … bit 6 = HSK 7-9). Null when no candidate exists.
     */
    suspend fun wordOfTheDay(epochDay: Long, script: Script, levelMask: Int = 0x7F): EntryCard?

    /**
     * SET-071: the id of an entry drawn uniformly at random from the whole dictionary, for the
     * `Random word` shortcut and widget. Null when the dictionary is empty.
     */
    suspend fun randomEntryId(random: kotlin.random.Random = kotlin.random.Random.Default): Int?

    // ---- Entry detail (docs/04) ----

    suspend fun entryDetail(id: Int, script: Script): EntryDetail

    /** Definitions and header, without loading examples or related-word pages. */
    suspend fun entryOverview(id: Int, script: Script): EntryDetail = entryDetail(id, script)

    /** Lookup by natural key (DATA-014); throws [DictError.RecordMissing] when unknown. */
    suspend fun entryDetailByKey(naturalKey: String, script: Script): EntryDetail

    /** Entry id for a natural key, or null. */
    suspend fun idForKey(naturalKey: String): Int?

    /** The entries [ids] as the user's data keeps them (USER-004); unknown ids are left out. */
    suspend fun userWords(ids: Collection<Int>): Map<Int, UserWord> = emptyMap()

    /**
     * The entry of each of [words], by its key (USER-004). For a key that a correction of the dictionary changed: the one
     * entry with the same characters and a reading that differs only in its tones, else the one with the same characters, else the
     * one with the same reading and the same characters in one script. A word without exactly one such entry is not in the answer.
     */
    suspend fun findWords(words: Collection<UserWord>): Map<String, Int> = emptyMap()

    /**
     * The entries a word route names (GLB-110): headword [headword] in [script] and reading segment
     * [reading] ([Routes.readingSlug]), in id order. Several when entries share both.
     */
    suspend fun idsForWord(headword: String, script: Script, reading: String): List<Int>

    /** One page of a WORDS-tab section (ENT-064). */
    suspend fun related(id: Int, kind: RelatedKind, script: Script, offset: Int = 0, limit: Int = 25): RelatedPage

    /** Rows behind the inside-words button (SRCH-105): sub-span order with parent-reading promotion. */
    suspend fun insideWords(id: Int, script: Script): List<InsideWord>

    /** Example sentences (MED-040…048); an empty page when the sentences pack is absent. */
    suspend fun examples(id: Int, script: Script, offset: Int = 0, limit: Int = 20): ExamplePage

    /**
     * Decomposition trees (ENT-120…129) for [characters] (use `EntryDetail.characters`). Pass the
     * opened entry's id as [headwordEntryId] so top-level rows pick the reading matching the
     * headword (ENT-122). Throws [DictError.AssetMissing] when the decomposition pack is absent.
     */
    suspend fun decompose(characters: List<String>, script: Script, headwordEntryId: Int? = null): List<CharacterDecomposition>

    /**
     * Parts section "Made of": [decompose] with radical marks and inline groups (`PartNode`). Throws
     * [DictError.AssetMissing] when the decomposition pack is absent.
     */
    suspend fun characterParts(characters: List<String>, script: Script, headwordEntryId: Int? = null): List<CharacterParts>

    /** Exact, unmerged entries in this dictionary and optional Unicode character data. */
    suspend fun characterInfo(glyphs: List<String>, script: Script): Map<String, CharacterInfo> = emptyMap()

    /**
     * Parts section "Appears in": characters built directly from [character], written in [script], in
     * projection order (GLB-013), without an entry last. Throws [DictError.AssetMissing] when the
     * pack or its `part_of` index (SCHEMA note 23) is absent.
     */
    suspend fun appearsIn(character: String, script: Script, offset: Int = 0, limit: Int = 30): AppearsInPage

    /** Unicode radical lookup, including secondary headings and written forms. Independent of direct components. */
    suspend fun charactersByRadical(radical: String, script: Script, offset: Int = 0, limit: Int = 30): AppearsInPage

    /** The 214 radicals in order of their number (RAD-001). Throws [DictError.AssetMissing] without the pack or its index. */
    suspend fun radicals(script: Script): List<Radical> = emptyList()

    /** Every character filed under radical [number] that the dictionary has, by strokes beside the radical, the most used first (RAD-010). */
    suspend fun radicalCharacters(number: Int, script: Script): List<RadicalCharacter> = emptyList()

    /** For each character of [text] that is filed somewhere: the numbers of its radicals (RAD-004). */
    suspend fun radicalsOf(text: String, script: Script): Map<String, List<Int>> = emptyMap()

    /** Like [entryCards], each entry by itself: variants are not merged into it. */
    suspend fun plainCards(ids: List<Int>, script: Script): List<EntryCard> = entryCards(ids, script)

    /** Candidates for a tapped definition link (ENT-054, ENT-046 tiering). */
    suspend fun resolveReference(traditional: String, simplified: String, readingCanonical: String?, script: Script): ReferenceCandidates

    /** Audio plan for an entry (MED-006); cards already carry theirs. */
    suspend fun audioPlan(id: Int): AudioPlan

    // ---- Text analysis (docs/05) ----

    suspend fun analyse(text: String, segmentation: SegmentationMode = SegmentationMode.HANZI): AnalysedPassage

    /**
     * Cuts a whole book into the words of [analyse] in [SegmentationMode.HANZI], many times faster (TXT-145). Reading
     * what it needs takes a moment and some 15 MB: keep it for the book, then let it go. Null without a language model.
     * [choose]: where the dictionary has the model for it, the sentence also picks among the words of one spelling (TXT-027).
     */
    suspend fun wordSplitter(choose: Boolean = false): WordSplitter? = null

    /** What the dictionary knows of words a [WordSplitter] chose, by their entries. */
    suspend fun chosenForms(entries: Collection<List<Int>>): Map<List<Int>, WordForms> = emptyMap()

    /**
     * The same [parts] with the entries chosen from the sentences that run on from one part to the next (TXT-027): the
     * lines of a paragraph in a photo. The words and their places stay. [parts] come from this dictionary's [analyse].
     */
    suspend fun readTogether(parts: List<AnalysedPassage>): List<AnalysedPassage> = parts

    /**
     * What the dictionary knows of [words] of a text by their spelling alone (TXT-142): every entry that may be
     * meant, and how easy the easiest of them is. [written]: the script of the text; null when it is not known.
     * A word without an entry is not in the answer. [oneReading]: only the entries read like the likeliest one, as a text shows it.
     */
    suspend fun wordForms(words: Collection<String>, written: Script?, oneReading: Boolean = false): Map<String, WordForms> = emptyMap()

    /** The HSK level of each of [characters], in either script; the ones outside HSK are not in the answer. */
    suspend fun characterLevels(characters: Collection<String>): Map<String, Int> = emptyMap()

    /** Words covering the character at UTF-16 [offset] of [passage] (TXT-020…025). */
    suspend fun spansAt(passage: AnalysedPassage, offset: Int, script: Script): SpanCandidates

    // ---- English (SRCH-024, TXT-090…, ENT-150…) ----

    /** Whether the English pack can be read now (on Web a false answer starts its fetch, ARCH-143). */
    suspend fun englishAvailable(): Boolean = false

    /** Exact English headword and form matches of [query] (SRCH-140); empty without the pack. */
    suspend fun englishLookup(query: String): List<EnglishCard> = emptyList()

    /** Headwords of several words that hold [word] as whole words, most useful first (ENT-154). */
    suspend fun englishContaining(word: String, offset: Int = 0, limit: Int = 25): EnglishContaining = EnglishContaining(0, emptyList())

    /** The term sheet of a Chinese term, of an English card or a Chinese definition (ENT-155). */
    suspend fun englishTerm(term: String, script: Script): TermLookup = TermLookup(term, emptyList(), emptyList())

    // ---- Grammar (HSK-100…, ENT-160…) ----

    /** Every HSK grammar point with its lessons, by level and syllabus order; throws [DictError.AssetMissing] without the pack. */
    suspend fun grammarPoints(): List<GrammarPoint> = emptyList()

    /** The lessons that belong to no HSK level (HSK-104), by title. */
    suspend fun grammarBeyondHsk(): List<GrammarLessonRef> = emptyList()

    /** The lessons about [entry]'s word (ENT-127); reads nothing unless [EntryDetail.grammarKeys] says there are some. */
    suspend fun grammarOf(entry: EntryDetail): List<GrammarLessonRef> = emptyList()

    /** One lesson with its text, or null when [id] names none; throws [DictError.AssetMissing] without the pack. */
    suspend fun grammarLesson(id: String): GrammarLesson? = null

    /** This dictionary's entry for a word of a lesson, in its text or in an example sentence, or null when it has none. */
    suspend fun grammarWordId(word: GrammarRun.Word): Int? = null

    // ---- HSK (docs/06) ----

    suspend fun hskLevels(): List<HskLevelInfo>

    /** Word cards of the levels in [levels] (1..7), ordered by level and reading. Includes bracketed levels. */
    suspend fun hsk(levels: IntRange, script: Script): List<HskCard>

    /** The words of HSK [level] as flashcards take them (CARD-003): the most used first. */
    suspend fun hskByUse(level: Int): List<com.szdict.core.user.NewWord> = emptyList()

    /**
     * The most used words, in HSK or not (CARD-003). The list they come from counts film subtitles, so it also has names,
     * and pairs of words like 一个 and 看到: those are left out, and single characters unless HSK lists them as words.
     */
    suspend fun commonWords(): List<com.szdict.core.user.NewWord> = emptyList()

    /** Recognition characters of the levels in [levels], in storage order (HSK-098). */
    suspend fun hskChars(levels: IntRange, script: Script): List<HskCharCard>

    // ---- Handwriting / OCR helpers (HW-032) ----

    /**
     * Candidates in recogniser order (best first): drops those containing any character absent from
     * the dataset (including non-Hanzi, but not single digits). The rest keep their order; they are not
     * re-ranked by frequency (HW-032).
     */
    suspend fun filterHandwritingCandidates(raw: List<String>): List<String>

    /**
     * Same as [filterHandwritingCandidates] for candidates carrying recogniser scores: highest first.
     */
    suspend fun rankHandwritingCandidates(raw: List<ScoredText>): List<ScoredText>

    /**
     * The OCR alternatives of one position that are dataset characters, in the recogniser's order (best
     * score first). Not re-ranked by frequency: over 1,759 misread characters of labelled
     * photos that moved the right one back three times as often as forward.
     */
    suspend fun characterAlternatives(alternatives: List<ScoredText>): List<ScoredText>

    /**
     * Words with the sound of the word from [start] to [end] of [text], tones aside, that could stand
     * in its place, best first by how well the sentence reads with them (VOICE-044). Simplified, as speech
     * recognition writes; without the word itself. Empty for a word nothing else sounds like.
     */
    suspend fun soundAlikes(text: String, start: Int, end: Int, limit: Int = 8): List<String>

    /**
     * The words of [text], as ranges of it, that may have been misheard (VOICE-045): short ones in whose
     * place one of the [soundAlikes] reads clearly better.
     */
    suspend fun doubtfulWords(text: String): List<IntRange>

    /** Releases the dataset handles. Further calls fail with [DictError.DatasetUnavailable]. */
    fun close()
}

/** Opens datasets. No "load the dictionary" phase: a file open plus a metadata read (ARCH-131). */
object DictionaryFactory {
    /** Schema version this build reads (DATA-003); the previous version 1 is still read. */
    const val SUPPORTED_SCHEMA_VERSION: Int = 3

    /**
     * Opens `<datasetDir>/<mode>.db` read-only, plus `<mode>-lm.db` and `packs/…` when present.
     * Throws [DictException] with [DictError.DatasetUnavailable] or [DictError.SchemaMismatch].
     */
    suspend fun open(datasetDir: String, mode: DictMode): Dictionary =
        com.szdict.core.domain.openDictionary(datasetDir, mode)
}
