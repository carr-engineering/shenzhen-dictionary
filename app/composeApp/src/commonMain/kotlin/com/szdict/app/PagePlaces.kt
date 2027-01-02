package com.szdict.app

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import com.szdict.app.feature.saved.SavedRow

/**
 * Which tab of a list page is open and where its lists stand. A page that lists things is hosted in one place while the window
 * has one pane and in another while it has two, and each host remembers for itself: turning the phone would show the tab
 * the other one was left on. So the page's visit keeps them, for both.
 */
internal class PagePlaces {
    var tab = 0
    private val lists = HashMap<Int, LazyListState>()
    val grid = LazyStaggeredGridState()
    /** What a saved list shows, so that it is as long at once in the other host and keeps its place. */
    var rows: List<SavedRow>? = null

    fun list(tab: Int = 0): LazyListState = lists.getOrPut(tab) { LazyListState() }
}
