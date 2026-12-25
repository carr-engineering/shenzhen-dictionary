import AVFoundation
import ComposeApp
import Foundation
import Speech

@MainActor
final class SystemSpeech: NSObject, @preconcurrency AppleSpeechBackend {
    func prepare(localeTag: String, download: Bool, listener: any AppleSpeechAssetListener) {
        // This task belongs to the app-wide service. Language changes and navigation do not cancel it.
        Task {
            guard let transcriber = await Transcriber.resolve(localeTag) else {
                listener.onStatus(status: .unsupported, progress: 0)
                return
            }
            let modules = [transcriber.module]
            guard download else {
                await observeAssets(modules, listener: listener)
                return
            }
            do {
                if let request = try await AssetInventory.assetInstallationRequest(supporting: modules) {
                    listener.onStatus(status: .downloading, progress: fractionCompleted(request.progress))
                    let updates = Task {
                        while !Task.isCancelled {
                            try await Task.sleep(for: .milliseconds(200))
                            listener.onStatus(status: .downloading, progress: fractionCompleted(request.progress))
                        }
                    }
                    defer { updates.cancel() }
                    try await request.downloadAndInstall()
                }
                listener.onStatus(status: .ready, progress: 1)
            } catch {
                if await AssetInventory.status(forModules: modules) == .downloading {
                    await observeAssets(modules, listener: listener)
                } else {
                    listener.onStatus(status: .failed, progress: 0)
                }
            }
        }
    }

    private func observeAssets(_ modules: [any SpeechModule], listener: any AppleSpeechAssetListener) async {
        var status = await AssetInventory.status(forModules: modules)
        if status == .downloading {
            // Reattach to a system download already in progress, including after an app relaunch.
            let request = try? await AssetInventory.assetInstallationRequest(supporting: modules)
            while status == .downloading && !Task.isCancelled {
                listener.onStatus(status: .downloading, progress: fractionCompleted(request?.progress))
                try? await Task.sleep(for: .milliseconds(500))
                status = await AssetInventory.status(forModules: modules)
            }
        }
        guard !Task.isCancelled else { return }
        switch status {
        case .installed: listener.onStatus(status: .ready, progress: 1)
        case .supported: listener.onStatus(status: .missing, progress: 0)
        case .unsupported: listener.onStatus(status: .unsupported, progress: 0)
        default: listener.onStatus(status: .failed, progress: 0)
        }
    }

    private func fractionCompleted(_ progress: Progress?) -> Double {
        guard let progress, !progress.isIndeterminate else { return -1 }
        return progress.fractionCompleted
    }

    func open(localeTag: String, listener: any AppleSpeechTranscriptListener) -> any AppleSpeechSession {
        SystemSpeechSession(localeTag: localeTag, listener: listener)
    }
}

private enum Transcriber: Sendable {
    case speech(SpeechTranscriber)
    case dictation(DictationTranscriber)

    static func resolve(_ localeTag: String) async -> Self? {
        let requested = Locale(identifier: localeTag)
        // Check the regional identifier explicitly. In particular, zh-HK must never resolve to a Mandarin locale.
        if SpeechTranscriber.isAvailable,
           let locale = await SpeechTranscriber.supportedLocales.first(where: { $0.identifier(.bcp47) == requested.identifier(.bcp47) }) {
            let transcriber = SpeechTranscriber(locale: locale, preset: .progressiveTranscription)
            if await AssetInventory.status(forModules: [transcriber]) != .unsupported {
                return .speech(transcriber)
            }
        }
        if let locale = await DictationTranscriber.supportedLocales.first(where: { $0.identifier(.bcp47) == requested.identifier(.bcp47) }) {
            let transcriber = DictationTranscriber(locale: locale, preset: .progressiveLongDictation)
            if await AssetInventory.status(forModules: [transcriber]) != .unsupported {
                return .dictation(transcriber)
            }
        }
        return nil
    }

    var module: any SpeechModule {
        switch self {
        case .speech(let module): module
        case .dictation(let module): module
        }
    }

    @MainActor
    func deliver(to listener: any AppleSpeechTranscriptListener) async throws {
        switch self {
        case .speech(let module):
            for try await result in module.results {
                listener.onResult(text: String(result.text.characters), isFinal: result.isFinal)
            }
        case .dictation(let module):
            for try await result in module.results {
                listener.onResult(text: String(result.text.characters), isFinal: result.isFinal)
            }
        }
    }
}

@MainActor
private final class SystemSpeechSession: NSObject, @preconcurrency AppleSpeechSession {
    private let audio = AsyncStream<Data>.makeStream()
    private var task: Task<Void, Never>?

    init(localeTag: String, listener: any AppleSpeechTranscriptListener) {
        super.init()
        let frames = audio.stream
        task = Task {
            do {
                try await Self.analyze(frames, localeTag: localeTag, listener: listener)
                if !Task.isCancelled { listener.onFinished(success: true) }
            } catch {
                if !Task.isCancelled { listener.onFinished(success: false) }
            }
        }
    }

    func append(samples: Data) {
        audio.continuation.yield(samples)
    }

    func finish() {
        audio.continuation.finish()
    }

    func cancel() {
        finish()
        task?.cancel()
        task = nil
    }

    private static func analyze(
        _ frames: AsyncStream<Data>,
        localeTag: String,
        listener: any AppleSpeechTranscriptListener
    ) async throws {
        guard let transcriber = await Transcriber.resolve(localeTag),
              let source = AVAudioFormat(standardFormatWithSampleRate: 16_000, channels: 1),
              let format = await SpeechAnalyzer.bestAvailableAudioFormat(compatibleWith: [transcriber.module], considering: source)
        else { throw SpeechInputError.unsupportedFormat }

        let analyzer = SpeechAnalyzer(modules: [transcriber.module])
        let input = AsyncStream<AnalyzerInput>.makeStream()
        let converter = try SpeechAudioConverter(source: source, destination: format)
        try await analyzer.prepareToAnalyze(in: format)
        try await analyzer.start(inputSequence: input.stream)
        try await withTaskCancellationHandler {
            try await withThrowingTaskGroup(of: Void.self) { group in
                group.addTask { @MainActor in try await transcriber.deliver(to: listener) }
                group.addTask { @MainActor in
                    defer { input.continuation.finish() }
                    var sentAudio = false
                    for await data in frames {
                        if let buffer = try converter.append(data) {
                            input.continuation.yield(AnalyzerInput(buffer: buffer))
                            sentAudio = true
                        }
                    }
                    try Task.checkCancellation()
                    while let buffer = try converter.flush() {
                        input.continuation.yield(AnalyzerInput(buffer: buffer))
                        sentAudio = true
                    }
                    input.continuation.finish()
                    if sentAudio { try await analyzer.finalizeAndFinishThroughEndOfInput() }
                    else { await analyzer.cancelAndFinishNow() }
                }
                do {
                    while try await group.next() != nil {}
                } catch {
                    group.cancelAll()
                    await analyzer.cancelAndFinishNow()
                    throw error
                }
            }
        } onCancel: {
            input.continuation.finish()
            Task { await analyzer.cancelAndFinishNow() }
        }
    }
}

private enum SpeechInputError: Error {
    case unsupportedFormat
    case conversionFailed
}

/// Converts the shared microphone's 16 kHz mono Float32 frames to the format chosen by SpeechAnalyzer.
@MainActor
private final class SpeechAudioConverter {
    private let source: AVAudioFormat
    private let destination: AVAudioFormat
    private let converter: AVAudioConverter?

    init(source: AVAudioFormat, destination: AVAudioFormat) throws {
        self.source = source
        self.destination = destination
        if source == destination {
            converter = nil
        } else {
            guard let converter = AVAudioConverter(from: source, to: destination) else {
                throw SpeechInputError.unsupportedFormat
            }
            self.converter = converter
        }
    }

    func append(_ data: Data) throws -> AVAudioPCMBuffer? {
        let count = data.count / MemoryLayout<Float>.stride
        guard let buffer = AVAudioPCMBuffer(pcmFormat: source, frameCapacity: AVAudioFrameCount(count)),
              let samples = buffer.floatChannelData?[0]
        else { throw SpeechInputError.conversionFailed }
        buffer.frameLength = AVAudioFrameCount(count)
        _ = data.copyBytes(to: UnsafeMutableBufferPointer(start: samples, count: count))
        guard let converter else { return buffer }
        let capacity = Int(ceil(Double(count) * destination.sampleRate / source.sampleRate)) + 256
        return try convert(converter, input: buffer, capacity: capacity)
    }

    func flush() throws -> AVAudioPCMBuffer? {
        guard let converter else { return nil }
        return try convert(converter, input: nil, capacity: 1024)
    }

    private func convert(_ converter: AVAudioConverter, input: AVAudioPCMBuffer?, capacity: Int) throws -> AVAudioPCMBuffer? {
        guard let output = AVAudioPCMBuffer(pcmFormat: destination, frameCapacity: AVAudioFrameCount(capacity)) else {
            throw SpeechInputError.conversionFailed
        }
        var pending = input
        var error: NSError?
        let status = converter.convert(to: output, error: &error) { _, status in
            if let buffer = pending {
                pending = nil
                status.pointee = .haveData
                return buffer
            }
            status.pointee = input == nil ? .endOfStream : .noDataNow
            return nil
        }
        if status == .error { throw error ?? SpeechInputError.conversionFailed }
        return output.frameLength > 0 ? output : nil
    }
}

#if DEBUG
/// Store screenshots only: launched with `-DemoTranscript YES`, Voice shows this scripted transcript,
/// Mandarin or English as Voice is set, instead of recognising the microphone. Not compiled into release builds.
@MainActor
final class DemoSpeech: NSObject, @preconcurrency AppleSpeechBackend {
    static var requested: Bool { UserDefaults.standard.bool(forKey: "DemoTranscript") }

    func prepare(localeTag: String, download: Bool, listener: any AppleSpeechAssetListener) {
        listener.onStatus(status: .ready, progress: 1)
    }

    func open(localeTag: String, listener: any AppleSpeechTranscriptListener) -> any AppleSpeechSession {
        DemoSpeechSession(lines: localeTag.hasPrefix("en") ? DemoSpeechSession.english : DemoSpeechSession.mandarin, listener: listener)
    }
}

@MainActor
private final class DemoSpeechSession: NSObject, @preconcurrency AppleSpeechSession {
    static let mandarin = [
        "深圳位于广东省南部，毗邻香港。",
        "一九七九年这里还是一个边陲小镇，",
        "一九八零年深圳经济特区正式成立，",
        "成为中国改革开放的窗口。",
        "如今这座城市已经成为全球重要的科技创新中心。",
    ]
    static let english = [
        "So we're a bit behind schedule on the launch.",
        "The client wants to see a revised quote.",
        "Can we confirm before the deadline?",
    ]
    private let listener: any AppleSpeechTranscriptListener
    private var task: Task<Void, Never>?

    init(lines: [String], listener: any AppleSpeechTranscriptListener) {
        self.listener = listener
        super.init()
        task = Task { @MainActor [listener] in
            for line in lines {
                try? await Task.sleep(for: .milliseconds(400))
                if Task.isCancelled { return }
                listener.onResult(text: line, isFinal: true)
            }
        }
    }

    func append(samples: Data) {}
    func finish() { task?.cancel(); listener.onFinished(success: true) }
    func cancel() { task?.cancel() }
}
#endif
