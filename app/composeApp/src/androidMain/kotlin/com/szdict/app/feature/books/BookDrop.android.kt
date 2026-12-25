package com.szdict.app.feature.books

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal actual fun Modifier.bookDropTarget(onHover: (Boolean) -> Unit, onDrop: (List<PickedFile>) -> Unit): Modifier {
    val activity = LocalActivity.current ?: return this
    val scope = rememberCoroutineScope()
    val hover by rememberUpdatedState(onHover)
    val drop by rememberUpdatedState(onDrop)
    val target = remember(activity) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = hover(true)
            override fun onExited(event: DragAndDropEvent) = hover(false)
            override fun onEnded(event: DragAndDropEvent) = hover(false)

            override fun onDrop(event: DragAndDropEvent): Boolean {
                val drag = event.toAndroidDragEvent()
                val data = drag.clipData ?: return false
                val uris = (0 until data.itemCount).mapNotNull { data.getItemAt(it).uri }
                if (uris.isEmpty()) return false
                val permission = activity.requestDragAndDropPermissions(drag)
                scope.launch {
                    val files = uris.mapNotNull { readPickedFile(activity, it) }
                    permission?.release()
                    drop(files)
                }
                return true
            }
        }
    }
    return dragAndDropTarget(shouldStartDragAndDrop = { event ->
        event.toAndroidDragEvent().clipDescription?.let { d -> (0 until d.mimeTypeCount).any { !d.getMimeType(it).startsWith("text/vnd") } } == true
    }, target = target)
}
