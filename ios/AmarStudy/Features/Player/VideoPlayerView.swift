import AVFoundation
import AVKit
import Combine
import SwiftUI
import UIKit
import WebKit

struct PlayerLaunchPayload: Identifiable, Hashable {
    var id: String { "\(lessonId)_\(courseId)" }
    let lessonId: Int64
    let courseId: Int64
    let lessonTitle: String
    let courseTitle: String
    let resumeSeconds: Int64
}

@MainActor
final class VideoPlayerController: ObservableObject {
    @Published var isLoadingMedia = true
    @Published var isPreparing = false
    @Published var preparingMessage: String?
    @Published var preparingProgressPercent: Int?
    @Published var media: PlaybackMedia?
    @Published var isPlaying = false
    @Published var hasEnded = false
    @Published var isBuffering = true
    @Published var currentTimeSeconds: Double = 0
    @Published var bufferedTimeSeconds: Double = 0
    @Published var durationSeconds: Double = 0
    @Published var playbackSpeed: Float = 1.0
    @Published var isFullscreen = false
    @Published var playbackError: String?
    @Published var isScreenCaptured = UIScreen.main.isCaptured
    @Published var currentPayload: PlayerLaunchPayload
    @Published var nextLesson: NextLessonRef?
    @Published private(set) var playlist: [NextLessonRef] = []
    @Published private(set) var secondFailed = false
    @Published private(set) var checkingSecond = false
    private var switchedManually = false
    @Published private(set) var youtubeURL: URL?
    @Published private(set) var usesYouTube = false
    @Published private(set) var originAvailable = false
    @Published private(set) var usesOrigin = false
    @Published private(set) var youtubeStart: Int = 0
    private var checkingServers = false
    private var deniedAccess = false
    private var sourceTask: Task<Void, Never>?

    let player = AVPlayer()

    private let api: APIClient
    private var resumeLookup: ((Int64) -> Int64)?
    private var authTask: Task<Void, Never>?
    private var refreshTask: Task<Void, Never>?
    private var detailTask: Task<Void, Never>?
    private var timeObserverToken: Any?
    private var statusCancellable: AnyCancellable?
    private var bufferCancellable: AnyCancellable?
    private var captureCancellable: AnyCancellable?
    private var generation = 0
    private var wantsToPlay = true
    private var lastSyncedSecond: Int64 = -1
    private var onProgressSync: ((PlayerLaunchPayload, Int64, Int64) -> Void)?

    static let speedOptions: [Float] = [0.75, 1.0, 1.25, 1.5, 1.75, 2.0]

    init(
        payload: PlayerLaunchPayload,
        api: APIClient = .shared,
        resumeLookup: ((Int64) -> Int64)? = nil,
        onProgressSync: ((PlayerLaunchPayload, Int64, Int64) -> Void)? = nil
    ) {
        self.currentPayload = payload
        self.api = api
        self.resumeLookup = resumeLookup
        self.onProgressSync = onProgressSync
        configureAudioSession()
        observeScreenCapture()
    }

    private func configureAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .moviePlayback, options: [])
        try? session.setActive(true)
    }

    private func observeScreenCapture() {
        captureCancellable = NotificationCenter.default.publisher(for: UIScreen.capturedDidChangeNotification)
            .receive(on: RunLoop.main)
            .sink { [weak self] _ in
                guard let self else { return }
                let captured = UIScreen.main.isCaptured
                self.isScreenCaptured = captured
                if captured {
                    self.wantsToPlay = false
                    self.player.pause()
                    self.isPlaying = false
                }
            }
    }

    func start(resumeLookup: ((Int64) -> Int64)? = nil) {
        if let resumeLookup {
            self.resumeLookup = resumeLookup
        }
        let savedResume = currentPayload.resumeSeconds > 0
            ? currentPayload.resumeSeconds
            : (self.resumeLookup?(currentPayload.lessonId) ?? 0)
        switchedManually = false
        secondFailed = false
        currentTimeSeconds = Double(savedResume)
        deniedAccess = false
        checkingServers = true
        loadLessonDetailMetadata()
        loadYouTube(automatically: true, resume: Double(savedResume))
        authorize(preservePositionSeconds: savedResume > 0 ? Double(savedResume) : nil)
    }

    func retry() {
        let pos = currentTimeSeconds > 1 ? currentTimeSeconds : Double(currentPayload.resumeSeconds)
        authorize(preservePositionSeconds: pos > 0 ? pos : nil)
    }

    func openNextLesson() {
        guard let next = nextLesson else { return }
        openPlaylistLesson(next)
    }

    func openPlaylistLesson(_ next: NextLessonRef) {
        guard next.id != currentPayload.lessonId else { return }
        syncProgressIfNeeded(force: true)
        authTask?.cancel()
        refreshTask?.cancel()
        detailTask?.cancel()
        sourceTask?.cancel()
        if let token = timeObserverToken {
            player.removeTimeObserver(token)
            timeObserverToken = nil
        }
        statusCancellable?.cancel()
        bufferCancellable?.cancel()
        player.pause()
        player.replaceCurrentItem(with: nil)

        let resolvedCourseId = next.courseId ?? currentPayload.courseId
        let savedPos = resumeLookup?(next.id) ?? 0
        currentPayload = PlayerLaunchPayload(
            lessonId: next.id,
            courseId: resolvedCourseId,
            lessonTitle: next.title,
            courseTitle: currentPayload.courseTitle,
            resumeSeconds: savedPos
        )
        media = nil
        youtubeURL = nil
        usesYouTube = false
        originAvailable = false
        usesOrigin = false
        nextLesson = nil
        playlist = []
        isPlaying = false
        hasEnded = false
        isBuffering = true
        currentTimeSeconds = 0
        bufferedTimeSeconds = 0
        durationSeconds = 0
        lastSyncedSecond = -1
        playbackError = nil
        wantsToPlay = true

        start()
    }

    private func loadLessonDetailMetadata() {
        detailTask?.cancel()
        let activeLessonId = currentPayload.lessonId
        let activeCourseId = currentPayload.courseId
        detailTask = Task {
            guard let (detail, _) = try? await api.fetchLessonDetail(
                lessonId: activeLessonId,
                chapterId: 0,
                courseId: activeCourseId
            ) else { return }
            if Task.isCancelled || self.currentPayload.lessonId != activeLessonId { return }
            self.nextLesson = detail.nextLesson
            self.playlist = detail.playlist ?? []
            if !detail.title.isEmpty && self.currentPayload.lessonTitle != detail.title {
                self.currentPayload = PlayerLaunchPayload(
                    lessonId: self.currentPayload.lessonId,
                    courseId: self.currentPayload.courseId,
                    lessonTitle: detail.title,
                    courseTitle: self.currentPayload.courseTitle,
                    resumeSeconds: self.currentPayload.resumeSeconds
                )
            }
        }
    }

    func stop() {
        authTask?.cancel()
        refreshTask?.cancel()
        detailTask?.cancel()
        sourceTask?.cancel()
        if let token = timeObserverToken {
            player.removeTimeObserver(token)
            timeObserverToken = nil
        }
        statusCancellable?.cancel()
        bufferCancellable?.cancel()
        captureCancellable?.cancel()
        wantsToPlay = false
        player.pause()
        isPlaying = false
        syncProgressIfNeeded(force: true)
    }

    private func loadYouTube(automatically: Bool, resume: Double) {
        sourceTask?.cancel()
        let lessonId = currentPayload.lessonId
        sourceTask = Task {
            let embed = try? await api.fetchYouTubeEmbed(lessonId: lessonId)
            let origin = embed == nil && automatically ? await api.udvashOriginAvailable(lessonId: lessonId) : false
            guard !Task.isCancelled, currentPayload.lessonId == lessonId, !deniedAccess else { return }
            checkingServers = false
            checkingSecond = false
            if let embed { youtubeURL = embed }
            if embed != nil {
                syncProgressIfNeeded(force: true)
                youtubeStart = Int(max(0, min(86400, resume)))
                player.pause()
                player.replaceCurrentItem(with: nil)
                isFullscreen = false
                usesYouTube = true
            } else if origin {
                originAvailable = true
                switchUdvashServer(origin: true)
            } else if !automatically {
                secondFailed = true
            } else if let media {
                attachStream(media: media, seekToSeconds: resume)
            }
        }
    }

    func switchUdvashServer(origin: Bool) {
        guard originAvailable, usesOrigin != origin else { return }
        syncProgressIfNeeded(force: true)
        usesOrigin = origin
        player.pause()
        player.replaceCurrentItem(with: nil)
        media = nil
        authorize(preservePositionSeconds: currentTimeSeconds)
    }

    private var playbackMode: String? {
        originAvailable ? (usesOrigin ? "origin" : "managed") : nil
    }

    func selectAmarStudy() {
        if usesOrigin { switchUdvashServer(origin: false); return }
        guard usesYouTube else { return }
        syncProgressIfNeeded(force: true)
        usesYouTube = false
        secondFailed = false
        if let media {
            attachStream(media: media, seekToSeconds: currentTimeSeconds)
        } else if !isPreparing && !isLoadingMedia {
            retry()
        }
    }

    func selectYouTube() {
        guard youtubeURL != nil, !usesYouTube || secondFailed else { return }
        switchedManually = true
        usesYouTube = true
        player.pause()
        secondFailed = false
        checkingSecond = true
        loadYouTube(automatically: false, resume: currentTimeSeconds)
    }

    func handleSecondServerError() {
        guard usesYouTube else { return }
        if switchedManually { secondFailed = true } else { selectAmarStudy() }
    }

    func updateYouTubePosition(_ seconds: Double, _ duration: Double, ended: Bool, paused: Bool) {
        guard usesYouTube, seconds.isFinite, duration.isFinite, seconds >= 0, duration > 0, seconds <= duration else { return }
        currentTimeSeconds = seconds
        durationSeconds = duration
        hasEnded = ended
        syncProgressIfNeeded(force: ended || paused)
    }

    private func authorize(preservePositionSeconds: Double?) {
        authTask?.cancel()
        refreshTask?.cancel()
        isLoadingMedia = media == nil
        playbackError = nil
        let targetLessonId = currentPayload.lessonId
        let targetLessonTitle = currentPayload.lessonTitle
        let targetCourseTitle = currentPayload.courseTitle

        authTask = Task {
            let maxAttempts = 40
            for _ in 0..<maxAttempts {
                if Task.isCancelled { return }
                generation += 1
                let result = await api.requestLessonPlayback(
                    lessonId: targetLessonId,
                    lessonTitle: targetLessonTitle,
                    courseTitle: targetCourseTitle,
                    generation: generation,
                    mode: playbackMode
                )
                if Task.isCancelled || self.currentPayload.lessonId != targetLessonId { return }

                switch result {
                case .ready(let authorizedMedia):
                    let previousUrl = self.media?.streamUrl
                    self.media = authorizedMedia
                    self.isLoadingMedia = false
                    self.isPreparing = false
                    self.preparingMessage = nil
                    self.preparingProgressPercent = nil
                    self.playbackError = nil

                    let sameUrl = previousUrl == authorizedMedia.streamUrl
                    let targetSeek = self.currentTimeSeconds > 0 ? self.currentTimeSeconds :
                        (preservePositionSeconds ?? (sameUrl ? self.currentTimeSeconds : nil))
                    if !self.usesYouTube && !self.checkingServers {
                        self.attachStream(media: authorizedMedia, seekToSeconds: targetSeek)
                    }
                    self.scheduleProactiveRefresh(expiresAt: authorizedMedia.expiresAt)
                    return

                case .preparing(let retryAfter, let message, let pct):
                    self.isLoadingMedia = false
                    self.isPreparing = true
                    self.preparingMessage = message
                    self.preparingProgressPercent = pct
                    try? await Task.sleep(nanoseconds: UInt64(max(1, retryAfter)) * 1_000_000_000)

                case .accessDenied(let msg), .sessionExpired(let msg):
                    self.deniedAccess = true
                    self.checkingServers = false
                    self.sourceTask?.cancel()
                    self.youtubeURL = nil
                    self.usesYouTube = false
                    self.player.pause()
                    self.player.replaceCurrentItem(with: nil)
                    self.media = nil
                    self.isLoadingMedia = false
                    self.isPreparing = false
                    self.playbackError = msg
                    return

                case .failed(let msg),
                     .mediaNotLinked(let msg),
                     .pendingIntegration(let msg),
                     .mediaSourceUnavailable(let msg),
                     .unavailable(let msg),
                     .networkError(let msg):
                    self.isLoadingMedia = false
                    self.isPreparing = false
                    self.playbackError = msg
                    return
                }
            }
            self.isLoadingMedia = false
            self.isPreparing = false
            self.playbackError = "Video preparation timed out. Tap Retry to check again."
        }
    }

    private func attachStream(media: PlaybackMedia, seekToSeconds: Double?) {
        // Strict token isolation: attach ONLY the short-lived playback Bearer returned for scholar.zone.id
        let asset = AVURLAsset(
            url: media.streamUrl,
            options: ["AVURLAssetHTTPHeaderFieldsKey": media.headers]
        )
        let item = AVPlayerItem(asset: asset)
        item.preferredForwardBufferDuration = 15

        if let token = timeObserverToken {
            player.removeTimeObserver(token)
            timeObserverToken = nil
        }

        player.replaceCurrentItem(with: item)
        player.automaticallyWaitsToMinimizeStalling = true

        statusCancellable = item.publisher(for: \.status)
            .receive(on: RunLoop.main)
            .sink { [weak self] status in
                guard let self else { return }
                switch status {
                case .readyToPlay:
                    self.isBuffering = false
                    let dur = item.duration.seconds
                    if dur.isFinite && dur > 0 { self.durationSeconds = dur }
                    if let target = seekToSeconds, target > 0.5 {
                        let cm = CMTime(seconds: target, preferredTimescale: 600)
                        self.player.seek(to: cm, toleranceBefore: .zero, toleranceAfter: .zero)
                    }
                    if !self.isScreenCaptured {
                        self.wantsToPlay = true
                        self.hasEnded = false
                        self.player.playImmediately(atRate: self.playbackSpeed)
                        self.isPlaying = true
                    }
                case .failed:
                    self.isBuffering = false
                    self.wantsToPlay = false
                    self.isPlaying = false
                    self.playbackError = item.error?.localizedDescription ?? "Stream playback failed."
                default:
                    break
                }
            }

        bufferCancellable = item.publisher(for: \.isPlaybackBufferEmpty)
            .receive(on: RunLoop.main)
            .sink { [weak self] empty in
                self?.isBuffering = empty
            }

        let interval = CMTime(seconds: 0.5, preferredTimescale: 600)
        timeObserverToken = player.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
            guard let self, !self.usesYouTube else { return }
            let seconds = time.seconds
            if seconds.isFinite && seconds >= 0 {
                self.currentTimeSeconds = seconds
            }
            if let currentItem = self.player.currentItem {
                let dur = currentItem.duration.seconds
                if dur.isFinite && dur > 0 {
                    self.durationSeconds = dur
                    self.hasEnded = seconds >= max(0, dur - 0.35)
                }
                // Use AVPlayer's actual buffered range for the seek bar (never backend download %)
                if let lastRange = currentItem.loadedTimeRanges.last?.timeRangeValue {
                    let bufferedEnd = (lastRange.start + lastRange.duration).seconds
                    if bufferedEnd.isFinite && bufferedEnd >= 0 {
                        self.bufferedTimeSeconds = bufferedEnd
                    }
                }
                if currentItem.isPlaybackLikelyToKeepUp {
                    self.isBuffering = false
                }
            }
            // Keep desired playback state during buffering (.waitingToPlayAtSpecifiedRate) so the
            // Pause button never flips back to Play while loading/seeking.
            if self.player.timeControlStatus == .paused && !self.wantsToPlay {
                self.isPlaying = false
            } else if self.player.timeControlStatus == .playing {
                self.wantsToPlay = true
                self.isPlaying = true
            } else {
                self.isPlaying = self.wantsToPlay && !self.hasEnded
            }
            self.syncProgressIfNeeded(force: false)
        }
    }

    private func scheduleProactiveRefresh(expiresAt: String?) {
        guard let expiresAt,
              let expiryDate = ISO8601DateFormatter().date(from: expiresAt) else { return }
        let leadTime = max(20.0, expiryDate.timeIntervalSinceNow - 60.0)
        refreshTask = Task {
            try? await Task.sleep(nanoseconds: UInt64(leadTime) * 1_000_000_000)
            if Task.isCancelled { return }
            let keepPos = self.currentTimeSeconds
            self.authorize(preservePositionSeconds: keepPos)
        }
    }

    func togglePlayPause() {
        guard !isScreenCaptured else { return }
        let shouldPause = (wantsToPlay || player.timeControlStatus != .paused) && !hasEnded
        if shouldPause {
            wantsToPlay = false
            isPlaying = false
            player.pause()
            syncProgressIfNeeded(force: true)
        } else {
            wantsToPlay = true
            isPlaying = true
            if hasEnded || (durationSeconds > 0 && currentTimeSeconds >= durationSeconds - 0.35) {
                hasEnded = false
                currentTimeSeconds = 0
                player.seek(to: .zero, toleranceBefore: .zero, toleranceAfter: .zero)
            }
            player.playImmediately(atRate: playbackSpeed)
        }
    }

    func seek(by deltaSeconds: Double) {
        let target = max(0, min(durationSeconds > 0 ? durationSeconds : .greatestFiniteMagnitude, currentTimeSeconds + deltaSeconds))
        seek(to: target)
    }

    func seek(to seconds: Double) {
        let clamped = max(0, seconds)
        currentTimeSeconds = clamped
        isBuffering = true
        let cm = CMTime(seconds: clamped, preferredTimescale: 600)
        player.seek(to: cm, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor in
                self?.isBuffering = false
                self?.syncProgressIfNeeded(force: true)
            }
        }
    }

    func setSpeed(_ speed: Float) {
        playbackSpeed = speed
        if isPlaying {
            player.rate = speed
        }
    }

    private func syncProgressIfNeeded(force: Bool) {
        let posSec = Int64(currentTimeSeconds)
        let durSec = Int64(durationSeconds)
        guard posSec > 0 else { return }
        if force || abs(posSec - lastSyncedSecond) >= 15 {
            lastSyncedSecond = posSec
            onProgressSync?(currentPayload, posSec, durSec)
        }
    }
}

struct AVPlayerSurfaceView: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> PlayerLayerUIView {
        let view = PlayerLayerUIView()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = .resizeAspect
        view.backgroundColor = .black
        return view
    }

    func updateUIView(_ uiView: PlayerLayerUIView, context: Context) {
        if uiView.playerLayer.player !== player {
            uiView.playerLayer.player = player
        }
    }
}

final class PlayerLayerUIView: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
}

struct VideoPlayerScreenView: View {
    let payload: PlayerLaunchPayload

    @EnvironmentObject private var appState: AppState
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var scheme
    @StateObject private var controller: VideoPlayerController
    @State private var controlsVisible = true
    @State private var isScrubbing = false
    @State private var scrubFraction: Double = 0
    @State private var showSpeedPicker = false

    init(payload: PlayerLaunchPayload, onProgressSync: ((PlayerLaunchPayload, Int64, Int64) -> Void)? = nil) {
        self.payload = payload
        _controller = StateObject(wrappedValue: VideoPlayerController(payload: payload, onProgressSync: onProgressSync))
    }

    var body: some View {
        VStack(spacing: 0) {
            ZStack {
                Color.black

                if controller.isScreenCaptured {
                    VStack(spacing: 10) {
                        Image(systemName: "lock.shield.fill")
                            .font(.largeTitle)
                            .foregroundColor(.white)
                        Text(appState.strings.screenCaptureProtected)
                            .font(.headline)
                            .foregroundColor(.white)
                    }
                } else if controller.usesYouTube && controller.secondFailed {
                    VStack(spacing: 8) {
                        Text("Server 1 could not play this lesson.").foregroundStyle(.white)
                        Button("Retry", action: controller.selectYouTube).buttonStyle(.borderedProminent)
                    }
                } else if controller.usesYouTube && controller.checkingSecond {
                    ProgressView().tint(.white)
                } else if controller.usesYouTube, let url = controller.youtubeURL, !controller.secondFailed {
                    OfficialYouTubeView(url: url, start: controller.youtubeStart, onFailure: controller.handleSecondServerError) {
                        seconds, duration, ended, paused in
                        controller.updateYouTubePosition(seconds, duration, ended: ended, paused: paused)
                    }
                } else {
                    AVPlayerSurfaceView(player: controller.player)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            withAnimation(.easeInOut(duration: 0.16)) {
                                controlsVisible.toggle()
                                if !controlsVisible { showSpeedPicker = false }
                            }
                        }
                }

                if !controller.usesYouTube { overlayContent }
            }
            .clipShape(RoundedRectangle(cornerRadius: controller.isFullscreen ? 0 : 14))
            .padding(.horizontal, controller.isFullscreen ? 0 : 12)
            .frame(maxWidth: .infinity)
            .aspectRatio(controller.isFullscreen ? nil : 16.0 / 9.0, contentMode: .fit)
            .frame(maxHeight: controller.isFullscreen ? .infinity : nil)

            if !controller.isFullscreen {
                playbackServers
                LectureResourcePanel(api: appState.api, lessonId: controller.currentPayload.lessonId)
                    .padding(.horizontal, 12)
                if controller.playlist.count > 1 { playlistPanel }
                lessonDetailsPanel
            }
        }
        .background(controller.isFullscreen ? Color.black.ignoresSafeArea() : AmarTheme.background(for: scheme).ignoresSafeArea())
        .statusBarHidden(controller.isFullscreen)
        .onAppear {
            controller.start { lessonId in
                appState.continueWatching.first(where: { $0.lessonId == lessonId })?.positionSeconds ?? 0
            }
        }
        .onDisappear {
            controller.stop()
        }
    }

    private var playbackServers: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                if controller.youtubeURL != nil {
                    serverButton(1, name: "YouTube", selected: controller.usesYouTube, action: controller.selectYouTube)
                } else if controller.originAvailable {
                    serverButton(1, name: "Udvash", selected: controller.usesOrigin) { controller.switchUdvashServer(origin: true) }
                }
                serverButton(2, name: "AmarStudy media", selected: !controller.usesYouTube && !controller.usesOrigin, action: controller.selectAmarStudy)
            }
            if controller.usesYouTube && controller.isPreparing {
                Text("Preparing Server 2").font(.footnote).foregroundStyle(.secondary)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private func serverButton(_ number: Int, name: String, selected: Bool, action: @escaping () -> Void) -> some View {
        let choice = Button("Server \(number)", action: action)
            .buttonStyle(.borderedProminent)
            .tint(selected ? AmarTheme.brandOrange : Color.gray)
            .accessibilityAddTraits(selected ? .isSelected : [])
        if appState.isAdmin {
            choice.contextMenu { Button(name) {}.disabled(true) }
        } else {
            choice
        }
    }

    private var playlistPanel: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 6) {
                Text("Playlist").font(.headline)
                ForEach(controller.playlist) { item in
                    Button(item.title) { controller.openPlaylistLesson(item) }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .disabled(item.id == controller.currentPayload.lessonId)
                }
            }
        }
        .frame(maxHeight: 170)
        .padding(.horizontal, 16)
    }

    @ViewBuilder
    private var overlayContent: some View {
        if controller.isPreparing {
            VStack(spacing: 10) {
                ProgressView()
                    .tint(AmarTheme.brandOrangeLight)
                    .scaleEffect(1.2)
                Text(appState.strings.gettingVideoReady)
                    .font(.headline)
                    .foregroundColor(.white)
                if let msg = controller.preparingMessage {
                    Text(msg)
                        .font(.caption)
                        .foregroundColor(.white.opacity(0.85))
                }
                if let pct = controller.preparingProgressPercent {
                    ProgressView(value: Double(pct) / 100.0)
                        .tint(AmarTheme.brandOrangeLight)
                        .frame(maxWidth: 200)
                    Text("\(pct)% prepared")
                        .font(.caption2.monospacedDigit())
                        .foregroundColor(.white.opacity(0.8))
                } else {
                    Text("Checking automatically…")
                        .font(.caption2)
                        .foregroundColor(.white.opacity(0.8))
                }
            }
            .padding(20)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color.black.opacity(0.84))
            .overlay(alignment: .topLeading) {
                closeButton.padding(10)
            }
        } else if let error = controller.playbackError {
            VStack(spacing: 12) {
                Image(systemName: "wifi.exclamationmark")
                    .font(.title)
                    .foregroundColor(.white)
                Text(appState.strings.videoErrorTitle)
                    .font(.headline)
                    .foregroundColor(.white)
                Text(error)
                    .font(.caption)
                    .foregroundColor(.white.opacity(0.85))
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 16)
                Button {
                    controller.retry()
                } label: {
                    Label(appState.strings.retry, systemImage: "arrow.clockwise")
                        .font(.subheadline.bold())
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .background(AmarTheme.brandOrange)
                        .foregroundColor(.white)
                        .clipShape(Capsule())
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color.black.opacity(0.86))
            .overlay(alignment: .topLeading) {
                closeButton.padding(10)
            }
        } else if controlsVisible {
            VStack {
                // Top bar
                HStack(spacing: 10) {
                    closeButton
                    VStack(alignment: .leading, spacing: 2) {
                        Text(controller.currentPayload.lessonTitle)
                            .font(.subheadline.bold())
                            .foregroundColor(.white)
                            .lineLimit(1)
                        if controller.isFullscreen && !controller.currentPayload.courseTitle.isEmpty {
                            Text(controller.currentPayload.courseTitle)
                                .font(.caption2)
                                .foregroundColor(.white.opacity(0.78))
                                .lineLimit(1)
                        }
                    }
                    Spacer()
                    if let bgLabel = backgroundTransferLabel {
                        Text(bgLabel)
                            .font(.caption2.weight(.semibold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Color.white.opacity(0.18))
                            .clipShape(Capsule())
                    }
                }
                .padding(.horizontal, 12)
                .padding(.top, 10)

                Spacer()

                // Center transport controls: -10s, Play/Pause, +10s (all >= 48pt targets)
                HStack(spacing: 28) {
                    Button {
                        controller.seek(by: -10)
                    } label: {
                        Image(systemName: "gobackward.10")
                            .font(.title2.weight(.semibold))
                            .foregroundColor(.white)
                            .frame(width: 48, height: 48)
                            .background(Color.black.opacity(0.45))
                            .clipShape(Circle())
                    }
                    .accessibilityLabel("Rewind 10 seconds")

                    ZStack {
                        if controller.isBuffering || controller.isLoadingMedia {
                            ProgressView()
                                .tint(.white)
                                .scaleEffect(1.6)
                                .allowsHitTesting(false)
                        }
                        Button {
                            controller.togglePlayPause()
                        } label: {
                            Image(systemName: controller.hasEnded ? "arrow.counterclockwise" : (controller.isPlaying ? "pause.fill" : "play.fill"))
                                .font(.title.bold())
                                .foregroundColor(.white)
                                .frame(width: 64, height: 64)
                                .background(AmarTheme.brandOrange)
                                .clipShape(Circle())
                                .shadow(color: Color.black.opacity(0.35), radius: 8, y: 3)
                        }
                        .buttonStyle(.plain)
                        .contentShape(Circle())
                        .accessibilityLabel(controller.hasEnded ? "Replay" : (controller.isPlaying ? "Pause" : "Play"))
                    }

                    Button {
                        controller.seek(by: 10)
                    } label: {
                        Image(systemName: "goforward.10")
                            .font(.title2.weight(.semibold))
                            .foregroundColor(.white)
                            .frame(width: 48, height: 48)
                            .background(Color.black.opacity(0.45))
                            .clipShape(Circle())
                    }
                    .accessibilityLabel("Forward 10 seconds")
                }

                Spacer()

                // Bottom buffered seek bar + elapsed/total time + speed + fullscreen
                VStack(spacing: 6) {
                    if showSpeedPicker {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 6) {
                                ForEach(VideoPlayerController.speedOptions, id: \.self) { speed in
                                    Button {
                                        controller.setSpeed(speed)
                                        showSpeedPicker = false
                                    } label: {
                                        Text("\(String(format: "%.2gx", speed))")
                                            .font(.caption.bold())
                                            .foregroundColor(.white)
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 6)
                                            .background(controller.playbackSpeed == speed ? AmarTheme.brandOrange : Color.white.opacity(0.16))
                                            .clipShape(Capsule())
                                    }
                                }
                            }
                            .padding(.horizontal, 12)
                        }
                    }

                    bufferedSeekBar
                        .padding(.horizontal, 12)

                    HStack {
                        Text("\(formatPlaybackDuration(seconds: controller.currentTimeSeconds)) / \(formatPlaybackDuration(seconds: controller.durationSeconds))")
                            .font(.caption.monospacedDigit().weight(.medium))
                            .foregroundColor(.white)

                        Spacer()

                        if controller.nextLesson != nil {
                            Button {
                                controller.openNextLesson()
                            } label: {
                                Label(appState.strings.nextClassLabel, systemImage: "forward.end.fill")
                                    .font(.caption.bold())
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(AmarTheme.brandOrange)
                                    .clipShape(Capsule())
                            }
                            .frame(minHeight: 44)
                        }

                        Button {
                            showSpeedPicker.toggle()
                        } label: {
                            Text(String(format: "%.2gx", controller.playbackSpeed))
                                .font(.caption.bold())
                                .foregroundColor(.white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(Color.white.opacity(0.18))
                                .clipShape(Capsule())
                        }
                        .frame(minWidth: 44, minHeight: 44)

                        Button {
                            withAnimation(.easeInOut(duration: 0.2)) {
                                controller.isFullscreen.toggle()
                            }
                        } label: {
                            Image(systemName: controller.isFullscreen ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right")
                                .foregroundColor(.white)
                                .frame(width: 48, height: 48)
                        }
                        .accessibilityLabel(controller.isFullscreen ? "Exit fullscreen" : "Enter fullscreen")
                    }
                    .padding(.horizontal, 12)
                    .padding(.bottom, 8)
                }
            }
            .background(
                LinearGradient(
                    colors: [Color.black.opacity(0.72), Color.black.opacity(0.18), Color.black.opacity(0.82)],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .contentShape(Rectangle())
                .onTapGesture {
                    withAnimation(.easeInOut(duration: 0.16)) {
                        controlsVisible = false
                        showSpeedPicker = false
                    }
                }
            )
        } else if controller.isBuffering {
            ProgressView()
                .tint(.white)
                .padding(12)
                .background(Color.black.opacity(0.55))
                .clipShape(Circle())
        }
    }

    private var closeButton: some View {
        Button {
            if controller.isFullscreen {
                controller.isFullscreen = false
            } else {
                controller.stop()
                dismiss()
            }
        } label: {
            Image(systemName: "chevron.left")
                .font(.headline.bold())
                .foregroundColor(.white)
                .frame(width: 44, height: 44)
                .background(Color.black.opacity(0.45))
                .clipShape(Circle())
        }
        .accessibilityLabel("Back")
    }

    private var bufferedSeekBar: some View {
        GeometryReader { geo in
            let dur = max(controller.durationSeconds, 1)
            let playedFrac = isScrubbing ? scrubFraction : min(max(controller.currentTimeSeconds / dur, 0), 1)
            let bufferedFrac = min(max(controller.bufferedTimeSeconds / dur, 0), 1)

            ZStack(alignment: .leading) {
                Capsule()
                    .fill(Color.white.opacity(0.25))
                    .frame(height: 5)
                Capsule()
                    .fill(Color.white.opacity(0.58))
                    .frame(width: geo.size.width * bufferedFrac, height: 5)
                Capsule()
                    .fill(AmarTheme.brandOrangeLight)
                    .frame(width: geo.size.width * playedFrac, height: 5)
                Circle()
                    .fill(Color.white)
                    .frame(width: isScrubbing ? 16 : 12, height: isScrubbing ? 16 : 12)
                    .offset(x: max(0, min(geo.size.width - 14, geo.size.width * playedFrac - 7)))
            }
            .frame(height: 36)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        isScrubbing = true
                        scrubFraction = min(max(value.location.x / max(geo.size.width, 1), 0), 1)
                    }
                    .onEnded { _ in
                        isScrubbing = false
                        controller.seek(to: scrubFraction * dur)
                    }
            )
        }
        .frame(height: 36)
    }

    private var backgroundTransferLabel: String? {
        guard let media = controller.media else { return nil }
        if media.phase == "downloading" {
            if let pct = media.downloadProgressPercent { return "Caching \(pct)%" }
            return "Caching…"
        }
        if media.phase == "uploading" {
            if let pct = media.uploadProgressPercent { return "Backup \(pct)%" }
            return "Backing up…"
        }
        return nil
    }

    private var lessonDetailsPanel: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(controller.currentPayload.lessonTitle)
                        .font(.title3.bold())
                    if !controller.currentPayload.courseTitle.isEmpty {
                        Text(controller.currentPayload.courseTitle)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                }

                if let next = controller.nextLesson {
                    Button {
                        controller.openNextLesson()
                    } label: {
                        HStack(spacing: 12) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(appState.strings.nextClassLabel)
                                    .font(.caption.bold())
                                    .foregroundColor(.white.opacity(0.85))
                                Text(next.title)
                                    .font(.subheadline.bold())
                                    .foregroundColor(.white)
                                    .lineLimit(1)
                            }
                            Spacer()
                            Image(systemName: "forward.end.fill")
                                .font(.headline)
                                .foregroundColor(.white)
                        }
                        .padding(14)
                        .background(AmarTheme.primary(for: scheme))
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }

                // Stream metadata badges — Delivery Source (Telegram / Origin / Direct) is strictly ADMIN-ONLY!
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        Text(controller.media?.isHls == true ? "HLS Adaptive" : (controller.media != nil ? "Authorized Stream" : "Protected Lesson"))
                            .font(.caption.weight(.semibold))
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(AmarTheme.primary(for: scheme).opacity(0.14))
                            .foregroundColor(AmarTheme.primary(for: scheme))
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                        if let adminSourceLabel = VideoSourceVisibility.displayLabel(
                            deliverySource: controller.media?.deliverySource,
                            isAdmin: appState.isAdmin
                        ) {
                            Text(adminSourceLabel)
                                .font(.caption.weight(.semibold))
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(AmarTheme.secondary(for: scheme).opacity(0.16))
                                .foregroundColor(AmarTheme.secondary(for: scheme))
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        }

                        Label(appState.strings.screenCaptureProtected, systemImage: "shield.lefthalf.filled")
                            .font(.caption)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(AmarTheme.surfaceVariant(for: scheme))
                            .foregroundStyle(.secondary)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                }

                // Playback Speed Card
                VStack(alignment: .leading, spacing: 10) {
                    Label(appState.strings.playbackSpeed, systemImage: "speedometer")
                        .font(.subheadline.bold())
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(VideoPlayerController.speedOptions, id: \.self) { speed in
                                Button {
                                    controller.setSpeed(speed)
                                } label: {
                                    Text(String(format: "%.2gx", speed))
                                        .font(.caption.bold())
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 8)
                                        .foregroundColor(controller.playbackSpeed == speed ? .white : .primary)
                                        .background(controller.playbackSpeed == speed ? AmarTheme.primary(for: scheme) : AmarTheme.surfaceVariant(for: scheme))
                                        .clipShape(Capsule())
                                }
                            }
                        }
                    }
                }
                .padding(14)
                .background(AmarTheme.surface(for: scheme))
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .padding(16)
            .frame(maxWidth: 720)
            .frame(maxWidth: .infinity)
        }
    }
}
