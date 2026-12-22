import AVFoundation
import Combine
import Foundation
import SwiftUI

@MainActor
final class StreamPlayerController: ObservableObject {
    let player = AVPlayer()

    @Published var isLoading = true
    @Published var statusText = ""
    @Published var errorText: String?
    @Published var detectedHeight = 0
    @Published var isMuted = false
    @Published var backupToast: String?

    private var statusObservation: NSKeyValueObservation?
    private var sizeObservation: NSKeyValueObservation?
    private var timeControlObservation: NSKeyValueObservation?
    private var failedObserver: NSObjectProtocol?
    private var endedObserver: NSObjectProtocol?
    private var retryWorkItem: DispatchWorkItem?

    private var currentChannel: Channel?
    private var currentQuality: QualityMode = .auto
    private var currentLang: String = L10n.langEnglish
    private var autoRetried = false
    private var useAlternateUA = false
    private var triedBackupURLs = Set<String>()
    private var findBackupHandler: ((Channel, Set<String>) -> Channel?)?
    private var onBackupSwitched: ((Channel) -> Void)?

    private static let defaultUA = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    private static let alternateUA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    init() {
        player.automaticallyWaitsToMinimizeStalling = true
        player.preventsDisplaySleepDuringVideoPlayback = true
        timeControlObservation = player.observe(\.timeControlStatus, options: [.new]) { [weak self] player, _ in
            Task { @MainActor in
                guard let self else { return }
                switch player.timeControlStatus {
                case .playing:
                    self.isLoading = false
                    self.errorText = nil
                case .waitingToPlayAtSpecifiedRate:
                    if self.errorText == nil {
                        self.isLoading = true
                        if let name = self.currentChannel?.name {
                            self.statusText = L10n.format("buffering_named", lang: self.currentLang, name)
                        }
                    }
                case .paused:
                    break
                @unknown default:
                    break
                }
            }
        }
    }

    func play(
        channel: Channel,
        quality: QualityMode,
        lang: String,
        resetRetry: Bool = true,
        findBackup: @escaping (Channel, Set<String>) -> Channel?,
        onBackupSwitched: @escaping (Channel) -> Void
    ) {
        retryWorkItem?.cancel()
        retryWorkItem = nil

        self.currentChannel = channel
        self.currentQuality = quality
        self.currentLang = lang
        self.findBackupHandler = findBackup
        self.onBackupSwitched = onBackupSwitched

        if resetRetry {
            autoRetried = false
            useAlternateUA = false
            triedBackupURLs = [channel.streamUrl]
        }

        detectedHeight = 0
        errorText = nil
        isLoading = true
        statusText = L10n.format("loading_named", lang: lang, channel.name)

        guard let url = URL(string: channel.streamUrl) else {
            showError(L10n.string("channel_error_hint", lang: lang))
            return
        }

        cleanupItemObservers()

        var headers: [String: String] = ["Accept": "*/*"]
        if let customUA = channel.userAgent, !customUA.isEmpty, !useAlternateUA {
            headers["User-Agent"] = customUA
        } else {
            headers["User-Agent"] = useAlternateUA ? Self.alternateUA : Self.defaultUA
        }
        if let ref = channel.referrer, !ref.isEmpty {
            headers["Referer"] = ref
        }

        let asset = AVURLAsset(url: url, options: ["AVURLAssetHTTPHeaderFieldsKey": headers])
        let item = AVPlayerItem(asset: asset)
        applyQuality(quality, to: item)

        statusObservation = item.observe(\.status, options: [.new]) { [weak self] observedItem, _ in
            Task { @MainActor in
                guard let self, self.player.currentItem === observedItem else { return }
                switch observedItem.status {
                case .readyToPlay:
                    self.isLoading = false
                    self.errorText = nil
                    self.player.play()
                case .failed:
                    self.handlePlaybackFailure(observedItem.error)
                case .unknown:
                    break
                @unknown default:
                    break
                }
            }
        }

        sizeObservation = item.observe(\.presentationSize, options: [.new]) { [weak self] observedItem, _ in
            Task { @MainActor in
                guard let self, self.player.currentItem === observedItem else { return }
                let h = Int(observedItem.presentationSize.height)
                if h > 0 {
                    self.detectedHeight = h
                }
            }
        }

        failedObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemFailedToPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] note in
            let err = note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
            Task { @MainActor in
                guard let self, self.player.currentItem === item else { return }
                self.handlePlaybackFailure(err)
            }
        }

        endedObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.player.currentItem === item else { return }
                if !self.autoRetried, let ch = self.currentChannel {
                    self.autoRetried = true
                    self.play(
                        channel: ch,
                        quality: self.currentQuality,
                        lang: self.currentLang,
                        resetRetry: false,
                        findBackup: findBackup,
                        onBackupSwitched: onBackupSwitched
                    )
                } else {
                    self.showError(L10n.string("error_ended", lang: self.currentLang))
                }
            }
        }

        player.replaceCurrentItem(with: item)
        player.isMuted = isMuted
        player.play()
    }

    func applyQuality(_ quality: QualityMode) {
        currentQuality = quality
        if let item = player.currentItem {
            applyQuality(quality, to: item)
        }
    }

    private func applyQuality(_ quality: QualityMode, to item: AVPlayerItem) {
        item.preferredMaximumResolution = quality.maxPresentationSize
        item.preferredPeakBitRate = quality.preferredPeakBitRate
    }

    func toggleMute() {
        isMuted.toggle()
        player.isMuted = isMuted
    }

    func stop() {
        retryWorkItem?.cancel()
        retryWorkItem = nil
        cleanupItemObservers()
        player.pause()
        player.replaceCurrentItem(with: nil)
    }

    private func handlePlaybackFailure(_ error: Error?) {
        guard let current = currentChannel,
              let findBackup = findBackupHandler,
              let onBackup = onBackupSwitched else {
            showError(L10n.string("channel_error_hint", lang: currentLang))
            return
        }

        // 1. Try sibling HD/SD backup stream if available
        if let backup = findBackup(current, triedBackupURLs) {
            triedBackupURLs.insert(current.streamUrl)
            triedBackupURLs.insert(backup.streamUrl)
            autoRetried = true
            useAlternateUA = false
            backupToast = L10n.format("toast_switched_backup", lang: currentLang, backup.name)
            onBackup(backup)
            play(
                channel: backup,
                quality: currentQuality,
                lang: currentLang,
                resetRetry: false,
                findBackup: findBackup,
                onBackupSwitched: onBackup
            )
            return
        }

        // 2. Retry once with alternate Chrome User-Agent
        if !autoRetried {
            autoRetried = true
            useAlternateUA = true
            isLoading = true
            errorText = nil
            statusText = L10n.string("reconnecting", lang: currentLang)
            let work = DispatchWorkItem { [weak self] in
                guard let self else { return }
                self.play(
                    channel: current,
                    quality: self.currentQuality,
                    lang: self.currentLang,
                    resetRetry: false,
                    findBackup: findBackup,
                    onBackupSwitched: onBackup
                )
            }
            retryWorkItem = work
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.7, execute: work)
            return
        }

        // 3. Calm final error state
        let nsErr = error as NSError?
        if nsErr?.domain == NSURLErrorDomain {
            switch nsErr?.code {
            case NSURLErrorNotConnectedToInternet, NSURLErrorTimedOut, NSURLErrorCannotFindHost, NSURLErrorNetworkConnectionLost:
                showError(L10n.string("error_network", lang: currentLang))
                return
            default:
                break
            }
        }
        showError(L10n.string("error_http", lang: currentLang))
    }

    private func showError(_ message: String) {
        isLoading = false
        errorText = message
    }

    private func cleanupItemObservers() {
        statusObservation?.invalidate()
        statusObservation = nil
        sizeObservation?.invalidate()
        sizeObservation = nil
        if let failedObserver {
            NotificationCenter.default.removeObserver(failedObserver)
            self.failedObserver = nil
        }
        if let endedObserver {
            NotificationCenter.default.removeObserver(endedObserver)
            self.endedObserver = nil
        }
    }
}

struct PlayerSurfaceView: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> PlayerContainerView {
        let view = PlayerContainerView()
        view.backgroundColor = .black
        view.playerLayer.player = player
        view.playerLayer.videoGravity = .resizeAspect
        return view
    }

    func updateUIView(_ uiView: PlayerContainerView, context: Context) {
        uiView.playerLayer.player = player
    }
}

final class PlayerContainerView: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
}
