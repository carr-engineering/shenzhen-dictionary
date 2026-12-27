import BackgroundAssets
import ComposeApp
import Foundation
import System

/// The natural voices as an asset pack that Apple hosts (ARCH-212): the system downloads and stores it, also while
/// the app is in the background, and the app itself makes no network request. Works in builds from TestFlight and the
/// App Store only; any other build carries the voices itself (app/README.md).
@MainActor
final class BookVoicePack: NSObject, @preconcurrency HostedVoicesBackend {
    /// `assetPackID` in app/iosApp/book-voice-pack.json.
    nonisolated private static let id = "book-voice"
    private var download: Task<Void, Never>?

    func refresh(listener: any HostedVoicesListener) {
        guard download == nil else { return }
        if directory() != nil {
            listener.onState(state: .ready, progress: 1, bytes: 0)
            return
        }
        Task {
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
                let pack = try await AssetPackManager.shared.assetPack(withID: Self.id)
                if #available(iOS 26.4, *) {
                    try await AssetPackManager.shared.ensureLocalAvailability(of: pack, requireLatestVersion: false)
                } else {
                    try await AssetPackManager.shared.ensureLocalAvailability(of: pack)
                }
                done = true
            } catch {
                NSLog("BookVoicePack: %@", String(describing: error))
            }
            updates.cancel()
            download = nil
            listener.onState(state: done ? .ready : .failed, progress: done ? 1 : 0, bytes: 0)
        }
    }

    func remove(listener: any HostedVoicesListener) {
        Task {
            do { try await AssetPackManager.shared.remove(assetPackWithID: Self.id) }
            catch { NSLog("BookVoicePack: %@", String(describing: error)) }
            refresh(listener: listener)
        }
    }

    nonisolated func directory() -> String? {
        guard let model = try? AssetPackManager.shared.url(for: FilePath("book-voice/neutts-backbone-q8_0.gguf")),
              FileManager.default.fileExists(atPath: model.path) else { return nil }
        return model.deletingLastPathComponent().path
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
