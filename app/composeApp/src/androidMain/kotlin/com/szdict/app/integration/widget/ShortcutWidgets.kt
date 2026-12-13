package com.szdict.app.integration.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.szdict.app.MainActivity
import com.szdict.app.R
import com.szdict.app.integration.IncomingRouter

/**
 * SET-070, SET-071: one-tap widgets for the launcher shortcuts (SET-050…053): read the clipboard,
 * scan with the camera, voice, and a random word. Each is a small Material You tile with the shortcut's icon, drawn from a
 * fixed layout (also its picker preview) and opening the app the way its shortcut does.
 */
abstract class ShortcutWidgetReceiver(private val layout: Int, private val requestCode: Int) : AppWidgetProvider() {
    protected abstract fun intent(context: Context): Intent

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val open = PendingIntent.getActivity(
            context, requestCode,
            intent(context).setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val views = RemoteViews(context.packageName, layout).apply { setOnClickPendingIntent(R.id.shortcut_widget_root, open) }
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views) }
    }
}

/** Reads the clipboard text, as the `read_clipboard` shortcut. */
class ClipboardWidgetReceiver : ShortcutWidgetReceiver(R.layout.shortcut_widget_clipboard, 7101) {
    override fun intent(context: Context) = Intent(IncomingRouter.ACTION_READ_CLIPBOARD)
}

/** Opens the camera scan, as the `open_camera` shortcut. */
class CameraWidgetReceiver : ShortcutWidgetReceiver(R.layout.shortcut_widget_camera, 7102) {
    override fun intent(context: Context) = Intent(Intent.ACTION_VIEW, Uri.parse("https://szdict.com/ocr"))
}

/** Opens a random entry of the whole dictionary, as the `random_word` shortcut (SET-071); a new one every tap. */
class RandomWordWidgetReceiver : ShortcutWidgetReceiver(R.layout.shortcut_widget_random, 7104) {
    override fun intent(context: Context) = Intent(IncomingRouter.ACTION_RANDOM_WORD)
}

/** Opens voice, as the `open_voice` shortcut. */
class VoiceWidgetReceiver : ShortcutWidgetReceiver(R.layout.shortcut_widget_voice, 7103) {
    override fun intent(context: Context) = Intent(Intent.ACTION_VIEW, Uri.parse("https://szdict.com/voice"))
}
