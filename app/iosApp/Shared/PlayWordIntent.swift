import AppIntents
#if SZDICT_APP
import ComposeApp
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
        // Returns when playback ends, so the process is not suspended mid-word.
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            DispatchQueue.main.async {
                MainViewControllerKt.playWidgetAudio(mode: mode, reading: reading, text: text) { done.resume() }
            }
        }
        #endif
        return .result()
    }
}
