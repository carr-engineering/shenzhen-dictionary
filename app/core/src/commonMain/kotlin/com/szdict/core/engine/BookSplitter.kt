package com.szdict.core.engine

import com.szdict.core.api.WordSplitter
import com.szdict.core.store.BigramBlock
import com.szdict.core.store.DictionaryStore
import com.szdict.core.store.FLAG_SEGMENTABLE
import com.szdict.core.store.FLAG_UNIHAN
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Cuts running text into the same words as [Segmenter.analyse] in Hanzi mode with the language model, and does nothing
 * else (TXT-145). The analysis of a passage asks the database about every few characters it could be made of; for a whole
 * novel that is millions of questions. Here the spellings (a trie), their model words and the word pairs are read once,
 * about 15 MB, and kept as long as the splitter is.
 */
internal class BookSplitter private constructor(private val words: WordTrie, private val pairs: Array<BigramBlock?>, private val maxLen: Int, private val choice: WordChoice?) : WordSplitter {
    // The run being cut: its characters, where they are in the text, and the first hypothesis that ends before each.
    private var cps = IntArray(256)
    private var offsets = IntArray(257)
    private var first = IntArray(257)

    // Hypotheses: the best way to each position for every last word, linked by position.
    private var score = DoubleArray(1024)
    private var word = IntArray(1024)
    private var length = IntArray(1024) // negative for a character the dictionary does not have
    private var before = IntArray(1024)
    private var next = IntArray(1024)
    private var used = 0

    // The words that begin at the current position.
    private val edgeWord = IntArray(2 * maxLen + 2)
    private val edgeUnigram = DoubleArray(2 * maxLen + 2)
    private val edgeLength = IntArray(2 * maxLen + 2)
    private var edges = 0

    override val chooses: Boolean get() = choice != null

    private class Cut(val start: Int, val end: Int, val matched: Boolean) { var entries: List<Int> = emptyList() }
    /** The entries of each choice, once: a list is made for the first time it is met. */
    private val lists = HashMap<Long, List<Int>>()

    override fun split(text: String, word: (start: Int, end: Int, matched: Boolean, entries: List<Int>) -> Unit) {
        if (choice == null) return cut(text) { start, end, matched -> word(start, end, matched, emptyList()) }
        val cuts = ArrayList<Cut>()
        var asked = false
        cut(text) { start, end, matched ->
            cuts += Cut(start, end, matched)
            if (matched && !asked) asked = choice.asks(text.substring(start, end))
        }
        if (asked) choose(choice, text, cuts)
        for (c in cuts) word(c.start, c.end, c.matched, c.entries)
    }

    /** As [Segmenter] does it: one sentence at a time, and a word on its own keeps its usual meaning. */
    private fun choose(choice: WordChoice, text: String, cuts: List<Cut>) {
        val cps = text.cps()
        var next = 0
        // Where a sentence begins in code units, for the cuts are counted in those.
        var unit = 0
        for ((from, to) in Segmenter.sentences(cps)) {
            val first = next
            val pieces = ArrayList<WordChoice.Piece>()
            val begin = unit
            for (i in from until to) unit += cpLen(cps[i])
            var at = 0
            var place = begin
            while (next < cuts.size && cuts[next].start < unit) {
                val c = cuts[next++]
                while (place < c.start) place += cpLen(cps[from + at++])
                val start = at
                while (place < c.end) place += cpLen(cps[from + at++])
                pieces += WordChoice.Piece(start, at - start, c.matched)
            }
            if (pieces.size < 2) continue
            choice.choose(cps.copyOfRange(from, to), pieces).forEachIndexed { i, options ->
                val best = options?.first() ?: return@forEachIndexed
                cuts[first + i].entries = lists.getOrPut(best.entryIds[0] * 1000L + best.entryIds.size) { listOf(best.entryId) + best.entryIds.filter { it != best.entryId } }
            }
        }
    }

    private inline fun cut(text: String, word: (start: Int, end: Int, matched: Boolean) -> Unit) {
        var i = 0
        while (i < text.length) {
            var cp = text.codePointAtIndex(i)
            if (!isHanzi(cp)) { i += cpLen(cp); continue }
            var n = 0
            while (true) {
                if (n + 1 >= cps.size) { cps = cps.copyOf(n * 2 + 2); offsets = offsets.copyOf(n * 2 + 3); first = first.copyOf(n * 2 + 3) }
                cps[n] = cp
                offsets[n++] = i
                i += cpLen(cp)
                if (i >= text.length) break
                cp = text.codePointAtIndex(i)
                if (!isHanzi(cp)) break
            }
            offsets[n] = i
            run(n, word)
        }
    }

    private inline fun run(n: Int, emit: (Int, Int, Boolean) -> Unit) {
        first.fill(-1, 0, n + 1)
        used = 0
        reach(0, -1, 0, 0.0, -1)
        for (p in 0 until n) {
            var best = Double.NEGATIVE_INFINITY
            var h = first[p]
            while (h >= 0) { if (score[h] > best) best = score[h]; h = next[h] }
            wordsAt(p, n)
            h = first[p]
            while (h >= 0) {
                if (score[h] >= best - Segmenter.LATTICE_BEAM) {
                    val block = if (word[h] >= 0) pairs.getOrNull(word[h]) else null
                    for (e in 0 until edges) {
                        var lp = edgeUnigram[e]
                        if (block != null && edgeWord[e] >= 0) {
                            val pair = block.lookup(edgeWord[e])
                            lp = if (pair.isNaN()) block.backoff + edgeUnigram[e] else pair
                        }
                        val length = edgeLength[e]
                        reach(p + if (length < 0) -length else length, edgeWord[e], length, score[h] + lp + -Segmenter.wordPenalty, h)
                    }
                }
                h = next[h]
            }
        }
        // The best way to the end, turned round to run forwards through [before].
        var end = first[n]
        var h = next[end]
        while (h >= 0) {
            if (score[h] > score[end] || (score[h] == score[end] && firstLength(h) > firstLength(end))) end = h
            h = next[h]
        }
        var after = -1
        while (end >= 0) { val b = before[end]; before[end] = after; after = end; end = b }
        var at = 0
        h = before[after]
        while (h >= 0) {
            val from = at
            val known = length[h] > 0
            at += if (known) length[h] else -length[h]
            h = before[h]
            // Characters in a row that the dictionary does not have are one piece.
            while (!known && h >= 0 && length[h] < 0) { at -= length[h]; h = before[h] }
            emit(offsets[from], offsets[at], known)
        }
    }

    private fun firstLength(hypothesis: Int): Int {
        var h = hypothesis
        while (before[h] > 0) h = before[h]
        return if (length[h] < 0) -length[h] else length[h]
    }

    /** Keeps the better of two ways to [to] with the same last word; words the model does not know are all kept. */
    private fun reach(to: Int, last: Int, len: Int, total: Double, from: Int) {
        var h = if (last >= 0) first[to] else -1
        while (h >= 0 && word[h] != last) h = next[h]
        if (h < 0) {
            if (used == score.size) {
                val size = used * 2
                score = score.copyOf(size); word = word.copyOf(size); length = length.copyOf(size); before = before.copyOf(size); next = next.copyOf(size)
            }
            h = used++
            next[h] = first[to]
            first[to] = h
        } else if (total <= score[h]) return
        score[h] = total
        word[h] = last
        length[h] = len
        before[h] = from
    }

    private fun wordsAt(p: Int, n: Int) {
        edges = 0
        var node = 0
        for (len in 1..minOf(maxLen, n - p)) {
            if (node >= 0) node = words.child(node, cps[p + len - 1])
            if (node < 0 || !words.isWord(node)) {
                if (len == 1) edge(-1, Segmenter.UNKNOWN_SCORE, -1) else if (node < 0) return
                continue
            }
            val a = words.first[node]
            if (a < 0) edge(-1, Segmenter.UNKNOWN_SCORE * len, len)
            else {
                edge(a, words.unigram(words.firstScore[node]), len)
                val b = words.second[node]
                if (b >= 0) edge(b, words.unigram(words.secondScore[node]), len)
            }
        }
    }

    private fun edge(word: Int, unigram: Double, length: Int) {
        edgeWord[edges] = word
        edgeUnigram[edges] = unigram
        edgeLength[edges++] = length
    }

    companion object {
        private val LM_WAIT = 20.seconds

        /** Null when the dataset has no language model. On the Web the model comes a little later than the dictionary: it is waited for. */
        suspend fun open(store: DictionaryStore, choose: Boolean): BookSplitter? {
            if (!store.hasFrequency || !store.hasBigram) return null
            if (!store.lmReady() && store.lmExpected) withTimeoutOrNull(LM_WAIT) { store.lmGeneration.first { store.hasLm } }
            if (!store.hasLm) return null
            val maxLen = store.maxWordLen.coerceAtLeast(1)
            val flags = store.allEntryFlags()
            val model = store.allLmEntries(flags.size)
            val trie = WordTrie(store.unigramBook())
            store.eachHeadword { key, id ->
                if (id >= flags.size || key.length > maxLen * 2) return@eachHeadword
                val cps = key.cps()
                // A longer spelling counts when it is one the text may be cut into, a character always.
                if (cps.size !in 1..maxLen || (cps.size > 1 && flags[id].toInt() and FLAG_SEGMENTABLE == 0) || !cps.all(::isHanzi)) return@eachHeadword
                val known = flags[id].toInt() and FLAG_UNIHAN == 0
                trie.add(cps, if (known) model.words[id] else -1, model.unigrams[id])
            }
            return BookSplitter(trie, store.allBigramBlocks(), maxLen, if (choose) store.wordChoice() else null)
        }
    }
}

/** Every spelling, a character per step from the root (node 0), with up to two model words each (乾: 干 / 乾). */
internal class WordTrie(private val scores: DoubleArray) {
    // Open addressing: (node, character) to the next node; 0 is free, for no step leads to the root.
    private var keys = LongArray(1 shl 19)
    private var targets = IntArray(1 shl 19)
    private var bits = 19
    private var nodes = 1
    private var word = BooleanArray(1 shl 18)
    var first = IntArray(1 shl 18); private set
    var second = IntArray(1 shl 18); private set
    var firstScore = ByteArray(1 shl 18); private set
    var secondScore = ByteArray(1 shl 18); private set

    fun isWord(node: Int): Boolean = word[node]
    fun unigram(code: Byte): Double = scores[code.toInt() and 0xFF]

    /** The node [cp] leads to from [node], or -1. */
    fun child(node: Int, cp: Int): Int {
        val slot = slot(key(node, cp))
        return if (targets[slot] == 0) -1 else targets[slot]
    }

    private fun key(node: Int, cp: Int): Long = (node.toLong() shl 21) or cp.toLong()

    private fun slot(key: Long): Int {
        val mask = keys.size - 1
        var at = ((key * -0x61c8864680b583ebL) ushr (64 - bits)).toInt()
        while (targets[at] != 0 && keys[at] != key) at = (at + 1) and mask
        return at
    }

    fun add(cps: IntArray, model: Int, unigram: Byte) {
        var node = 0
        for (cp in cps) {
            val key = key(node, cp)
            val slot = slot(key)
            if (targets[slot] == 0) {
                keys[slot] = key
                targets[slot] = nodes
                node = nodes++
                if (node == word.size) {
                    val size = node * 2
                    word = word.copyOf(size); first = first.copyOf(size); second = second.copyOf(size); firstScore = firstScore.copyOf(size); secondScore = secondScore.copyOf(size)
                }
                if (nodes * 3L > keys.size * 2L) grow()
            } else node = targets[slot]
        }
        if (!word[node]) { word[node] = true; first[node] = -1; second[node] = -1 }
        if (model < 0 || model == first[node] || model == second[node]) return
        if (first[node] < 0) { first[node] = model; firstScore[node] = unigram } else if (second[node] < 0) { second[node] = model; secondScore[node] = unigram }
    }

    private fun grow() {
        val (oldKeys, oldTargets) = keys to targets
        bits++
        keys = LongArray(1 shl bits)
        targets = IntArray(1 shl bits)
        for (i in oldKeys.indices) if (oldTargets[i] != 0) { val slot = slot(oldKeys[i]); keys[slot] = oldKeys[i]; targets[slot] = oldTargets[i] }
    }
}
