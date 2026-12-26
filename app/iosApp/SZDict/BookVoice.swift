#if canImport(NeuTTS)
import ComposeApp
import Foundation
import NeuTTS

/// NeuTTS for the shared book reader (MED-100). Built in only when the framework is staged
/// (app/tools/stage-book-voice.sh); without it the system's voices read. Called from one thread only.
final class BookVoice: NeuTtsEngine {
    private var model: OpaquePointer?
    private var voice: OpaquePointer?

    private func failure(_ status: neutts_status) -> String? {
        if status == NEUTTS_OK { return nil }
        let message = String(cString: neutts_last_error())
        return message.isEmpty ? "unknown error" : message
    }

    func open(directory: String) -> String? {
        close()
        // The app makes no network request (PROD-070): nothing is counted and nothing is sent.
        neutts_telemetry_caller_sends()
        return "\(directory)/neutts-data".withCString { data in
            var options = neutts_options_default()
            options.data_dir = data
            options.telemetry = 0
            options.pinyin = 1   // a text may say how characters are read: 还{huan2} (bookvoice/neutts-pinyin.patch)
            return failure(neutts_model_open("\(directory)/neutts-backbone-q8_0.gguf", "\(directory)/neutts-decoder-q8_0.gguf", &options, &model))
        }
    }

    func chooseVoice(path: String, transcript: String, language: String) -> String? {
        if let voice { neutts_voice_close(voice) }
        voice = nil
        return failure(neutts_voice_open(model, path, transcript, language, &voice))
    }

    func say(text: String, language: String, listener: NeuTtsListener) -> String? {
        guard let model, let voice else { return "no voice is open" }
        let user = Unmanaged.passRetained(listener as AnyObject)
        defer { user.release() }
        return failure(neutts_synthesize_stream_words(
            model, voice, text, language, 0,
            { samples, count, user in
                guard let samples, let user else { return 0 }
                let listener = Unmanaged<AnyObject>.fromOpaque(user).takeUnretainedValue() as! NeuTtsListener
                return listener.onAudio(samples: UnsafeMutableRawPointer(mutating: samples), count: Int32(count)) ? 1 : 0
            },
            { _, text, start, end, user in
                guard let text, let user else { return }
                let listener = Unmanaged<AnyObject>.fromOpaque(user).takeUnretainedValue() as! NeuTtsListener
                listener.onWord(text: String(cString: text), start: start, end: end)
            },
            user.toOpaque(), nil))
    }

    func close() {
        if let voice { neutts_voice_close(voice) }
        voice = nil
        if let model { neutts_model_close(model) }
        model = nil
    }
}
#endif
