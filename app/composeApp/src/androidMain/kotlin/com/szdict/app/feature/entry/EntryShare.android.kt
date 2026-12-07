package com.szdict.app.feature.entry

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun EntryShareButton(url: String, title: String) {
    val context = LocalContext.current
    SystemShareButton(Icons.Rounded.Share, onClick = {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url)
            .putExtra(Intent.EXTRA_TITLE, title)  // the sheet's preview line
        context.startActivity(Intent.createChooser(send, null))
    })
}
