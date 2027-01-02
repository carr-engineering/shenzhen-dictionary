package com.szdict.core.engine

import com.szdict.core.api.PassageSegment
import com.szdict.core.store.DictionaryStore
import com.szdict.core.store.HeadHit
import com.szdict.core.store.Proj

/**
 * The words that sound like a word of a sentence and could stand in its place (VOICE-044): what
 * speech recognition may have confused. They are found by their reading without the tone and put in
 * order by how well the sentence reads with them.
 */
internal class SoundAlikes(private val store: DictionaryStore) {
    private class Candidate(val text: String, val sameTone: Boolean)

    /** [own]: how well the sentence reads as it is; [others]: with each other word, best first. */
    private class Ranking(val own: Double, val others: List<Pair<String, Double>>)

    suspend fun of(text: String, start: Int, end: Int, limit: Int): List<String> {
        val others = rank(text, start, end, CONSIDERED)?.others ?: return emptyList()
        val best = others.first().second
        return others.takeWhile { it.second > best - WORSE }.take(limit).map { it.first }
    }

    /**
     * Those of [words], the words of [text], that may have been misheard (VOICE-045). Longer words are
     * mostly right. Rare characters side by side are a name, which no sentence makes likely.
     */
    suspend fun doubtful(text: String, words: List<PassageSegment>): List<IntRange> {
        // Without the language model the common words would win everywhere.
        if (!store.hasBigram || !store.lmReady()) return emptyList()
        val singles = words.filter { it.length == 1 }.map { text.substring(it.start, it.end) }.distinct()
        val common = store.headwordExact(singles).filterValues { hits -> hits.any { !it.proj.isUnihan && it.proj.ulp != com.szdict.core.store.NO_ULP && it.proj.ulp >= COMMON } }.keys
        fun rare(w: PassageSegment) = w.length == 1 && text.substring(w.start, w.end) !in common
        val out = ArrayList<IntRange>()
        for ((i, w) in words.withIndex()) {
            if (!w.matched || w.length > 2) continue
            val named = rare(w) && (words.getOrNull(i - 1)?.let { it.end == w.start && rare(it) } == true || words.getOrNull(i + 1)?.let { it.start == w.end && rare(it) } == true)
            if (named) continue
            // The digits of a year or a number say nothing about one another.
            if (text[w.start] in DIGITS && (text.getOrNull(w.start - 1)?.let { it in DIGITS } == true || text.getOrNull(w.end)?.let { it in DIGITS } == true)) continue
            val ranking = rank(text, w.start, w.end, FEW) ?: continue
            if (ranking.others.first().second - ranking.own > DOUBT) out += w.start until w.end
        }
        return out
    }

    private suspend fun rank(text: String, start: Int, end: Int, considered: Int): Ranking? {
        if (start < 0 || end > text.length || start >= end) return null
        val word = text.substring(start, end)
        val length = word.cpCount()
        if (length > MAX_CHARACTERS || !word.cps().all { isHanzi(it) }) return null
        val own = store.headwordExact(listOf(word))[word].orEmpty().filter { !it.proj.isUnihan }.map { it.proj.id }.distinct()
        // Its readings, each with its tones; the syllables of an entry carry them as digits.
        val tones = HashMap<String, MutableSet<List<Int>>>()
        for (e in store.entries(own).values) {
            if (e.syllables.size != length) continue
            tones.getOrPut(e.syllables.joinToString(" ") { s -> s.lowercase().trimEnd { it.isDigit() } }) { HashSet() } += e.tones.asList()
        }
        if (tones.isEmpty()) return null
        val keys = tones.keys.toList()
        val found = LinkedHashMap<Int, Pair<Proj, Boolean>>()
        store.readings(keys.map { DictionaryStore.ReadSpec(it, null) }).forEachIndexed { i, hits ->
            for (h in hits) {
                // A reading of its own, not one noted beside another; a real word, not a mere Unicode character.
                if (h.alt != 0 || h.proj.isUnihan || h.proj.charCount != length) continue
                val same = h.tones?.map { it.toInt() } in tones.getValue(keys[i])
                if (found[h.proj.id]?.second != true) found[h.proj.id] = h.proj to same
            }
        }
        // The commonest are enough to choose from: a rare one would not win by its sentence.
        val common = found.entries.sortedByDescending { (_, v) -> v.first.ulp + if (v.second) TONE * 100 else 0.0 }.take(considered)
        val spelled = store.spellings(common.map { it.key })
        val candidates = common.mapNotNull { (id, v) -> spelled[id]?.second?.takeIf { it != word && it.cpCount() == length }?.let { Candidate(it, v.second) } }
            .groupBy { it.text }.map { (_, same) -> same.maxBy { it.sameTone } }
        if (candidates.isEmpty()) return null

        val before = text.substring(0, start).takeLastWhile { isHanzi(it.code) }.takeLast(CONTEXT)
        val after = text.substring(end).takeWhile { isHanzi(it.code) }.take(CONTEXT)
        val scores = likelihoods(candidates.map { before + it.text + after } + (before + word + after))
        return Ranking(
            scores.last() + TONE,
            candidates.mapIndexed { n, c -> c.text to scores[n] + if (c.sameTone) TONE else 0.0 }.sortedByDescending { it.second },
        )
    }

    /** How likely each of [texts] is, the best way of cutting it into words taken (TXT-012). */
    private suspend fun likelihoods(texts: List<String>): DoubleArray {
        val cps = texts.map { it.cps() }
        val longest = store.maxWordLen.coerceIn(1, 6)
        val keys = HashSet<String>()
        for (t in cps) for (i in t.indices) for (e in i + 1..minOf(t.size, i + longest)) keys += t.cpString(i, e)
        val hits = HashMap<String, List<HeadHit>>()
        for (part in keys.chunked(1500)) hits.putAll(store.headwordExact(part))
        if (!store.hasBigram || !store.lmReady()) return DoubleArray(texts.size) { unigrams(cps[it], hits, longest) }
        val words = store.lmEntries(hits.values.flatMapTo(HashSet()) { l -> l.filter { !it.proj.isUnihan }.map { it.proj.id } })
        val lefts = HashSet<Int>()
        val lattices = cps.map { t ->
            val edges = ArrayList<LatticeEdge>()
            for (i in t.indices) for (e in i + 1..minOf(t.size, i + longest)) {
                val known = hits[t.cpString(i, e)].orEmpty().filter { e - i == 1 || it.proj.segmentable }.mapNotNull { words[it.proj.id] }.filter { it.first >= 0 }.distinctBy { it.first }
                for ((id, unigram) in known) {
                    edges += LatticeEdge(i, e, id, unigram, -Segmenter.wordPenalty, edges.size)
                    if (e < t.size) lefts += id
                }
                if (known.isEmpty() && e - i == 1) edges += LatticeEdge(i, e, -1, Segmenter.UNKNOWN_SCORE, -Segmenter.wordPenalty, edges.size)
            }
            edges
        }
        val bigrams = store.bigramBlocks(lefts)
        return DoubleArray(texts.size) { LatticeDecoder.decode(cps[it].size + 1, lattices[it], bigrams, 1, Segmenter.LATTICE_BEAM).firstOrNull()?.score ?: Double.NEGATIVE_INFINITY }
    }

    private fun unigrams(t: IntArray, hits: Map<String, List<HeadHit>>, longest: Int): Double {
        val best = DoubleArray(t.size + 1) { Double.NEGATIVE_INFINITY }
        best[0] = 0.0
        for (i in t.indices) for (e in i + 1..minOf(t.size, i + longest)) {
            val ulp = hits[t.cpString(i, e)].orEmpty().filter { !it.proj.isUnihan && it.proj.ulp != com.szdict.core.store.NO_ULP }.maxOfOrNull { it.proj.ulp / 100.0 }
                ?: if (e - i == 1) Segmenter.UNKNOWN_SCORE else continue
            best[e] = maxOf(best[e], best[i] + ulp)
        }
        return best[t.size]
    }

    private companion object {
        const val MAX_CHARACTERS = 4
        const val CONSIDERED = 40
        const val FEW = 16
        /** By how much another word must read better for a word to be doubtful: 1 of 30 right words is, and 2 of 3 wrong ones. */
        const val DOUBT = 2.0
        const val DIGITS = "零〇一二两兩三四五六七八九十百千万萬亿億点點"
        /** A character at least this frequent as a word is no part of a name. */
        const val COMMON = -1000
        /** Characters of the sentence looked at on each side. */
        const val CONTEXT = 6
        /** What the same tone is worth against the likelihood of the sentence. */
        const val TONE = 2.0
        /** Candidates this much less likely than the best make no sense here. */
        const val WORSE = 12.0
    }
}
