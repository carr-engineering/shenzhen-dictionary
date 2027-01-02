package com.szdict.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import com.szdict.app.feature.books.BookPlatform
import com.szdict.app.feature.books.BookSpeech
import com.szdict.app.feature.books.IosBookPlatform
import com.szdict.app.feature.books.HostedVoicesBackend
import com.szdict.app.feature.books.IosBookSpeech
import com.szdict.app.feature.books.IosNowPlaying
import com.szdict.app.feature.books.NeuTtsEngine
import com.szdict.app.feature.books.NowPlaying
import com.szdict.app.feature.books.openBookFile
import com.szdict.app.feature.handwriting.HandwritingPlatform
import com.szdict.app.feature.ocr.IosOcrPlatform
import com.szdict.app.feature.search.demoEpochDay
import com.szdict.app.feature.ocr.OcrPlatform
import com.szdict.app.feature.voice.IosVoice
import com.szdict.app.feature.voice.AppleSpeechBackend
import com.szdict.app.feature.pronunciation.PronunciationServices
import com.szdict.app.feature.voice.VoiceServices
import com.szdict.app.integration.IosAppLanguage
import com.szdict.app.integration.IosIntegrations
import com.szdict.app.integration.IosWidget
import com.szdict.app.platform.EdgeBars
import com.szdict.app.platform.IosAudioPlayer
import com.szdict.app.platform.IosBundle
import com.szdict.app.platform.IosClipboard
import com.szdict.app.platform.IosHost
import com.szdict.app.platform.IosLinkOpener
import com.szdict.app.platform.IosSpeaker
import com.szdict.app.platform.IosTranslator
import com.szdict.app.platform.UserDefaultsSettings
import com.szdict.app.platform.IosAppFonts
import com.szdict.app.ui.theme.DarkDictionaryPalette
import com.szdict.app.ui.theme.LightDictionaryPalette
import com.szdict.app.ui.theme.LocalPlatformFontFamily
import com.szdict.core.api.DictionaryFactory
import com.szdict.core.api.ThemeMode
import com.szdict.recognition.Recognizers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.preferredLanguages
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIColor
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowLevelNormal
import platform.UIKit.UIWindowScene

/** Process-wide holder of the session: one per process, whatever happens to the scene (GLB-050). */
internal object IosAppGraph {
    val clipboard = IosClipboard()
    private val links = IosLinkOpener()
    val translator = IosTranslator(links)

    val session: AppSession by lazy {
        val voice = IosVoice.services()
        val support = platform.Foundation.NSSearchPathForDirectoriesInDomains(platform.Foundation.NSApplicationSupportDirectory, platform.Foundation.NSUserDomainMask, true).first() as String
        val userStore = com.szdict.core.user.FileUserStore("$support/user", com.szdict.core.user.IosUserFiles, { com.szdict.app.user.today() })
        val env = AppEnv(
            // The datasets are opened read-only in place, inside the app bundle (ARCH-141).
            openDictionary = { mode -> DictionaryFactory.open(IosBundle.path("data"), mode) },
            settingsStorage = com.szdict.app.user.SettingsWithUserData(UserDefaultsSettings(), userStore),
            userStore = userStore,
            audio = IosAudioPlayer(),
            speaker = IosSpeaker(),
            clipboard = clipboard,
            translator = translator,
            links = links,
            services = buildMap {
                put(OcrPlatform.KEY, IosOcrPlatform())
                put(HandwritingPlatform.KEY, HandwritingPlatform { Recognizers.handwriting(IosBundle.path("models")) })
                if (voice != null) put(VoiceServices.KEY, voice)
                put(PronunciationServices.KEY, com.szdict.app.platform.iosPronunciation())
                put(BookPlatform.KEY, IosBookPlatform())
                put(BookSpeech.KEY, IosBookSpeech())
                put(NowPlaying.KEY, IosNowPlaying())
                put(com.szdict.app.feature.entry.ENTRY_SERVICE_PRACTICE_SHEET, com.szdict.app.integration.IosPracticeSheet())
                put(com.szdict.app.feature.settings.SETTINGS_SERVICE_WIDGETS, com.szdict.app.integration.IosWidgetShelf())
            },
            voiceAvailable = voice != null,
            systemLocaleTag = { NSLocale.preferredLanguages.firstOrNull() as? String ?: "en" },
            appVersion = IosBuild.VERSION_NAME,
            appPlatform = AppPlatform.IOS,
        )
        AppSession(env, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)).also(::install)
    }

    private fun install(session: AppSession) {
        IosAppLanguage.attach(session)
        IosWidget.attach(session, session.env.systemLocaleTag)
        clipboard.refresh()   // the first activation may precede this observer
        val center = NSNotificationCenter.defaultCenter
        // Entering the background is iOS's "stop": settle the settings and silence playback (ARCH-112).
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) {
            session.flushNow()
            session.stopPlayback()
        }
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) {
            clipboard.refresh()   // TXT-053: clipboard availability only while active
            IosIntegrations.onActive()   // SET-051: the clipboard quick action reads now
        }
    }
}

/** The app's root view controller; hosted by the Swift entry point (iosApp/SZDict/SZDictApp.swift). */
fun MainViewController(): UIViewController {
    val session = IosAppGraph.session
    return ComposeUIViewController(
        configure = {
            // The shell pads for the keyboard itself through the IME insets, as on Android.
            onFocusBehavior = OnFocusBehavior.DoNothing
        },
    ) {
        SystemChromeFollowsTheme(session)
        // GLB-008: the interface font with the rare characters iOS has no glyph for.
        CompositionLocalProvider(LocalPlatformFontFamily provides IosAppFonts.family) { App(session) }
    }
}

/** A Universal Link or `szdict:` URL delivered to the app (GLB-111). Returns false when it is not one of the app's routes. */
fun handleIncomingUrl(url: String): Boolean = openBookFile(url) || IosIntegrations.openUrl(IosAppGraph.session, url)

/** A Home Screen quick action, by its `UIApplicationShortcutItemType` (SET-050). */
fun handleShortcut(type: String): Boolean = IosIntegrations.performShortcut(IosAppGraph.session, type)

/** Installed by the Swift host: presents Apple's translation sheet (MED-032); see [IosHost.translate]. */
fun setTranslationPresenter(presenter: (String, String) -> Unit) {
    IosHost.translate = presenter
}

/** Installs the Swift SpeechAnalyzer adapter before creating the shared session. */
fun setAppleSpeechBackend(backend: AppleSpeechBackend) {
    IosVoice.backend = backend
}

/** Installs NeuTTS before the shared session is made; not called when the app was built without it. */
fun setBookVoice(engine: NeuTtsEngine, hosted: HostedVoicesBackend) {
    IosBookSpeech.engine = engine
    IosBookSpeech.hosted = hosted
}

/**
 * Store screenshots only: the Debug host passes its `DemoEpochDay` default so the Word of the Day shows
 * the pick for that day instead of today's. Release builds never call it.
 */
fun setDemoEpochDay(day: Long) {
    demoEpochDay = day
}

/** Installed by the Swift host: UIKit's layout regions for the navigation rail; see [IosHost.edgeBars]. */
fun setEdgeBars(bars: EdgeBars) {
    IosHost.edgeBars = bars
}

/** Installed by the Swift host: reloads the WidgetKit timelines when the widget's appearance changes (SET-015). */
fun setWidgetReloader(reload: () -> Unit) {
    IosHost.reloadWidgets = reload
}

/** Installed by the Swift host: counts the placed HSK word widgets for the Settings widget card (SET-026). */
fun setWidgetCounter(counter: com.szdict.app.integration.WidgetCounter) {
    com.szdict.app.integration.IosWidgetShelf.counter = counter
}

/** The widget's speaker button (SET-065), run in the app's process by its audio-playback intent. */
fun playWidgetAudio(mode: String, reading: String, text: String, onDone: () -> Unit) = IosWidget.play(mode, reading, text, onDone)

/** A line in the widget speaker trace (SET-065), from the Swift side. */
fun widgetAudioLog(text: String) = com.szdict.app.platform.WidgetAudioLog.line(text)

/** The web hand-off of MED-030, for the Swift host when the sheet does not support the language pair. */
fun openWebTranslation(text: String, sourceLanguageTag: String) = IosAppGraph.translator.openWeb(text, sourceLanguageTag)

/**
 * GLB-070: status-bar contrast, system sheets and the window background follow the theme the app
 * actually shows (the Theme setting may differ from the system's).
 *
 * Only the app's own windows (normal level) get the background colour. A scene also holds UIKit's
 * overlay windows above the app, such as `UITextEffectsWindow`, which covers the whole screen and
 * exists from the first time the keyboard shows. Painting that one hid the app behind a sheet of
 * background colour after every theme or system appearance change, until the next launch.
 */
@Composable
private fun SystemChromeFollowsTheme(session: AppSession) {
    val settings by session.settings.collectAsState()
    val systemDark = isSystemInDarkTheme()
    LaunchedEffect(settings.themeMode, systemDark) {
        val style = when (settings.themeMode) {
            ThemeMode.LIGHT -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
            ThemeMode.DARK -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
            ThemeMode.SYSTEM -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
        }
        val dark = settings.themeMode == ThemeMode.DARK || (settings.themeMode == ThemeMode.SYSTEM && systemDark)
        val bg = if (dark) DarkDictionaryPalette.bg else LightDictionaryPalette.bg
        val background = UIColor(red = bg.red.toDouble(), green = bg.green.toDouble(), blue = bg.blue.toDouble(), alpha = 1.0)
        for (scene in UIApplication.sharedApplication.connectedScenes) {
            val windows = (scene as? UIWindowScene)?.windows ?: continue
            for (window in windows) {
                (window as? UIWindow)?.let {
                    // The keyboard follows the theme too, so every window takes the style.
                    it.overrideUserInterfaceStyle = style
                    if (it.windowLevel == UIWindowLevelNormal) it.backgroundColor = background
                }
            }
        }
    }
}
