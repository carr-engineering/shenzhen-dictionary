package com.szdict.app.feature.books

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import com.szdict.app.platform.runOnMain
import com.szdict.app.platform.toByteArray
import platform.Foundation.NSItemProvider
import platform.UniformTypeIdentifiers.UTTypeEPUB
import platform.UniformTypeIdentifiers.UTTypePlainText

/** The type to ask for and the ending of its file name; a piece of dragged text has no name and is no book. */
private fun NSItemProvider.book(): Pair<String, String>? {
    if (hasItemConformingToTypeIdentifier(UTTypeEPUB.identifier)) return UTTypeEPUB.identifier to "epub"
    if (suggestedName == null) return null
    markdownType?.identifier?.let { if (hasItemConformingToTypeIdentifier(it)) return it to "md" }
    return if (hasItemConformingToTypeIdentifier(UTTypePlainText.identifier)) UTTypePlainText.identifier to "txt" else null
}

@OptIn(ExperimentalComposeUiApi::class)
private fun DragAndDropEvent.books(): List<Pair<NSItemProvider, Pair<String, String>>> =
    items.mapNotNull { item -> item.itemProvider.book()?.let { item.itemProvider to it } }

/** TXT-123: files dragged from Files or another app in Split View. */
@Composable
internal actual fun Modifier.bookDropTarget(onHover: (Boolean) -> Unit, onDrop: (List<PickedFile>) -> Unit): Modifier {
    val hover by rememberUpdatedState(onHover)
    val drop by rememberUpdatedState(onDrop)
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = hover(event.books().isNotEmpty())
            override fun onExited(event: DragAndDropEvent) = hover(false)
            override fun onEnded(event: DragAndDropEvent) = hover(false)

            override fun onDrop(event: DragAndDropEvent): Boolean {
                hover(false)
                val books = event.books()
                val files = arrayOfNulls<PickedFile>(books.size)
                var left = books.size
                books.forEachIndexed { i, (provider, type) ->
                    val name = (provider.suggestedName ?: "book").let { if (it.endsWith("." + type.second, ignoreCase = true)) it else it + "." + type.second }
                    provider.loadDataRepresentationForTypeIdentifier(type.first) { data, _ ->
                        val file = data?.let { PickedFile(name, it.toByteArray()) }
                        runOnMain {
                            files[i] = file
                            if (--left == 0) drop(files.filterNotNull())
                        }
                    }
                }
                return books.isNotEmpty()
            }
        }
    }
    return dragAndDropTarget(shouldStartDragAndDrop = { true }, target = target)
}
