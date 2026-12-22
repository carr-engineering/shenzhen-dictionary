package com.szdict.app.feature.entry

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.core.api.AppearsInItem
import com.szdict.core.api.AppearsInPage
import com.szdict.core.api.CharacterParts
import com.szdict.core.api.PartNode
import kotlin.coroutines.cancellation.CancellationException

/** Parts read state of the DICT tab's Parts section. */
internal sealed interface PartsLoad {
    data object Loading : PartsLoad
    /** The decomposition pack is absent or could not be fetched (Web offline): the section says so. */
    data object Unavailable : PartsLoad
    data class Ready(val characters: List<CharacterParts>) : PartsLoad
}

/** "Appears in" of one character: the pages loaded so far (first page, then "show more"). */
@Stable
internal class AppearsInSection(val character: String) {
    var loaded by mutableStateOf(false)
        internal set
    var unavailable by mutableStateOf(false)
        internal set
    var total by mutableStateOf(0)
        internal set
    var loadingMore by mutableStateOf(false)
        internal set
    val items = mutableStateListOf<AppearsInItem>()
    val hasMore: Boolean get() = loaded && items.size < total
    val remaining: Int get() = (total - items.size).coerceAtLeast(0)

    internal fun append(page: AppearsInPage) {
        total = page.total
        val seen = items.mapTo(HashSet()) { it.character }
        page.items.forEach { if (seen.add(it.character)) items += it }
        // A short page past the end (data changed underneath) ends the list.
        if (page.items.isEmpty()) total = items.size
        loaded = true
    }
}

/**
 * State of one route's Parts section (end of the DICT tab): the decomposition of every listed
 * character, the expanded parts (`character/path` keys, level by level) and each character's
 * "Appears in" pages. Read only once the section is shown, never as part of the entry read, so
 * senses and examples never wait for it. Kept for the route's life by [PartsStates] so coming back
 * from a nested entry shows it at once.
 */
@Stable
internal class PartsState(
    val characters: List<String>,
    private val loadParts: suspend (List<String>) -> List<CharacterParts>,
    private val loadAppears: suspend (character: String, offset: Int, limit: Int) -> AppearsInPage,
    private val pageSize: Int = PAGE_SIZE,
    private val loadRadical: suspend (String, Int, Int) -> AppearsInPage = loadAppears,
) {
    val explorers = characters.associateWith(::ExplorerState)
    var made by mutableStateOf<PartsLoad>(PartsLoad.Loading)
        private set
    val appears: Map<String, AppearsInSection> = characters.associateWith { AppearsInSection(it) }
    private val radicals = characters.associateWith { AppearsInSection(it) }
    private var byRadical by mutableStateOf<Set<String>>(emptySet())

    fun showingRadical(character: String) = character in byRadical
    fun results(character: String) = if (showingRadical(character)) radicals[character] else appears[character]

    suspend fun selectRadical(character: String, selected: Boolean) {
        byRadical = if (selected) byRadical + character else byRadical - character
        val section = results(character) ?: return
        if (!section.loaded && !section.loadingMore) fetch(section)
    }

    var expanded by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Reads the trees once; failures leave the section with an "unavailable" note (GLB-035). */
    private var partsLoading = false

    suspend fun ensureParts() {
        if (made !is PartsLoad.Loading || partsLoading) return
        partsLoading = true
        made = try {
            PartsLoad.Ready(loadParts(characters))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PartsLoad.Unavailable
        } finally {
            partsLoading = false
        }
    }

    /** First page of [character]'s "Appears in", once. */
    suspend fun ensureAppears(character: String) {
        val section = appears[character] ?: return
        if (section.loaded || section.unavailable || section.loadingMore) return
        fetch(section)
    }

    suspend fun loadMore(character: String) {
        val section = results(character) ?: return
        if (!section.hasMore || section.loadingMore) return
        fetch(section)
    }

    private suspend fun fetch(section: AppearsInSection) {
        section.loadingMore = true
        try {
            val load = if (section === radicals[section.character]) loadRadical else loadAppears
            section.unavailable = false
            section.append(load(section.character, section.items.size, pageSize))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!section.loaded) section.unavailable = true
        } finally {
            section.loadingMore = false
        }
    }

    fun isExpanded(character: String, node: PartNode): Boolean = partKey(character, node) in expanded

    fun toggle(character: String, node: PartNode) {
        if (node.children.isEmpty()) return
        val key = partKey(character, node)
        // Collapsing a part also forgets what was open beneath it, so it reopens one level deep.
        expanded = if (key in expanded) expanded.filterTo(LinkedHashSet()) { it != key && !it.startsWith("$key.") } else expanded + key
    }

    companion object {
        const val PAGE_SIZE = 30

        fun partKey(character: String, node: PartNode): String = character + "/" + node.node.path.joinToString(".")
    }
}

/**
 * Whether the DICT tab ends with a Parts section: only when the displayed headword has Hanzi
 * ([characters] is the entry's distinct Hanzi; a Latin-only headword has none).
 */
internal fun hasPartsSection(characters: List<String>): Boolean = characters.isNotEmpty()

/** Route-scoped Parts states, bounded like [EntryRouteCache]; main-thread only. */
internal object PartsStates {
    private const val MAX = 12
    private val states = LinkedHashMap<EntryDerived, PartsState>()

    fun of(derived: EntryDerived, create: () -> PartsState): PartsState {
        states.remove(derived)?.let { states[derived] = it; return it }
        val created = create()
        states[derived] = created
        while (states.size > MAX) states.remove(states.keys.first())
        return created
    }
}

// ---- Place in the DICT list and navigation chips (pure, tested) ----

/** One block per character: its focus card and its "Appears in" items. */
internal enum class PartsSection { HEAD, APPEARS_IN }

/**
 * The Parts section is the end of the DICT list ([dictTabItems]): after the senses and Examples
 * items come the `PARTS` label, the chip row (a sticky header: it scrolls in with the section and
 * then stays at the top of the list, which the section ends) and the character blocks.
 */
internal object PartsLayout {
    const val SENSES_INDEX = 0
    const val GRAMMAR_INDEX = 1
    const val EXAMPLES_INDEX = 2
    const val LABEL_INDEX = 3
    /** The chip row's item (a sticky header, a hairline when there is no row). */
    const val NAV_INDEX = 4

    /**
     * Items each character adds after its "Appears in" block: one per row of tiles, then its end
     * (the "Show more" toggle and the divider). Rows are separate items so only the visible ones
     * are composed and measured (PERF-063).
     */
    fun extraItems(tiles: Int, columns: Int): Int = (tiles + columns - 1) / columns + 1

    private fun startOf(characterIndex: Int, extras: List<Int>): Int {
        var index = NAV_INDEX + 1
        for (c in 0 until characterIndex) index += PartsSection.entries.size + extras.getOrElse(c) { 1 }
        return index
    }

    /** List index of a character's section; [extras] holds [extraItems] per character. */
    fun itemIndex(characterIndex: Int, section: PartsSection, extras: List<Int>): Int =
        startOf(characterIndex, extras) + section.ordinal

    /**
     * The (character index, section) shown under the chip row for the first item below it; above
     * the blocks, the first. A character's tile rows and end belong to its "Appears in".
     */
    fun at(firstVisible: Int, extras: List<Int>): Pair<Int, PartsSection> {
        val characters = extras.size
        if (characters == 0 || firstVisible <= NAV_INDEX) return 0 to PartsSection.HEAD
        var start = NAV_INDEX + 1
        for (c in 0 until characters) {
            val end = start + PartsSection.entries.size + extras[c]
            if (firstVisible < end) {
                val offset = firstVisible - start
                return c to PartsSection.entries[offset.coerceAtMost(PartsSection.entries.lastIndex)]
            }
            start = end
        }
        return characters - 1 to PartsSection.APPEARS_IN
    }

    /** The chip row is stuck at the top of the list (content passes beneath it) once its own place has scrolled under. */
    fun isStuck(firstVisibleIndex: Int, firstVisibleOffset: Int): Boolean =
        firstVisibleIndex > NAV_INDEX || (firstVisibleIndex == NAV_INDEX && firstVisibleOffset > 0)

    fun key(characterIndex: Int, section: PartsSection): String = "parts-${section.name.lowercase()}-$characterIndex"

    /**
     * The chip row: one chip per (character, section) worth jumping to — Parts for a character
     * with parts, "Appears in" for one used in other characters — in reading order. Fewer than two
     * chips means no row at all.
     */
    fun chips(hasMadeOf: List<Boolean>, hasAppearsIn: List<Boolean>): List<PartsChip> = buildList {
        for (i in hasMadeOf.indices) {
            if (hasMadeOf[i]) add(PartsChip(i, PartsSection.HEAD))
            if (hasAppearsIn.getOrElse(i) { false }) add(PartsChip(i, PartsSection.APPEARS_IN))
        }
    }

    /** The chip of the block at the top of the list (a heading counts as its Parts): the last chip at or before it. */
    fun selectedChip(chips: List<PartsChip>, at: Pair<Int, PartsSection>): Int {
        fun order(c: Int, s: PartsSection) = c * 2 + if (s == PartsSection.APPEARS_IN) 1 else 0
        val here = order(at.first, at.second)
        return chips.indexOfLast { order(it.character, it.section) <= here }.coerceAtLeast(0)
    }

    /** DICT list item a chip scrolls to (just under the stuck row): a Parts chip brings its character's heading. */
    fun chipTarget(chip: PartsChip, extras: List<Int>): Int =
        itemIndex(chip.character, chip.section, extras)
}

/** One chip of the Parts chip row ([PartsLayout.chips]). */
internal data class PartsChip(val character: Int, val section: PartsSection)
