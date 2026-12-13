import AppIntents
#if SZDICT_APP
import ComposeApp
import UIKit
#endif

/// The widget's speaker button (SET-065). An audio-playback intent runs in the app's process, which
/// plays the recording installed with the app — Ogg Opus rewrapped for AVAudioPlayer, or the system
/// voice when there is none (MED-011) — without opening the dictionary database. The type is
/// compiled into both targets: the widget names it, the app performs it.
struct PlayWordIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Play pronunciation"
    static var isDiscoverable = false

    /// `zh` or `yue`: the route prefix of the widget's dictionary mode.
    @Parameter(title: "Mode") var mode: String
    /// The projection row's display reading (marked Pinyin or Jyutping), which addresses the clips.
    @Parameter(title: "Reading") var reading: String
    /// The headword, for the system voice.
    @Parameter(title: "Text") var text: String

    init() {}

    init(mode: String, reading: String, text: String) {
        self.mode = mode
        self.reading = reading
        self.text = text
    }

    func perform() async throws -> some IntentResult {
        #if SZDICT_APP
        await MainActor.run {
            let app = UIApplication.shared
            MainViewControllerKt.widgetAudioLog(text: "intent perform state=\(app.applicationState.rawValue) protectedData=\(app.isProtectedDataAvailable)")
        }
        // Returns when playback ends, so the process is not suspended mid-word, and in any case
        // after a time limit: a tap that never finished would make the system ignore the next ones.
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            let once = Once()
            DispatchQueue.main.async {
                MainViewControllerKt.playWidgetAudio(mode: mode, reading: reading, text: text) {
                    if once.claim() { done.resume() }
                }
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 10) {
                if once.claim() {
                    MainViewControllerKt.widgetAudioLog(text: "intent timed out after 10 s")
                    done.resume()
                }
            }
        }
        await MainActor.run { MainViewControllerKt.widgetAudioLog(text: "intent perform returns") }
        #endif
        return .result()
    }
}

/// Lets exactly one of several callbacks through. Main thread only.
private final class Once: @unchecked Sendable {
    private var claimed = false
    func claim() -> Bool {
        if claimed { return false }
        claimed = true
        return true
    }
}
