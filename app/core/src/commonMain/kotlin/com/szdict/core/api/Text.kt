package com.szdict.core.api

/** Run definition for segmentation (TXT-011). Search uses FULL; Reading, OCR and Voice use HANZI. */
enum class SegmentationMode { HANZI, FULL }

/**
 * One segment of an analysed passage (TXT-010). Offsets are UTF-16 offsets into the passage text
 * (GLB-002). [matched] segments carry the entry chosen for them and its reading (for tone colouring
 * and ruby); unmatched text inside a run is an unmatched segment; text outside runs has no segment.
 */
data class PassageSegment(
    val start: Int,
    val length: Int,
    val matched: Boolean,
    val entryId: Int,
    val reading: Reading,
    /** True when the reading aligns one syllable per code point (GLB-066). */
    val toneColourable: Boolean,
    /**
     * How hard the word is (SET-030): its HSK level by reading, else the level of its hardest
     * character; 1–7, 7 being the 7–9 band. Null for a word with a character outside HSK.
     */
    val hskLevel: Int? = null,
    /** Whether [hskLevel] is that of the word itself, and not of its hardest character (KNOW-006). */
    val hskWord: Boolean = false,
    /**
     * Where the word has several dictionary entries: all of them with the probability the sentence gives them,
     * most probable first. Empty where there was nothing to choose or no model.
     */
    val options: List<EntryOption> = emptyList(),
    /** How probable [reading] is in this sentence (0 to 1): entries that sound the same count together. 1 where nothing was asked. */
    val readingProbability: Float = 1f,
) {
    val end: Int get() = start + length
}

/** Where the words of a text begin and end; [Dictionary.wordSplitter]. For one thread at a time. */
interface WordSplitter {
    /** Whether the sentence decides which of the words with one spelling is meant: then every word of the text has one reading. */
    val chooses: Boolean

    /**
     * Calls [word] for each piece of [text] in order; one that the dictionary does not have is not matched. [entries]: where the
     * sentence chose among several words, the entries of its choice, the one to show first; otherwise empty.
     */
    fun split(text: String, word: (start: Int, end: Int, matched: Boolean, entries: List<Int>) -> Unit)
}

/** Entries that stand for one reading and meaning of a word, and how probable it is in this sentence (0 to 1). */
data class EntryOption(val entryIds: List<Int>, val probability: Float)

/** The entries a spelling may stand for, the likeliest first, and the lowest of their levels ([PassageSegment.hskLevel]); null outside HSK. */
data class WordForms(
    val entryIds: List<Int>,
    val hskLevel: Int?,
    /** The level of the word itself; null when it is not a word of HSK. */
    val wordLevel: Int? = null,
)

/**
 * Immutable analysis of a text (ARCH-070, TXT-016/017): passed by value, never by engine-side id.
 * It records the dictionary [generation] and [mode] it was produced in; a span lookup against a
 * different generation returns an empty result (TXT-075).
 */
data class AnalysedPassage(
    val text: String,
    val mode: DictMode,
    val segmentation: SegmentationMode,
    val generation: Long,
    val segments: List<PassageSegment>,
    /** UTF-16 start offsets of every covered character (TXT-020), ascending — drives stepping (GLB-058). */
    val coveredOffsets: List<Int>,
    /**
     * Matched English spans of the Latin text (TXT-090): each a tap target per word with an amber
     * segment underline; their words' start offsets are in [coveredOffsets]. Empty without the
     * English pack.
     */
    val english: List<EnglishSegment> = emptyList(),
) {
    /** The English word containing [offset], or null (TXT-090). */
    fun englishWordAt(offset: Int): EnglishWord? {
        for (s in english) {
            if (offset < s.start || offset >= s.end) continue
            return s.words.firstOrNull { offset >= it.start && offset < it.end }
        }
        return null
    }

    /** The English segment containing [offset], or null. */
    fun englishSegmentAt(offset: Int): EnglishSegment? = english.firstOrNull { offset >= it.start && offset < it.end }

    fun isCovered(offset: Int): Boolean = coveredOffsets.binarySearch(normaliseOffset(offset)) >= 0

    /** Segment containing [offset], or null. */
    fun segmentAt(offset: Int): PassageSegment? {
        var lo = 0
        var hi = segments.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val s = segments[mid]
            when {
                offset < s.start -> hi = mid - 1
                offset >= s.end -> lo = mid + 1
                else -> return s
            }
        }
        return null
    }

    /** Nearest covered character before / after [offset] (TXT-033, TXT-070), or null. */
    fun previousCovered(offset: Int): Int? {
        val i = coveredOffsets.binarySearch(normaliseOffset(offset))
        val idx = if (i >= 0) i - 1 else -i - 2
        return coveredOffsets.getOrNull(idx)
    }

    fun nextCovered(offset: Int): Int? {
        val i = coveredOffsets.binarySearch(normaliseOffset(offset))
        val idx = if (i >= 0) i + 1 else -i - 1
        return coveredOffsets.getOrNull(idx)
    }

    /**
     * A tap inside a surrogate pair normalises to the start of the code point (GLB-002); a tap in a
     * matched English word to the start of that word (TXT-090: each word is one tap target).
     */
    fun normaliseOffset(offset: Int): Int {
        if (english.isNotEmpty()) englishWordAt(offset)?.let { return it.start }
        return if (offset in 1 until text.length && text[offset].isLowSurrogate() && text[offset - 1].isHighSurrogate()) offset - 1 else offset
    }

    companion object {
        fun empty(text: String, mode: DictMode, segmentation: SegmentationMode, generation: Long) =
            AnalysedPassage(text, mode, segmentation, generation, emptyList(), emptyList())
    }
}

/** Header variant of the word-candidate sheet (TXT-020…023). */
enum class SpanKind {
    /** `Words at 「X」` */
    WORDS_AT,

    /** `「X」 appears in` */
    APPEARS_IN,

    /** `At 「X」` — not part of a run, or nothing found: body `No dictionary entry`. */
    NONE,

    /** `Words at “seat”` — an English word (TXT-091): [SpanCandidates.english] lists its headwords. */
    ENGLISH,
}

/** One sheet row: a word covering the tapped character. Offsets are UTF-16 into the passage text. */
data class SpanCandidate(
    val start: Int,
    val length: Int,
    val card: EntryCard,
    /** The segment the segmenter chose for this position (TXT-021 item 1). */
    val isDefault: Boolean,
)

data class SpanCandidates(
    val kind: SpanKind,
    /** The tapped character (one code point), or empty when the offset is out of range. */
    val character: String,
    /** Normalised UTF-16 offset of the tapped character. */
    val offset: Int,
    val candidates: List<SpanCandidate>,
    val previousCovered: Int?,
    val nextCovered: Int?,
    /** [SpanKind.ENGLISH]: the headwords covering the tapped word, longest first (TXT-091). */
    val english: List<EnglishCard> = emptyList(),
    /** [SpanKind.ENGLISH]: the tapped word as written, and its UTF-16 range. */
    val englishWord: String = "",
    val englishLength: Int = 0,
) {
    companion object {
        fun none(character: String = "", offset: Int = 0) = SpanCandidates(SpanKind.NONE, character, offset, emptyList(), null, null)
    }
}

// ---- HSK (docs/06) ----

/** Level 7 is the 7-9 band. [wordCount] counts all assignments to the level, as shown in the header (HSK-021). */
data class HskLevelInfo(val level: Int, val wordCount: Int, val cardCount: Int, val charCount: Int)

/**
 * One HSK grid card (HSK-022/026/027): [key] is unique and stable (from the dataset row id).
 * Homograph rows of one level linking to the same entry are merged into one card ([rowIds]).
 * Merge grouping is not applied to [card].
 */
data class HskCard(val key: Long, val level: Int, val rowIds: List<Int>, val card: EntryCard)

/** One recognition-character card (HSK-098). [card] carries no HSK levels (never a badge). */
data class HskCharCard(val character: String, val level: Int, val writing: Boolean, val card: EntryCard)
