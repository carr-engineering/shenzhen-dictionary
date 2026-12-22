package com.szdict.app.feature.entry

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun EntryShareButton(url: String, title: String, text: String?) {
    val controller = LocalUIViewController.current
    val scale = LocalDensity.current.density
    var anchor by remember { mutableStateOf(Rect.Zero) }
    SystemShareButton(
        Icons.Rounded.IosShare,
        modifier = Modifier.onGloballyPositioned { anchor = it.boundsInWindow() },
        onClick = {
            val link = NSURL.URLWithString(url) ?: return@SystemShareButton
            val items: List<Any> = if (text.isNullOrBlank()) listOf(link) else listOf(text, link)
            val sheet = UIActivityViewController(activityItems = items, applicationActivities = null)
            // On iPad (and a wide Duo) the sheet is a popover: it points at the button. Compose's window is the
            // controller's view, and a dp is a point.
            sheet.popoverPresentationController?.let { popover ->
                popover.sourceView = controller.view
                popover.sourceRect = CGRectMake(
                    (anchor.left / scale).toDouble(), (anchor.top / scale).toDouble(),
                    (anchor.width / scale).toDouble(), (anchor.height / scale).toDouble(),
                )
            }
            var top = controller
            while (true) top = top.presentedViewController ?: break
            top.presentViewController(sheet, animated = true, completion = null)
        },
    )
}
