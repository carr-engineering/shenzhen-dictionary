package com.szdict.app.feature.cards

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.feature.handwriting.HandwritingPlatform
import com.szdict.app.feature.pronunciation.practiceAvailable
import com.szdict.app.user.CardsDesk
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.EntryDetail
import com.szdict.core.api.Example
import com.szdict.core.user.AnswerWay
import com.szdict.core.user.Answered
import com.szdict.core.user.CardFront
import com.szdict.core.user.Deck
import com.szdict.core.user.DeckSettings
import com.szdict.core.user.Grade
import com.szdict.core.user.Round
import com.szdict.core.user.RoundCard
import com.szdict.core.user.ThenAlso
import com.szdict.core.user.UserChange
import com.szdict.core.user.UserWord
import com.szdict.core.user.answering
import com.szdict.core.user.typedReading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where a card stands: asked, its sound asked, right, missed, shown because it is new, or nothing left. */
enum class CardStep { ASK, SOUND, RIGHT, MISS, NEW, END }

/** What helps with a word that is said wrong again and again (CARD-015). */
enum class SayTip { NONE, TONES, SOUND }

/** What is practised after a mistake, in this order (CARD-013). */
enum class Fix { PICK, WRITE, SAY }

/** A message under the answer: an English key with what goes into it. */
class Near(val key: String, vararg val args: String)

/**
 * A round on screen (CARD-010). An answer is stored at once, with the round as it is after it, so that closing the app at
 * any time loses nothing; the card stays on screen until the user goes on.
 */
class CardRound(private val session: AppSession, private val desk: CardsDesk, val deckId: Long, val mode: DictMode, round: Round, private val cards: Map<String, EntryCard>, private val practice: Boolean = false) {
    var round by mutableStateOf(round)
        private set
    /** The card on screen, which may have left [round] already. */
    var current: RoundCard? by mutableStateOf(round.queue.firstOrNull())
        private set
    var step by mutableStateOf(CardStep.ASK)
        private set
    val deck: Deck? get() = desk.deck(deckId)
    val settings: DeckSettings get() = deck?.let(desk::settings) ?: DeckSettings()
    val card: EntryCard? get() = current?.let { cards[it.key] }
    fun cardOf(key: String): EntryCard? = cards[key]
    /** The first flashcard of a new word. */
    val isFirst: Boolean get() = current?.let { it.fresh && !it.shown } == true

    /** What the page of the word knows besides its card: part of speech and an example. */
    var detail: EntryDetail? by mutableStateOf(null)
        private set
    var example: Example? by mutableStateOf(null)
        private set
    private var words: List<UserWord> = emptyList()
    private var loading: Job? = null

    // ---- the answer being given ----

    var near: Near? by mutableStateOf(null)
    var typed by mutableStateOf("")
    /** One character for each box. */
    var boxes: List<String> by mutableStateOf(emptyList())
    var box by mutableStateOf(0)
    var sound by mutableStateOf("")
    private var soundTries = 0
    /** Tries to say this word that were not right, and the last of them, which a page that is drawn again does not count twice. */
    private var wrongSaid by mutableStateOf(0)
    private var lastWrong: Any? = null
    val tip: SayTip get() = when { wrongSaid >= TRIES_UNTIL_SOUND -> SayTip.SOUND; wrongSaid >= TRIES_UNTIL_TONES -> SayTip.TONES; else -> SayTip.NONE }
    fun saidWrong(take: Any) { if (take !== lastWrong) { lastWrong = take; wrongSaid++ } }
    /** What was answered instead, and what that means. */
    var given by mutableStateOf("")
        private set
    var givenMeaning: String? by mutableStateOf(null)
        private set
    /** The syllables whose tone was another one. */
    var toneNote: List<Int> by mutableStateOf(emptyList())
        private set
    /** What could be better in a word that was said right. */
    var hint: String? by mutableStateOf(null)
    /** Turning the card: its back is seen. */
    var turned by mutableStateOf(false)
    /** The user cannot speak now: not asked again in this round. */
    var mute by mutableStateOf(false)
    /** The way chosen for this round where the one of the settings does not do. */
    private var chosen: AnswerWay? by mutableStateOf(null)
    private var chosenSound: ThenAlso? by mutableStateOf(null)

    val canWrite: Boolean = HandwritingPlatform.of(session.env) != null
    /** A character alone is never judged by its sound: too little to hear. */
    val canSay: Boolean get() = !mute && session.practiceAvailable(mode) && (card?.reading?.syllables?.size ?: 0) in 2..8
    val ways: List<AnswerWay> get() = listOfNotNull(AnswerWay.WRITTEN.takeIf { canWrite }, AnswerWay.TYPED, AnswerWay.SAID.takeIf { canSay })
    val way: AnswerWay get() = (chosen ?: settings.way).let { w -> if (w == AnswerWay.TURNED || w in ways) w else ways.first() }
    fun chooseWay(way: AnswerWay) {
        chosen = way
        near = null
        desk.setAsking(deckId) { it.copy(way = way) }
    }
    /** How the sound is asked after writing: typed, or said where the app can listen. */
    val soundWay: ThenAlso get() = (chosenSound ?: settings.then).let { if (it == ThenAlso.SAY && canSay) ThenAlso.SAY else ThenAlso.PINYIN }
    fun chooseSoundWay(way: ThenAlso) { chosenSound = way; near = null }

    // ---- what the answer led to ----

    private var before: Round? = null
    private var answer: Answered? by mutableStateOf(null)
    /** The day the card comes back, once it is right. */
    val due: Int? get() = answer?.memory?.due ?: card?.takeIf { practice }?.let(::dueOf)
    val today: Int get() = round.day
    /** The first answer of a new word, which may have been known for long. */
    var mayBeKnown by mutableStateOf(false)
        private set
    /** The word was missed so often that it was put aside. */
    val wasPutAside: Boolean get() = answer?.aside == true

    /** What is practised now, and what has been. */
    var fix: Fix? by mutableStateOf(null)
        private set
    var fixed: Set<Fix> by mutableStateOf(emptySet())
        private set
    /** Of those, what was left out. */
    var skipped: Set<Fix> by mutableStateOf(emptySet())
        private set
    val fixes: List<Fix> get() {
        val s = settings
        return listOfNotNull(Fix.PICK.takeIf { s.pick && step != CardStep.NEW && others.isNotEmpty() }, Fix.WRITE.takeIf { s.write }, Fix.SAY.takeIf { s.say && !mute && session.practiceAvailable(mode) })
    }
    /** Words to pick from, with the right one among them. */
    var others: List<EntryCard> by mutableStateOf(emptyList())
        private set

    init { enter() }

    private fun enter() {
        loading?.cancel()
        near = null; typed = ""; sound = ""; soundTries = 0; wrongSaid = 0; given = ""; givenMeaning = null; toneNote = emptyList(); hint = null; turned = false
        fix = null; fixed = emptySet(); skipped = emptySet(); answer = null; before = null; mayBeKnown = false; detail = null; example = null; others = emptyList(); words = emptyList()
        val card = card
        emptyBoxes()
        step = when {
            card == null -> CardStep.END
            isFirst && settings.showsNew -> CardStep.NEW
            settings.front == CardFront.CHARACTERS && settings.way != AnswerWay.TURNED -> CardStep.SOUND
            else -> CardStep.ASK
        }
        if (card != null) loading = session.scope.launch {
            try {
                words = session.desk.words(mode, card.memberIds.ifEmpty { listOf(card.id) })
                val dictionary = session.dictionary(mode)
                detail = dictionary.entryOverview(card.id, session.settings.value.script(mode))
                example = dictionary.examples(card.id, session.settings.value.script(mode), limit = 5).items.minByOrNull { it.text.length }
                others = pick(card)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The card itself is enough to go on with.
            }
        }
    }

    /** Three other words of the same length, which could be meant as well. */
    private fun pick(card: EntryCard): List<EntryCard> {
        val near = cards.values.filter { it.id != card.id && it.headword != card.headword }.distinctBy { it.id }.shuffled().sortedBy { if (it.headword.length == card.headword.length) 0 else 1 }.take(3)
        return if (near.size < 3) emptyList() else (near + card).shuffled()
    }

    /** The answer, stored with the round after it. */
    private fun store(grade: Grade, after: (Round, Int) -> Round) {
        val deck = deck ?: return
        val was = round
        val card = card ?: return
        if (practice) { before = was; round = after(was, dueOf(card) ?: (was.day + 1)); return }
        storing = session.scope.launch {
            val words = words.ifEmpty { try { session.desk.words(mode, card.memberIds.ifEmpty { listOf(card.id) }) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() } }
            if (round !== was) return@launch
            // A word the dictionary no longer has: nothing to store, and nothing to ask again.
            if (words.isEmpty()) { round = was.without(was.queue.first().key); return@launch }
            val made = session.desk.data.answering(words, deck.id, desk.placeOf(words, deck), settings.schedule, grade, way, session.desk.clock(), was.day, settings.aside)
            before = was
            answer = made
            round = after(was, made.memory.due)
            session.desk.change(made.changes + keeping(deck))
        }
    }

    private var storing: Job? = null
    private fun dueOf(card: EntryCard): Int? = (card.memberIds + card.id).toSet().let { ids -> session.desk.data.cards.filter { it.memory != null && session.desk.entryOf(it.word) in ids }.minOfOrNull { it.memory!!.due } }

    private fun keeping(deck: Deck): List<UserChange> = if (practice) emptyList() else listOf(UserChange.PutDeck(deck.copy(round = round.encode())))

    /** Takes the answer back, and the round to where it was. */
    private fun takeBack() {
        round = before ?: return
        answer?.let { made -> session.desk.change(made.undo + (deck?.let(::keeping) ?: emptyList())) }
        answer = null
        before = null
    }

    // ---- answering ----

    /** "Check": also when too little was written, which it says (CARD-011). */
    fun check() {
        val card = card ?: return
        val text = if (way == AnswerWay.TYPED) typed.filter { !it.isWhitespace() } else boxes.joinToString("")
        val n = card.headword.length
        when {
            way == AnswerWay.TYPED && text.isNotEmpty() && text.none(::isHanzi) -> near = Near("Type the characters, not the pinyin")
            text.none(::isHanzi) -> near = Near(if (way == AnswerWay.TYPED) "Type the word first" else "Write the word first")
            way == AnswerWay.WRITTEN && tellsLength && boxes.any { it.isEmpty() } -> near = if (n == 2) Near("It has two characters") else Near("It has {0} characters", n.toString())
            isSpelling(text, card) -> knew()
            else -> session.scope.launch {
                // A word that means the same gets a hint; anything else is a mistake.
                val found = try { session.dictionary(mode).englishTerm(text, session.settings.value.script(mode)).exact } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                if (this@CardRound.card !== card || step != CardStep.ASK) return@launch
                if (found.any { meansTheSame(it, card) }) {
                    near = Near("{0} is close. This card wants another word", text)
                    clearAnswer()
                } else {
                    given = text
                    givenMeaning = found.firstOrNull()?.definitions?.firstOrNull()
                    missed()
                }
            }
        }
    }

    private fun isSpelling(text: String, card: EntryCard) = text == card.headword || text == card.simplified || text == card.traditional || words.any { text == it.simplified || text == it.traditional }

    private fun clearAnswer() { typed = ""; emptyBoxes() }

    /** A box for each character; letters and marks, as in T恤, are there already. */
    private fun emptyBoxes() {
        boxes = if (tellsLength) card?.headword.orEmpty().map { if (isHanzi(it)) "" else it.toString() } else listOf("")
        box = boxes.indexOfFirst { it.isEmpty() }.coerceAtLeast(0)
    }

    /** Whether the user may know how many characters the word has. Always where the app gives a part of it, as in T恤. */
    val tellsLength: Boolean get() = settings.length || card?.headword?.any { !isHanzi(it) } == true

    /** [text] in the [at]th box. Where the length stays untold, there is always one more box after the last character. */
    fun put(at: Int, text: String) {
        val now = boxes.mapIndexed { i, c -> if (i == at) text else c }
        if (tellsLength) { boxes = now; return }
        val core = now.dropLastWhile { it.isEmpty() }
        boxes = if (core.size < MOST_BOXES) core + "" else core
        box = box.coerceAtMost(boxes.lastIndex)
    }
    private fun isHanzi(c: Char) = c in '\u3400'..'\u9fff' || c in '\uf900'..'\ufaff' || c.isSurrogate() || c == '〇'

    /** The word was found; then comes how it sounds, if that is asked. */
    private fun knew() {
        near = null
        if (settings.then == ThenAlso.NOTHING || card?.noReading == true) right(Grade.GOOD)
        else step = CardStep.SOUND
    }

    fun checkSound() {
        val card = card ?: return
        if (sound.isBlank()) { near = Near(if (mode == DictMode.CANTONESE) "Type the jyutping first" else "Type the pinyin first"); return }
        val heard = typedReading(sound, card.reading.syllables, card.reading.tones, if (mode == DictMode.CANTONESE) 0 else 5)
        when {
            !heard.letters -> { soundTries++; near = if (soundTries == 1) Near("Not these letters. Try once more") else Near("It is {0}. Type it once", reading(card)) }
            settings.tones && heard.wrong.isNotEmpty() -> { soundTries++; near = Near("The letters are right, a tone is not") }
            settings.tones && heard.missing.isNotEmpty() -> near = Near(if (mode == DictMode.CANTONESE) "The letters are right. Add the tones, 1 to 6" else "The letters are right. Add the tones, 1 to 4")
            // The app had to show it: known by its characters only.
            else -> { toneNote = heard.wrong; right(if (soundTries > 1) Grade.HARD else Grade.GOOD) }
        }
    }

    /** "Show it": the word counts, but it comes back tomorrow. */
    fun showSound() = right(Grade.HARD)

    /** The word was said, and the app heard it right. Where the app had to say it first, it comes back tomorrow. */
    fun said() { if (step == CardStep.ASK || step == CardStep.SOUND) right(if (tip == SayTip.SOUND) Grade.HARD else Grade.GOOD) }

    fun right(grade: Grade) {
        near = null
        mayBeKnown = isFirst && grade == Grade.GOOD && !practice
        step = CardStep.RIGHT
        store(grade) { r, due -> r.right(due) }
        if (settings.play) play()
    }

    /** "I already knew this" (CARD-021): eight days instead of two. The tick stays as it is. */
    fun knewBefore() {
        mayBeKnown = false
        takeBack()
        store(Grade.EASY) { r, due -> r.right(due) }
    }

    /** "I don't know", or "It's new to me". */
    fun unsure() { if (isFirst) { step = CardStep.NEW; near = null; store(Grade.AGAIN) { r, _ -> r.later(missed = false, settings.returnsLast) } } else missed() }

    fun missed() {
        near = null
        step = CardStep.MISS
        store(Grade.AGAIN) { r, _ -> r.later(missed = true, settings.returnsLast) }
    }

    /** "I was right": a slip of the finger, not of the memory (CARD-014). */
    fun wasRight() {
        takeBack()
        given = ""
        fix = null
        // Turned or said, the word was known with its sound; the back of the card has shown the pinyin anyway.
        if (way == AnswerWay.TURNED || way == AnswerWay.SAID) right(Grade.GOOD) else knew()
    }

    // ---- after a mistake ----

    /** The next thing to practise, or the next card. */
    fun goOn() {
        fix?.let { fixed = fixed + it }
        wrongSaid = 0
        val next = if (step == CardStep.MISS || step == CardStep.NEW) fixes.firstOrNull { it !in fixed } else null
        if (next != null) fix = next else next()
    }
    fun skip() {
        if (fix == Fix.SAY) mute = true
        fix?.let { skipped = skipped + it }
        goOn()
    }

    private fun next() {
        // The answer is still on its way to the store.
        storing?.takeIf { it.isActive }?.let { s -> session.scope.launch { s.join(); next() }; return }
        // A new word that was only shown has no answer yet: it is asked two cards later.
        if (step == CardStep.NEW && before == null) {
            round = round.later(missed = false, settings.returnsLast)
            deck?.let { session.desk.change(keeping(it)) }
        }
        session.stopPlayback()
        current = round.queue.firstOrNull()
        enter()
    }

    // ---- the menu of the card ----

    /** "Remove from flashcards" (CARD-005). */
    fun remove() {
        val card = card ?: return
        val key = current?.key ?: return
        val own = words.mapTo(HashSet()) { it.key }
        val mine = session.desk.data.cards.filter { it.word.key in own }
        val was = round
        val back = desk.remove(mine)
        round = round.without(key)
        deck?.let { session.desk.change(keeping(it)) }
        answer = null
        current = round.queue.firstOrNull()
        enter()
        session.showNotice("{0} is out of the flashcards", listOf(card.headword), "Undo") {
            back()
            round = was
            deck?.let { session.desk.change(keeping(it)) }
            if (step == CardStep.END) { current = round.queue.firstOrNull(); enter() }
        }
    }

    fun play() { card?.let { c -> if (c.canPlayPronunciation && session.playing.value != c.id) session.play(c.id, c.audio, mode) } }

    fun close() { loading?.cancel(); session.stopPlayback() }

    companion object {
        const val TRIES_UNTIL_TONES = 3
        const val TRIES_UNTIL_SOUND = 5
        private const val MOST_BOXES = 8
        /** Words with the same first meaning, written alike: "to help" and "help (someone)". */
        internal fun meansTheSame(a: EntryCard, b: EntryCard): Boolean {
            fun parts(card: EntryCard) = card.definitions.take(2).flatMap { it.split(';', '/') }.map { it.lowercase().replace(Regex("\\([^)]*\\)"), "").trim().removePrefix("to ").removePrefix("a ").trim() }.filter { it.length > 1 }.toSet()
            return a.id != b.id && parts(a).any { it in parts(b) }
        }
        internal fun reading(card: EntryCard): String = card.reading.display
    }
}
