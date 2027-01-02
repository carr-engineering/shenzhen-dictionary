package com.szdict.app.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.WordsPage
import com.szdict.app.feature.books.BookCounter
import com.szdict.app.feature.books.BookReader
import com.szdict.app.feature.books.StudyWord
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.Chapter
import com.szdict.app.ui.kit.marked
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Script
import com.szdict.core.user.FinishedChapter
import com.szdict.core.user.Met
import com.szdict.core.user.UserChange
import com.szdict.core.user.UserWord
import com.szdict.core.user.finishing
import com.szdict.core.user.met
import com.szdict.core.user.undoing
import com.szdict.core.user.unread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A word of a finished chapter, with the card that shows it and the entries it stands for. */
class MetWord(val card: EntryCard, val words: List<UserWord>, val met: Met)

/** The words met while reading (KNOW-010…KNOW-013): a finished chapter gives each of its different words a point. */
class ReadingDesk(private val session: AppSession, private val desk: UserDesk) {
    /** What the last finished chapter meant. [undo] is null when it counted nothing, for it had been finished today. */
    class Done(val reader: BookReader, val chapter: Int, val words: List<MetWord>, val undo: (() -> Unit)?)

    var done by mutableStateOf<Done?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    private fun FinishedChapter.left() = desk.data.unread(text, mode, start, end, day)
    private fun chapterOf(reader: BookReader, index: Int): FinishedChapter? {
        val content = reader.content ?: return null
        return FinishedChapter(reader.book.mark, session.mode, content.starts[index], content.starts[index + 1], today())
    }

    /** Whether a chapter was read to its end: [BEFORE] today it may be marked as reread; [TODAY] it has counted already. */
    enum class Read { NOT, BEFORE, TODAY }
    fun readOf(reader: BookReader, index: Int): Read {
        val c = chapterOf(reader, index) ?: return Read.NOT
        return if (c.left().isEmpty()) Read.TODAY else if (desk.data.unread(c.text, c.mode, c.start, c.end, null).isEmpty()) Read.BEFORE else Read.NOT
    }

    /** Counts the words of the chapter and shows them. */
    fun finish(reader: BookReader, index: Int) {
        val content = reader.content ?: return
        val chapter = chapterOf(reader, index) ?: return
        if (busy || !desk.loaded) return
        busy = true
        session.scope.launch {
            try {
                val left = chapter.left()
                val part = content.chapters[index]
                val starts = part.starts
                // KNOW-011: what was read today in another division of the text is left out.
                val blocks = part.blocks.filterIndexed { b, _ -> left.isEmpty() || left.any { chapter.start + starts[b] in it } }
                val written = reader.book.source?.let { if (it.isSimplified) Script.SIMPLIFIED else Script.TRADITIONAL }
                val words = withContext(Dispatchers.Default) {
                    val counter = BookCounter(BookContent("", "", listOf(Chapter("", blocks))), session.dictionary(), written)
                    var counted = counter.advance()
                    while (!counted.finished) counted = counter.advance()
                    counted.whole.words.sortedBy { it.place }
                }
                val found = cards(chapter.mode, words)
                val before = desk.knowledge(chapter.mode)
                val changes = if (left.isEmpty()) emptyList() else desk.data.finishing(chapter, found.filter { it.first.size == 1 }.flatMap { it.second })
                val back = desk.data.undoing(changes)
                desk.change(changes)
                val after = desk.knowledge(chapter.mode)
                val rows = found.mapNotNull { (cards, entries) ->
                    val marks = cards.map { it.marked() }
                    val known = marks.any { before.verdict(it.words, it.level).known }
                    // KNOW-013: a spelling with several readings gets no point where nobody knows which one was read: in Cantonese, or without the model.
                    if (cards.size > 1 && !known) return@mapNotNull null
                    val m = marks[0]
                    MetWord(cards[0], entries, met(known, after.verdict(m.words, m.level).known, m.words.minOfOrNull(before::points) ?: 0))
                }
                done = Done(reader, index, rows, if (changes.isEmpty()) null else ({ desk.change(back) }))
                session.pushBookWords(reader.file, WordsPage.DONE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                session.showNotice("The words of this book could not be counted.")
            } finally {
                busy = false
            }
        }
    }

    /** For each word one card for every reading it may have here, and the entries behind them. Names and what the dictionary does not have are left out. */
    private suspend fun cards(mode: DictMode, words: List<StudyWord>): List<Pair<List<EntryCard>, List<UserWord>>> {
        val out = ArrayList<Pair<List<EntryCard>, List<UserWord>>>()
        for (part in words.filter { it.entryIds.isNotEmpty() }.chunked(150)) {
            val cards = HashMap<Int, EntryCard>()
            for (c in session.dictionary(mode).entryCards(part.flatMap { it.entryIds }.distinct(), session.settings.value.script(mode))) for (id in c.memberIds + c.id) cards.getOrPut(id) { c }
            for (w in part) {
                val own = w.entryIds.mapNotNull(cards::get).distinctBy { it.id }.filter { !it.isProperNoun && it.definitions.isNotEmpty() }
                if (own.isEmpty()) continue
                val readings = own.groupBy { it.reading.canonical.lowercase() }
                val entries = own.flatMap { c -> c.memberIds.ifEmpty { listOf(c.id) } }.distinct()
                out += readings.values.map { it.first() } to desk.words(mode, entries)
            }
        }
        // Two spellings of one word in the same chapter are one word.
        return out.distinctBy { it.first[0].id }
    }

    /** Takes the points of the chapter back. */
    fun undo() {
        val last = done ?: return
        last.undo?.invoke()
        done = null
    }
}
