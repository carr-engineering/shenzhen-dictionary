package com.szdict.core.domain

import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.EnglishCard
import com.szdict.core.api.EnglishContaining
import com.szdict.core.api.EnglishForm
import com.szdict.core.api.EnglishLine
import com.szdict.core.api.EnglishMarkers
import com.szdict.core.api.EnglishPart
import com.szdict.core.api.EnglishRedirect
import com.szdict.core.api.EnglishSegment
import com.szdict.core.api.EnglishWord
import com.szdict.core.api.EntryCard
import com.szdict.core.api.RowRef
import com.szdict.core.api.Script
import com.szdict.core.api.TermGroup
import com.szdict.core.api.TermLookup
import com.szdict.core.engine.Ranking
import com.szdict.core.engine.Segmenter
import com.szdict.core.engine.codePointAtIndex
import com.szdict.core.engine.cpLen
import com.szdict.core.engine.cps
import com.szdict.core.engine.cpString
import com.szdict.core.engine.isHanzi
import com.szdict.core.engine.normalizeNfkc
import com.szdict.core.store.DictionaryStore
import com.szdict.core.store.EnKeyHit
import com.szdict.core.store.EnRow

/**
 * English → Chinese lookup over `packs/english.db` (SRCH-024, TXT-090…, ENT-150…): exact headword and
 * form lookup, the Latin-run segmenter of passages, and the term sheet of a Chinese term.
 */
internal class EnglishIndex(private val store: DictionaryStore, private val cards: CardBuilder, private val cantonese: Boolean) {

    suspend fun available(): Boolean = store.english() != null

    // ------------------------------------------------------------------ exact lookup

    /**
     * Exact matches of [query] (SRCH-140): headwords spelled like the query (`en_key` kind 0, by
     * usefulness), then the headwords the query is an inflected form of (kind 1), each with the redirect
     * line that says how. A form whose lemma already heads a matching headword's card is left out
     * (`apples` shows its own card with `Plural of apple`, not a second `apple` card).
     */
    suspend fun lookup(query: String): List<EnglishCard> {
        val key = keyOf(query)
        if (key.isEmpty() || !hasLatinLetter(key)) return emptyList()
        val hits = store.englishKeys(listOf(key))[key].orEmpty()
        return cardsFor(listOf(key to hits), query)
    }

    /** Cards of the hits of each key, keys in the given order, cards distinct by id. */
    private suspend fun cardsFor(keyed: List<Pair<String, List<EnKeyHit>>>, typed: String? = null): List<EnglishCard> {
        if (keyed.all { it.second.isEmpty() }) return emptyList()
        val rows = store.englishRows(keyed.flatMap { k -> k.second.map { it.id } }.toSet())
        // Lemmas of headwords that are inflected forms (one batched key read, one row read).
        val lemmaKeys = rows.values.mapNotNull { it.lemma?.let(::keyOf) }.toSet()
        val lemmaHits = if (lemmaKeys.isEmpty()) emptyMap() else store.englishKeys(lemmaKeys)
        val lemmaIdOf = HashMap<String, Int>()
        for ((k, hs) in lemmaHits) hs.firstOrNull { it.kind == 0 }?.let { lemmaIdOf[k] = it.id }
        val lemmaRows = store.englishRows(lemmaIdOf.values.filter { it !in rows }.toSet()) + rows
        fun lemmaOf(row: EnRow): EnRow? = row.lemma?.let { lemmaIdOf[keyOf(it)] }?.let { lemmaRows[it] }?.takeIf { it.id != row.id }

        val out = ArrayList<EnglishCard>()
        val seen = HashSet<Int>()
        for ((key, hits) in keyed) {
            val heads = hits.filter { it.kind == 0 }.sortedBy { it.id }
            // ENT-152: a form that is also a headword with definitions of its own (`banked`) shows its
            // own card, then its lemma's card saying which form the query is; a form without
            // definitions of its own (`apples`) shows one card: "Plural of apple" over apple's lines.
            val lemmaCards = LinkedHashMap<Int, EnglishRedirect>()
            val borrowed = HashSet<Int>()
            for (h in heads) {
                val row = rows[h.id] ?: continue
                val lemma = lemmaOf(row)
                val ownLines = row.lines.isNotEmpty()
                if (seen.add(row.id)) out.add(card(row, lemma.takeIf { !ownLines }, null))
                if (lemma != null && !ownLines) borrowed += lemma.id
                if (lemma != null && ownLines) {
                    lemmaCards.getOrPut(lemma.id) { EnglishRedirect(EnglishRedirect.Kind.HAS_FORM, row.word, EnglishForm.parse(row.lemmaForms)) }
                }
            }
            for (f in hits.filter { it.kind == 1 }.sortedBy { it.id }) {
                if (f.id in lemmaCards || f.id in borrowed || heads.any { it.id == f.id }) continue
                val row = rows[f.id] ?: continue
                lemmaCards[f.id] = EnglishRedirect(EnglishRedirect.Kind.HAS_FORM, formWord(row, key, typed), EnglishForm.parse(f.form))
            }
            // The form codes of the key row win when the headword's own lemma forms are empty.
            for ((id, redirect) in lemmaCards) {
                val row = lemmaRows[id] ?: continue
                if (!seen.add(row.id)) continue
                val codes = hits.firstOrNull { it.kind == 1 && it.id == id }?.form
                val fixed = if (redirect.forms.isEmpty() && codes != null) redirect.copy(forms = EnglishForm.parse(codes)) else redirect
                out.add(card(row, null, fixed))
            }
        }
        return withinWords(out)
    }

    /** Key → ids of the last [containing] scan, so its next pages need none. */
    private var lastContaining: Pair<String, List<Int>>? = null

    /**
     * Headwords of several words that hold [word] as whole words (`hospital` → `general hospital`,
     * ENT-154), by usefulness; spellings with the same key (`seat-belt`, `seat belt`) count once.
     */
    suspend fun containing(word: String, offset: Int, limit: Int): EnglishContaining {
        val key = keyOf(word)
        if (key.isEmpty() || !hasLatinLetter(key)) return EnglishContaining(0, emptyList())
        val ids = lastContaining?.takeIf { it.first == key }?.second
            ?: store.englishContaining(key).also { if (it.isNotEmpty()) lastContaining = key to it }
        val page = ids.drop(offset).take(limit)
        if (page.isEmpty()) return EnglishContaining(ids.size, emptyList())
        // cardsFor may add lemma cards: only the phrases themselves belong here.
        val cards = cardsFor(page.map { it.toString() to listOf(EnKeyHit(it, 0, "")) }).associateBy { it.id }
        return EnglishContaining(ids.size, page.mapNotNull { cards[it] })
    }

    /** The form of [row] whose key is [key], as the source spells it; else the typed text. */
    private fun formWord(row: EnRow, key: String, typed: String?): String =
        parseForms(row.forms).firstOrNull { keyOf(it.second) == key }?.second ?: typed?.trim()?.takeIf { keyOf(it) == key } ?: key

    private fun card(row: EnRow, lemma: EnRow?, hasForm: EnglishRedirect?): EnglishCard {
        val borrowed = row.lines.isEmpty() && lemma != null
        val source = if (borrowed) lemma!! else row
        val redirect = hasForm ?: lemma?.let {
            EnglishRedirect(EnglishRedirect.Kind.FORM_OF, it.word, EnglishForm.parse(row.lemmaForms), ownLines = !borrowed)
        }
        val counter = IntArray(1)
        return EnglishCard(
            id = row.id,
            headword = row.word,
            ipa = row.phon?.takeIf { it.isNotBlank() },
            band = if (row.band > 0) row.band else lemma?.band ?: 0,
            lines = source.lines.map { parseLine(it, counter) },
            redirect = redirect,
            forms = parseForms(row.forms ?: if (borrowed) lemma?.forms else null),
            wordsWithin = emptyList(),
        )
    }

    /** Fills [EnglishCard.wordsWithin] of phrases: their words that are headwords (one batched read). */
    private suspend fun withinWords(list: List<EnglishCard>): List<EnglishCard> {
        val phrases = list.filter { ' ' in keyOf(it.headword) }
        if (phrases.isEmpty()) return list
        val words = phrases.flatMap { keyOf(it.headword).split(' ') }.toSet()
        val hits = store.englishKeys(words)
        return list.map { c ->
            if (c !in phrases) c else c.copy(wordsWithin = keyOf(c.headword).split(' ').distinct().filter { w -> hits[w].orEmpty().any { it.kind == 0 } })
        }
    }

    // ------------------------------------------------------------------ passages (TXT-090, TXT-091)

    /**
     * Adds the English segments of [passage]'s Latin words (TXT-090): longest exact headword (or form)
     * first, up to [MAX_PHRASE] words joined by spaces. A Latin word inside a matched Chinese segment
     * that also holds other text (卡拉OK) keeps its Chinese segment; a Chinese segment of Latin text
     * alone (`OK`) yields to an English one. The words of English segments become the covered offsets
     * of their text (one per word); unmatched Latin words are not covered.
     */
    suspend fun annotate(passage: AnalysedPassage): AnalysedPassage {
        if (passage.english.isNotEmpty()) return passage
        val text = passage.text
        val all = latinWords(text)
        if (all.isEmpty() || store.english() == null) return passage
        val eligible = all.filter { w ->
            val seg = passage.segmentAt(w.start)
            seg == null || !seg.matched || latinOnly(text, seg.start, seg.end)
        }
        if (eligible.isEmpty()) return passage
        val segments = segment(text, eligible)
        if (segments.isEmpty()) return passage
        fun inEnglish(start: Int, end: Int) = segments.any { start < it.end && end > it.start }
        val kept = passage.segments.filter { !inEnglish(it.start, it.end) }
        val covered = passage.coveredOffsets.filter { o -> eligible.none { o >= it.start && o < it.end } } +
            segments.flatMap { s -> s.words.map { it.start } }
        return passage.copy(segments = kept, coveredOffsets = covered.distinct().sorted(), english = segments)
    }

    /** Greedy longest-match segmentation of [words] (consecutive words joined by white space only). */
    suspend fun segment(text: String, words: List<EnglishWord>): List<EnglishSegment> {
        val spans = phraseSpans(text, words, 0 until words.size)
        val hits = store.englishKeys(spans.map { it.key }.toSet())
        val matched = spans.filter { hits[it.key].orEmpty().isNotEmpty() }.groupBy { it.from }
        val out = ArrayList<EnglishSegment>()
        var i = 0
        while (i < words.size) {
            val best = matched[i]?.maxByOrNull { it.to }
            if (best == null) { i++; continue }
            val ws = words.subList(best.from, best.to + 1)
            out.add(EnglishSegment(ws.first().start, ws.last().end - ws.first().start, best.key, ws.toList()))
            i = best.to + 1
        }
        return out
    }

    /**
     * The headwords at the English word under [offset] (TXT-091): every matched phrase covering the word,
     * longest first, then the single word; each key's cards in [lookup] order. Null when [offset] is
     * not on an English word of the passage.
     */
    suspend fun wordsAt(passage: AnalysedPassage, offset: Int): Pair<EnglishWord, List<EnglishCard>>? {
        val word = passage.englishWordAt(offset) ?: return null
        val text = passage.text
        val words = latinWords(text)
        val p = words.indexOfFirst { it.start == word.start }
        if (p < 0) return word to emptyList()
        val spans = phraseSpans(text, words, maxOf(0, p - MAX_PHRASE + 1)..minOf(words.lastIndex, p + MAX_PHRASE - 1))
            .filter { it.from <= p && it.to >= p }
        val hits = store.englishKeys(spans.map { it.key }.toSet())
        val ordered = spans.filter { hits[it.key].orEmpty().isNotEmpty() }
            .sortedWith(compareBy<Span>({ -(it.to - it.from) }, { it.from }))
            .map { it.key }.distinct()
        return word to cardsFor(ordered.map { it to hits[it].orEmpty() })
    }

    private class Span(val from: Int, val to: Int, val key: String)

    /** Phrases of up to [MAX_PHRASE] consecutive words of [range] whose gaps are white space only. */
    private fun phraseSpans(text: String, words: List<EnglishWord>, range: IntRange): List<Span> {
        val out = ArrayList<Span>()
        for (i in range) {
            val sb = StringBuilder()
            for (j in i..minOf(range.last, i + MAX_PHRASE - 1)) {
                if (j > i && text.substring(words[j - 1].end, words[j].start).any { !it.isWhitespace() }) break
                if (j > i) sb.append(' ')
                sb.append(text, words[j].start, words[j].end)
                val key = keyOf(sb.toString())
                if (key.isNotEmpty()) out.add(Span(i, j, key))
            }
        }
        return out
    }

    // ------------------------------------------------------------------ term sheet (ENT-155)

    /**
     * The normal Chinese lookup of [term] (ENT-155): every entry spelled exactly like it (all
     * readings), then per character the words that start there within the term, longest first.
     */
    suspend fun term(term: String, script: Script): TermLookup {
        val text = term.trim()
        val cps = text.cps()
        if (cps.isEmpty()) return TermLookup(term, emptyList(), emptyList())
        val n = minOf(cps.size, MAX_TERM)
        val subs = LinkedHashMap<String, String>()
        for (i in 0 until n) for (j in i + 1..n) {
            val s = cps.cpString(i, j)
            subs[s] = Segmenter.lookupKey(s)
        }
        val whole = cps.cpString(0, n)
        val hits = store.headwordExact(subs.values.toSet())
        val order = Ranking.projComparator(cantonese)
        fun ids(sub: String): List<Int> {
            val ps = hits[subs[sub] ?: sub].orEmpty().map { it.proj }.distinctBy { it.id }.sortedWith(order)
            return Ranking.dedupeMerged(ps, script) { it }.map { it.id }
        }
        val exactIds = ids(whole)
        val groupIds = ArrayList<Pair<String, List<Int>>>()
        if (n > 1) for (i in 0 until n) {
            if (!isHanzi(cps[i])) continue
            val here = ArrayList<Int>()
            for (j in n downTo i + 1) {
                if (i == 0 && j == n) continue
                ids(cps.cpString(i, j)).forEach { if (it !in here) here.add(it) }
            }
            if (here.isNotEmpty()) groupIds.add(cps.cpString(i, i + 1) to here)
        }
        val all = (exactIds + groupIds.flatMap { it.second }).distinct()
        val built = cards.build(all.map { RowRef(it) }, script).associateBy { it.id }
        fun cardsOf(list: List<Int>): List<EntryCard> = list.mapNotNull { built[it] }
        return TermLookup(term, cardsOf(exactIds), groupIds.map { TermGroup(it.first, cardsOf(it.second)) }.filter { it.cards.isNotEmpty() })
    }

    companion object {
        /** Longest phrase the segmenter tries (TXT-090). */
        const val MAX_PHRASE = 6
        private const val MAX_TERM = 12

        /** `en_key` normalisation (SCHEMA `packs/english.db`, Keys). */
        fun keyOf(raw: String): String {
            val t = normalizeNfkc(raw).lowercase()
            val sb = StringBuilder(t.length)
            var space = false
            var i = 0
            while (i < t.length) {
                var c = t[i]
                if (c == '’' || c == '`') c = '\''
                if (c == '-') {
                    // A run of hyphens between letters is a space.
                    var j = i
                    while (j < t.length && t[j] == '-') j++
                    val before = sb.lastOrNull()
                    val after = t.getOrNull(j)
                    if (before != null && before.isLetter() && after != null && after.isLetter()) {
                        space = true
                        i = j
                        continue
                    }
                }
                if (c.isWhitespace()) {
                    space = sb.isNotEmpty()
                } else {
                    if (space) sb.append(' ')
                    space = false
                    sb.append(c)
                }
                i++
            }
            return sb.toString()
        }

        private fun hasLatinLetter(s: String): Boolean = s.any { isLatinLetter(it) }

        fun isLatinLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || (c.code in 0xC0..0x24F && c.isLetter() && c != '×' && c != '÷')

        /** Latin words of [text] (TXT-090): letters, with `'` `’` `-` directly between two letters. */
        fun latinWords(text: String): List<EnglishWord> {
            val out = ArrayList<EnglishWord>()
            var i = 0
            while (i < text.length) {
                if (!isLatinLetter(text[i])) { i++; continue }
                val start = i
                var j = i + 1
                while (j < text.length) {
                    val c = text[j]
                    if (isLatinLetter(c)) { j++; continue }
                    if ((c == '\'' || c == '’' || c == '-') && j + 1 < text.length && isLatinLetter(text[j + 1])) { j += 2; continue }
                    break
                }
                // Letters glued to digits (iPhone12, 3D) are not English words.
                val glued = (start > 0 && text[start - 1].isDigit()) || (j < text.length && text[j].isDigit())
                if (!glued) out.add(EnglishWord(start, j - start))
                i = j
            }
            return out
        }

        private fun latinOnly(text: String, start: Int, end: Int): Boolean {
            var i = start
            while (i < end) {
                val cp = text.codePointAtIndex(i)
                if (!(cp < 0x10000 && (isLatinLetter(cp.toChar()) || cp.toChar() in "'’-" || cp.toChar().isWhitespace()))) return false
                i += cpLen(cp)
            }
            return true
        }

        /** `p:banked/d:banked/…` → (form, word) pairs. */
        fun parseForms(forms: String?): List<Pair<EnglishForm, String>> =
            forms.orEmpty().split('/').mapNotNull { f ->
                val c = f.indexOf(':')
                if (c != 1) null else EnglishForm.of(f[0])?.let { it to f.substring(2) }?.takeIf { it.second.isNotBlank() }
            }

        private fun hasHan(s: String): Boolean {
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAtIndex(i)
                if (isHanzi(cp)) return true
                i += cpLen(cp)
            }
            return false
        }

        private val TRAILING_NOTE = Regex("^(.*?)([（(][^（）()]*[）)])$")

        /**
         * One source line (SCHEMA Lines): leading markers, then terms split at `,` `，` `;` `；`. A
         * comma is shown as `、`, a semicolon as `；`; a trailing bracketed note stays plain text.
         */
        fun parseLine(line: String, counter: IntArray): EnglishLine {
            val parts = ArrayList<EnglishPart>()
            var rest = line.trim()
            while (true) {
                if (rest.startsWith("[")) {
                    val close = rest.indexOf(']')
                    if (close > 1) {
                        val raw = rest.substring(0, close + 1)
                        parts.add(EnglishPart.Marker(raw, EnglishMarkers.keyOf(raw)))
                        rest = rest.substring(close + 1).trimStart()
                        continue
                    }
                }
                val dot = rest.indexOf('.')
                if (dot in 1..7 && EnglishMarkers.isPos(rest.substring(0, dot + 1)) && (dot + 1 == rest.length || rest[dot + 1] == ' ' || !isLatinLetter(rest[dot + 1]))) {
                    val raw = rest.substring(0, dot + 1)
                    val key = EnglishMarkers.keyOf(raw)
                    if ((parts.lastOrNull() as? EnglishPart.Marker)?.key != key) parts.add(EnglishPart.Marker(raw, key))
                    rest = rest.substring(dot + 1).trimStart().removePrefix("&").trimStart()
                    continue
                }
                break
            }
            val sb = StringBuilder()
            fun flush() {
                val seg = sb.toString().trim()
                sb.clear()
                if (seg.isEmpty()) return
                val m = TRAILING_NOTE.find(seg)
                val head = m?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() && hasHan(it) } ?: seg
                val note = if (head === seg) null else m!!.groupValues[2]
                if (hasHan(head)) {
                    val lookup = head.filter { it !in "()（）[]【】…." }.trim()
                    parts.add(EnglishPart.Term(head, lookup.ifEmpty { head }, counter[0]++))
                } else parts.add(EnglishPart.Plain(head))
                note?.let { parts.add(EnglishPart.Plain(it)) }
            }
            var depth = 0
            for (c in rest) {
                when (c) {
                    '(', '（' -> { depth++; sb.append(c) }
                    ')', '）' -> { depth = maxOf(0, depth - 1); sb.append(c) }
                    ',', '，', ';', '；' -> if (depth > 0) sb.append(c) else {
                        flush()
                        parts.add(EnglishPart.Separator(if (c == ',' || c == '，') "、" else "；"))
                    }
                    else -> sb.append(c)
                }
            }
            flush()
            // No separator at either end or twice in a row.
            val clean = ArrayList<EnglishPart>()
            for (p in parts) {
                if (p is EnglishPart.Separator && (clean.isEmpty() || clean.last() is EnglishPart.Separator || clean.last() is EnglishPart.Marker)) continue
                clean.add(p)
            }
            while (clean.lastOrNull() is EnglishPart.Separator) clean.removeAt(clean.lastIndex)
            return EnglishLine(clean)
        }
    }
}
