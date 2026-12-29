package com.szdict.app

import android.app.Activity
import android.os.Build
import androidx.core.view.WindowCompat

/**
 * GLB-070: the app draws under the system bars, and [dark] bars get light icons (null leaves them as the theme says).
 *
 * In place of androidx's `enableEdgeToEdge`, which still calls the bar colour setters Android 15 deprecated, for which
 * Google Play warns. The transparent bars and the display cutout are set in `styles.xml`.
 */
internal fun Activity.drawEdgeToEdge(dark: Boolean? = null) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    // Some systems (HyperOS among them) otherwise draw a translucent scrim behind the three-button bar, in light mode
    // only. The app's content already keeps the bar readable.
    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    if (dark == null) return
    WindowCompat.getInsetsController(window, window.decorView).run {
        isAppearanceLightStatusBars = !dark
        isAppearanceLightNavigationBars = !dark
    }
}
