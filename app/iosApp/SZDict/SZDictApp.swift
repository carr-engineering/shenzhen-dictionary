import AVFAudio
import ComposeApp
import SwiftUI
import Translation
import UIKit
import WidgetKit

/// The iOS entry point: hosts the shared Compose UI and forwards the system callbacks that only
/// exist on the Swift side — links, Home Screen quick actions and Apple's translation sheet.
@main
struct SZDictApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup {
            RootView()
                // Universal Links (https://szdict.com/…) and the szdict: scheme (GLB-111). The shortcut
                // widgets and controls (SET-070) open `szdict://shortcut/<action>`, run as the quick action.
                // Books opened with the app (TXT-122) come as file URLs.
                .onOpenURL { url in
                    if url.scheme == "szdict", url.host == "shortcut" {
                        _ = MainViewControllerKt.handleShortcut(type: "com.szdict.app" + "." + url.lastPathComponent)
                    } else {
                        _ = MainViewControllerKt.handleIncomingUrl(url: url.absoluteString)
                    }
                }
                .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
                    if let url = activity.webpageURL { _ = MainViewControllerKt.handleIncomingUrl(url: url.absoluteString) }
                }
        }
    }
}

private struct RootView: View {
    @StateObject private var translation = TranslationPresenter.shared

    var body: some View {
        // Compose draws edge to edge and applies the safe-area and keyboard insets itself.
        ComposeView()
            .ignoresSafeArea()
            .translationPresentation(isPresented: $translation.isPresented, text: translation.text)
    }
}

private struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        let controller = MainViewControllerKt.MainViewController()
        EdgeBarRegions.shared.view = controller.view
        return controller
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

/// MED-032: the system translation sheet for a passage; the Google Translate page only when the
/// Translation framework does not support the language pair.
@MainActor
final class TranslationPresenter: ObservableObject {
    static let shared = TranslationPresenter()

    @Published var isPresented = false
    @Published var text = ""

    func install() {
        MainViewControllerKt.setTranslationPresenter { text, sourceTag in
            Task { @MainActor in await TranslationPresenter.shared.present(text: text, sourceTag: sourceTag) }
        }
    }

    private func present(text: String, sourceTag: String) async {
        let source: Locale.Language
        switch sourceTag {
        case "zh-CN": source = Locale.Language(identifier: "zh-Hans")
        case "zh-TW": source = Locale.Language(identifier: "zh-Hant")
        case "yue": source = Locale.Language(identifier: "yue-Hant")
        default: source = Locale.Language(identifier: sourceTag)
        }
        let status = await LanguageAvailability().status(from: source, to: Locale.Language(identifier: "en"))
        if status == .unsupported {
            MainViewControllerKt.openWebTranslation(text: text, sourceLanguageTag: sourceTag)
        } else {
            self.text = text
            isPresented = true
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        #if DEBUG
        MainViewControllerKt.setAppleSpeechBackend(backend: DemoSpeech.requested ? DemoSpeech() : SystemSpeech())
        // Store screenshots: `defaults write com.szdict.app DemoEpochDay -int <days since 1970-01-01>`
        // pins the Word of the Day to that day's pick.
        if let day = UserDefaults.standard.object(forKey: "DemoEpochDay") as? Int {
            MainViewControllerKt.setDemoEpochDay(day: Int64(day))
        }
        #else
        MainViewControllerKt.setAppleSpeechBackend(backend: SystemSpeech())
        #endif
        #if canImport(NeuTTS)
        MainViewControllerKt.setBookVoice(engine: BookVoice(), hosted: BookVoicePack())
        #endif
        TranslationPresenter.shared.install()
        MainViewControllerKt.setEdgeBars(bars: EdgeBarRegions.shared)
        // SET-015 / SET-067: the widget follows appearance settings, the date and the time zone.
        MainViewControllerKt.setWidgetReloader { WidgetCenter.shared.reloadAllTimelines() }
        // SET-026: the Settings widget card says how many HSK word widgets are placed.
        MainViewControllerKt.setWidgetCounter(counter: WidgetCountBridge())
        // SET-065: the widget speaker trace — when the process starts, locks, unlocks and is interrupted.
        MainViewControllerKt.widgetAudioLog(text: "launch state=\(application.applicationState.rawValue) protectedData=\(application.isProtectedDataAvailable)")
        let traced: [(Notification.Name, String)] = [
            (UIApplication.protectedDataWillBecomeUnavailableNotification, "device locking"),
            (UIApplication.protectedDataDidBecomeAvailableNotification, "device unlocked"),
            (UIApplication.didEnterBackgroundNotification, "app background"),
            (UIApplication.willEnterForegroundNotification, "app foreground"),
            (AVAudioSession.mediaServicesWereResetNotification, "media services reset"),
        ]
        for (name, label) in traced {
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { _ in
                MainViewControllerKt.widgetAudioLog(text: label)
            }
        }
        NotificationCenter.default.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { note in
            let type = (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt).flatMap(AVAudioSession.InterruptionType.init(rawValue:))
            MainViewControllerKt.widgetAudioLog(text: "audio interruption \(type == .began ? "began" : "ended")")
        }
        NotificationCenter.default.addObserver(forName: UIApplication.significantTimeChangeNotification, object: nil, queue: .main) { _ in
            WidgetCenter.shared.reloadAllTimelines()
        }
        return true
    }

    func application(_ application: UIApplication, configurationForConnecting connectingSceneSession: UISceneSession, options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let configuration = UISceneConfiguration(name: nil, sessionRole: connectingSceneSession.role)
        configuration.delegateClass = SceneDelegate.self
        return configuration
    }
}

/// Home Screen quick actions (SET-050…053) reach the app through the scene, cold or warm.
final class SceneDelegate: NSObject, UIWindowSceneDelegate {
    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        if let item = connectionOptions.shortcutItem {
            // After the first frame, so the shell exists when the destination is selected.
            DispatchQueue.main.async { _ = MainViewControllerKt.handleShortcut(type: item.type) }
        }
    }

    func windowScene(_ windowScene: UIWindowScene, performActionFor shortcutItem: UIApplicationShortcutItem, completionHandler: @escaping (Bool) -> Void) {
        completionHandler(MainViewControllerKt.handleShortcut(type: shortcutItem.type))
    }
}

/// Where UIKit fits a bar along the window's leading edge: the navigation rail keeps to the edge and moves its
/// items past a cutout in a corner (the iPhone Duo's camera, folded and in landscape) instead of leaving the
/// whole edge. UIKit's layout regions have no Kotlin binding, so the shared UI asks through this.
final class EdgeBarRegions: NSObject, EdgeBars {
    static let shared = EdgeBarRegions()
    weak var view: UIView?

    func startBar(extent: Double) -> KotlinDoubleArray? {
        guard #available(iOS 27.1, *), let view else { return nil }
        let insets = view.directionalEdgeInsets(for: .bar(onEdge: NSDirectionalRectEdge.leading, extent: extent))
        let values = KotlinDoubleArray(size: 4)
        values.set(index: 0, value: insets.top)
        values.set(index: 1, value: insets.leading)
        values.set(index: 2, value: insets.bottom)
        values.set(index: 3, value: insets.trailing)
        return values
    }
}

/// SET-026: counts the placed HSK word widgets (every size and Lock Screen kind; not the shortcut widgets).
final class WidgetCountBridge: NSObject, WidgetCounter {
    func count(done: WidgetCountCallback) {
        WidgetCenter.shared.getCurrentConfigurations { result in
            let placed = (try? result.get())?.filter { $0.kind.hasPrefix("HskWord") }.count ?? 0
            DispatchQueue.main.async { done.done(count: Int32(placed)) }
        }
    }
}
