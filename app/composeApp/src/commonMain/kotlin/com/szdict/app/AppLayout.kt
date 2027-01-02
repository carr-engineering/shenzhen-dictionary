package com.szdict.app

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Primary navigation by window width (PROD-050): bottom bar, icon rail, or the rail with labels beside the icons. */
enum class NavigationStyle { BOTTOM_BAR, RAIL, EXPANDED_RAIL }

fun navigationStyle(windowWidth: Dp): NavigationStyle = when {
    windowWidth < 600.dp -> NavigationStyle.BOTTOM_BAR
    windowWidth < 1200.dp -> NavigationStyle.RAIL
    else -> NavigationStyle.EXPANDED_RAIL
}

/** The window is wide enough for a list and its detail side by side (GLB-125). */
fun fitsTwoPanes(windowWidth: Dp): Boolean = windowWidth >= TwoPaneMinWidth

/** Voice always uses a detail pane when it fits. OCR splits for an open entry in landscape. */
internal fun usesTwoPanes(
    width: Dp,
    height: Dp,
    destination: Destination,
    entryOpen: Boolean,
): Boolean = fitsTwoPanes(width) && when (destination) {
    Destination.OCR -> width > height && entryOpen
    Destination.SEARCH, Destination.READING, Destination.VOICE -> true
    Destination.CARDS, Destination.SETTINGS -> false
}

/**
 * What lies over what in a window, lowest first. Everything that is drawn beside the pages needs its place here:
 * without one it lies at the bottom, and a page hides it (TXT-040).
 */
internal object PageLayer {
    const val DESTINATION = 0f
    const val LIST = 1f
    const val WORD = 2f
    const val COVER = 3f
    /** Opened from a word of any page, so over all of them. */
    const val WORD_SHEET = 4f
}

/** The shelf reserved when a bottom word sheet first opens, limited by the available area. */
internal fun wordSheetPeekHeight(maxHeight: Dp): Dp = maxHeight.coerceIn(0.dp, 256.dp)

/** Narrowest window with the two-pane layout: a modern phone in landscape (long edge 760 dp and up) has it, a small one does not. */
val TwoPaneMinWidth: Dp = 760.dp

/** Widest either pane grows in the balanced list-detail layout. */
private val TwoPaneMaxWidth = 600.dp

/** Readable width of a single-pane page (GLB-067). */
val ReadablePaneWidth: Dp = 900.dp

/** Widest the OCR review grows: an image wants more room than text, but not a whole wide monitor. */
val ImagePaneMaxWidth: Dp = 1100.dp

/** Where the two panes sit in the content area: [start] of empty space, the list, a hairline, the detail. */
data class PaneLayout(val start: Dp, val list: Dp, val detail: Dp) {
    val detailStart: Dp get() = start + list + PaneDivider
}

val PaneDivider: Dp = 1.dp

/** Split the content evenly and centre the pair once both panes reach their width limit. */
fun paneLayout(contentWidth: Dp): PaneLayout {
    val available = (contentWidth - PaneDivider).coerceAtLeast(0.dp)
    val pane = minOf(available / 2, TwoPaneMaxWidth)
    return PaneLayout(start = available / 2 - pane, list = pane, detail = pane)
}

/** What stands where in a wide window with a list page open: [list], and [beside] it what was opened from it, if anything. */
data class ListPanes(val list: DetailRoute, val beside: DetailRoute?)

/**
 * The pages of [routes] to show side by side in a [wide] window (GLB-127): a list has the whole width until something is
 * opened from it. A radical opened from the radicals stands beside them, and moves over when one of its characters is opened.
 * Null without a list, in a narrow window and over a book: one page at a time.
 */
fun listPanes(routes: List<DetailRoute>, wide: Boolean): ListPanes? {
    val at = routes.indexOfLast { it.isList }
    if (!wide || at < 0 || routes.any { it.isBook }) return null
    val under = routes.getOrNull(at - 1)
    return when {
        at < routes.lastIndex -> ListPanes(routes[at], routes.last().takeIf { it.isWord })
        routes[at] is DetailRoute.RadicalCharacters && under is DetailRoute.Radicals -> ListPanes(under, routes[at])
        else -> ListPanes(routes[at], null)
    }
}

/**
 * The word the side pane of a destination holds: the last one of the pages before any list page. Those after a list page
 * stand beside that list instead. Null when there is none.
 */
internal fun destinationWord(routes: List<DetailRoute>): DetailRoute? {
    val list = routes.indexOfFirst { it.isList }
    return (if (list < 0) routes else routes.subList(0, list)).lastOrNull { it.isWord }
}

/**
 * How the detail host moves from one stack to the next (ENT-016); [NONE]: the window was turned or resized, nothing was opened.
 * [SHIFT_FORWARD] and [SHIFT_BACK]: the two panes move over by one place, the page that stood beside the list taking the list's
 * place (or the reverse), and what was opened from it coming in from (or leaving to) the right.
 */
enum class RouteMotion { FORWARD, BACK, FADE, NONE, SHIFT_FORWARD, SHIFT_BACK }

/**
 * Navigation inside the stack slides: forward when the route that was on top is still under the
 * new one, back when the new top was already there. In two-pane, a selection in the list — the
 * first one, another one, or closing the last — only cross-fades the side pane: nothing flies
 * across the list. Everything else keeps the single-pane slide.
 */
fun routeMotion(before: List<DetailRoute>, after: List<DetailRoute>, twoPane: Boolean): RouteMotion {
    val old = before.lastOrNull()
    val new = after.lastOrNull()
    fun beside(route: DetailRoute?) = route == null || route.isWord || route is DetailRoute.RadicalCharacters
    val sidePane = twoPane && beside(old) && beside(new)
    return when {
        old != null && new != null && old.key != new.key && after.any { it.key == old.key } -> RouteMotion.FORWARD
        new != null && old?.key != new.key && before.any { it.key == new.key } -> RouteMotion.BACK
        sidePane -> RouteMotion.FADE
        new == null -> RouteMotion.BACK
        else -> RouteMotion.FORWARD
    }
}

/** What a page knows of the side pane that may open beside it: the width it has while none is open, and whether one is open or opening. */
data class PageRoom(val restWidth: Dp, val sideOpen: Boolean)

val LocalPageRoom = compositionLocalOf { PageRoom(0.dp, false) }

/** A page at least this wide, with nothing beside it, shows its cards in two columns. */
val TwoColumnMinWidth: Dp = 560.dp
