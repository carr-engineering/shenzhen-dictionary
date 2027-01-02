package com.szdict.app.user

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import com.szdict.app.AppSession
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Script
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The cards of stored words, read as a list comes to them: a list may hold thousands. */
@Stable
internal class StoredCards(private val session: AppSession, private val mode: DictMode, private val script: Script) {
    private val cards = mutableStateMapOf<Int, EntryCard>()
    private val asked = HashSet<Int>()

    operator fun get(id: Int?): EntryCard? = id?.let(cards::get)

    /** Reads the card at [index] of [ids] and those around it, unless they are there or on their way. */
    fun need(ids: List<Int?>, index: Int) {
        val part = ids.subList(index / PART * PART, minOf(ids.size, index / PART * PART + PART)).filterNotNull().filter(asked::add)
        if (part.isEmpty()) return
        session.scope.launch {
            try {
                // A card stands for all its entries, and may come back under another of them.
                val read = session.dictionary(mode).entryCards(part, script)
                for (card in read) for (id in card.memberIds + card.id) if (id in asked) cards[id] = card
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                asked -= part.toSet()
            }
        }
    }

    private companion object { const val PART = 40 }
}

@Composable
internal fun rememberStoredCards(session: AppSession, mode: DictMode, script: Script): StoredCards =
    remember(session, mode, script, session.dataGeneration) { StoredCards(session, mode, script) }
