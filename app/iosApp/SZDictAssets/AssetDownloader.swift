import BackgroundAssets
import ExtensionFoundation
import StoreKit

/// Apple's part of the download of the natural voices (ARCH-212): the system runs it for asset packs that Apple hosts.
/// The only pack is on demand, so nothing is ever downloaded before the user asks for it.
@main
struct AssetDownloader: StoreDownloaderExtension {
    func shouldDownload(_ assetPack: AssetPack) -> Bool { true }
}
