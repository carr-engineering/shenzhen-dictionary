import BackgroundAssets
import ComposeApp
import Foundation
import System
import os

/// The natural voices as an asset pack that Apple hosts (ARCH-212): the system downloads and stores it, also while
/// the app is in the background, and the app itself makes no network request. Works in builds from TestFlight and the
/// App Store only; any other build carries the voices itself (app/README.md).
@MainActor
final class BookVoicePack: NSObject, @preconcurrency HostedVoicesBackend {
    /// `assetPackID` in app/iosApp/book-voice-pack.json.
    nonisolated private static let id = "book-voice"
    nonisolated private static let model = "neutts-backbone-q8_0.gguf"
    /// What the voice needs, as `IosVoiceFiles.complete` checks it.
    nonisolated private static let needed = [model, "neutts-decoder-q8_0.gguf", "neutts-data/zh_g2p.bin", "voices/voices.json"]
    private var download: Task<Void, Never>?
    /// The system calls the pack complete, but its files cannot be opened: the next try fetches it anew.
    private var unusable = false
    /// Where the files are in this run of the app: the system asks not to keep the place any longer than that.
    nonisolated private let place = OSAllocatedUnfairLock<String?>(initialState: nil)

    func refresh(listener: any HostedVoicesListener) {
        guard download == nil else { return }
        Task {
            if await locate() != nil {
                if download == nil { listener.onState(state: .ready, progress: 1, bytes: 0) }
                return
            }
            // Without a connection the size is not known; the download then says what is wrong.
            guard let pack = try? await AssetPackManager.shared.assetPack(withID: Self.id) else {
                if download == nil { listener.onState(state: .missing, progress: 0, bytes: 0) }
                return
            }
            let running = await isDownloading(pack)
            guard download == nil else { return }
            // Started before the app was closed: goes on, and is shown again.
            if running { download(listener: listener) }
            else { listener.onState(state: .missing, progress: 0, bytes: Int64(pack.downloadSize)) }
        }
    }

    func download(listener: any HostedVoicesListener) {
        guard download == nil else { return }
        listener.onState(state: .downloading, progress: -1, bytes: 0)
        download = Task {
            let updates = Task {
                for await update in AssetPackManager.shared.statusUpdates(forAssetPackWithID: Self.id) {
                    guard !Task.isCancelled else { return }
                    if case .downloading(_, let progress) = update {
                        listener.onState(state: .downloading, progress: progress.isIndeterminate ? -1 : progress.fractionCompleted, bytes: 0)
                    }
                }
            }
            var done = false
            do {
                if unusable {
                    unusable = false
                    do { try await AssetPackManager.shared.remove(assetPackWithID: Self.id) } catch { Self.log("remove: \(error)") }
                }
                let pack = try await AssetPackManager.shared.assetPack(withID: Self.id)
                if #available(iOS 26.4, *) {
                    try await AssetPackManager.shared.ensureLocalAvailability(of: pack, requireLatestVersion: false)
                } else {
                    try await AssetPackManager.shared.ensureLocalAvailability(of: pack)
                }
                done = await locate(explain: true) != nil
                unusable = !done
            } catch {
                Self.log("download: \(error)")
            }
            updates.cancel()
            download = nil
            listener.onState(state: done ? .ready : .failed, progress: done ? 1 : 0, bytes: 0)
        }
    }

    func remove(listener: any HostedVoicesListener) {
        Task {
            do { try await AssetPackManager.shared.remove(assetPackWithID: Self.id) }
            catch { Self.log("remove: \(error)") }
            place.withLock { $0 = nil }
            refresh(listener: listener)
        }
    }

    nonisolated func directory() -> String? { place.withLock { $0 } }

    /// Looks for the files away from the main thread, as the system asks.
    private func locate(explain: Bool = false) async -> String? {
        if let known = directory(), FileManager.default.fileExists(atPath: "\(known)/\(Self.model)") { return known }
        let found = await Task.detached { Self.search(explain: explain) }.value
        place.withLock { $0 = found }
        return found
    }

    nonisolated private static func search(explain: Bool) -> String? {
        // The folder itself: the system does not promise that the files of a pack lie side by side when each is
        // asked for alone. It also answers with a place for what is not there, so the file is looked at.
        var tried: [String] = []
        for (path, isFolder) in [(id, true), ("\(id)/\(model)", false)] {
            do {
                let url = try AssetPackManager.shared.url(for: FilePath(path))
                let folder = isFolder ? url.path : url.deletingLastPathComponent().path
                let missing = needed.filter { !FileManager.default.isReadableFile(atPath: "\(folder)/\($0)") }
                if missing.isEmpty {
                    log("found through \(path): \(folder)")
                    return folder
                }
                let inside = (try? FileManager.default.contentsOfDirectory(atPath: folder)) ?? []
                tried.append("\(path) -> \(url.path), exists \(FileManager.default.fileExists(atPath: url.path)), missing \(missing), folder has \(inside)")
            } catch {
                tried.append("\(path): \(error)")
            }
        }
        if explain {
            log(tried.joined(separator: "; "))
            do {
                let file = try AssetPackManager.shared.descriptor(for: FilePath("\(id)/\(model)"), searchingInAssetPackWithID: id)
                log("the model can be opened by the system")
                try file.close()
            } catch { log("descriptor: \(error)") }
        }
        return nil
    }

    /// The last messages, on this device only: Library/Caches/book-voice-pack.log.
    nonisolated private static func log(_ message: String) {
        NSLog("BookVoicePack: %@", message)
        guard let caches = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first else { return }
        let file = caches.appending(path: "book-voice-pack.log")
        let earlier = (try? String(contentsOf: file, encoding: .utf8)) ?? ""
        let line = "\(Date.now.ISO8601Format()) \(message)\n"
        try? (String(earlier.suffix(8_000)) + line).write(to: file, atomically: true, encoding: .utf8)
    }

    private func isDownloading(_ pack: AssetPack) async -> Bool {
        let status: AssetPack.Status?
        if #available(iOS 26.4, *) {
            status = try? await AssetPackManager.shared.status(relativeTo: pack)
        } else {
            status = try? await AssetPackManager.shared.status(ofAssetPackWithID: Self.id)
        }
        return status?.contains(.downloading) == true
    }
}
