import AVKit
import SwiftUI

/// Plays one game: its links in order through StreamProxy. When a link fails or stalls, the
/// next one is tried; when all have, the game's page is checked again for fresh links (as the
/// TV's player does), and only then does it give up. Used by the single player and by each
/// Multi-View box.
@MainActor
final class StreamPlayer: ObservableObject, Identifiable {
    enum Phase: Equatable { case loading, playing, failed(String) }

    let id = UUID()
    let player = AVPlayer()
    @Published private(set) var phase: Phase = .loading
    @Published private(set) var buffering = true
    @Published private(set) var isPlaying = false
    @Published var item: LiveStore.Item
    private(set) var session = ""
    private var streams: [LiveEvent] = []
    private var index = 0
    private var triedFresh = false
    private var statusObs: NSKeyValueObservation?
    private var rateObs: NSKeyValueObservation?
    private var stallTask: Task<Void, Never>?
    private var endObserver: NSObjectProtocol?
    private var started = false

    /// [external]: allow AirPlay to take the video (single player). Multi-View boxes keep it on
    /// the phone, which draws them on the TV's own screen instead.
    init(item: LiveStore.Item, external: Bool) {
        self.item = item
        player.allowsExternalPlayback = external
        player.usesExternalPlaybackWhileExternalScreenIsActive = external
        player.preventsDisplaySleepDuringVideoPlayback = true
        rateObs = player.observe(\.timeControlStatus, options: [.initial, .new]) { [weak self] p, _ in
            let s = p.timeControlStatus
            Task { @MainActor in self?.statusChanged(s) }
        }
    }

    var current: LiveEvent? { streams.indices.contains(index) ? streams[index] : nil }

    func start() async {
        guard !started else { return }
        started = true
        streams = item.streams
        await play(0)
    }

    func stop() {
        stallTask?.cancel()
        player.pause()
        player.replaceCurrentItem(with: nil)
        if let o = endObserver { NotificationCenter.default.removeObserver(o) }
    }

    /// Tries again from the first link, with a fresh check of the game page.
    func retry() {
        triedFresh = false
        phase = .loading
        Task { await failed() }
    }

    /// The address a TV (AirPlay, Chromecast) loads the current link from.
    var tvURL: URL? {
        guard let s = current else { return nil }
        return StreamProxy.shared.playlistURL(s.url, session: session, forTV: true)
    }

    private func play(_ i: Int) async {
        guard streams.indices.contains(i), await StreamProxy.shared.ready() else {
            phase = .failed("No stream for this game right now.")
            return
        }
        index = i
        phase = .loading
        let s = streams[i]
        session = StreamProxy.shared.open(referer: s.referer, origin: s.origin)
        guard let url = StreamProxy.shared.playlistURL(s.url, session: session, forTV: true)
                ?? StreamProxy.shared.playlistURL(s.url, session: session, forTV: false) else { return }
        let it = AVPlayerItem(url: url)
        it.preferredForwardBufferDuration = 8
        statusObs = it.observe(\.status, options: [.new]) { [weak self] it, _ in
            let st = it.status
            Task { @MainActor in
                if st == .failed { Demo.diag("player: link \(i + 1) failed"); await self?.failed() }
                if st == .readyToPlay { Demo.diag("player: link \(i + 1) ready"); self?.phase = .playing }
            }
        }
        if let o = endObserver { NotificationCenter.default.removeObserver(o) }
        // A live stream that "ends" has stopped: try the next link.
        endObserver = NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: it, queue: .main) { [weak self] _ in
            Task { @MainActor in await self?.failed() }
        }
        player.replaceCurrentItem(with: it)
        player.play()
    }

    private func statusChanged(_ s: AVPlayer.TimeControlStatus) {
        isPlaying = s == .playing
        buffering = s == .waitingToPlayAtSpecifiedRate
        stallTask?.cancel()
        // Stuck buffering for 25 s counts as a dead link.
        if buffering && player.currentItem != nil {
            stallTask = Task { [weak self] in
                try? await Task.sleep(nanoseconds: 25_000_000_000)
                guard !Task.isCancelled, let self, self.buffering else { return }
                Demo.diag("player: stalled")
                await self.failed()
            }
        }
    }

    private func failed() async {
        if index + 1 < streams.count {
            await play(index + 1)
        } else if !triedFresh {
            triedFresh = true
            phase = .loading
            let fresh = await LiveStore.shared.freshStreams(for: item, failed: current)
            if fresh.isEmpty {
                phase = .failed("This stream stopped and no other link is up right now.")
            } else {
                streams = fresh
                await play(0)
            }
        } else {
            phase = .failed("This stream stopped and no other link is up right now.")
        }
    }

    /// The game as it is now (scores move on), from Home's list.
    var game: Game? { LiveStore.shared.item(item.id)?.game ?? item.game }
}

/// The score strip: "BUF 21  17 KC · Q3 5:32".
struct ScoreLine: View {
    let game: Game?
    let title: String
    var body: some View {
        if let g = game, g.state != .upcoming {
            HStack(spacing: 6) {
                if g.state == .live { LiveBadge() }
                Text("\(g.away.abbr) \(g.away.score ?? "")  \(g.home.score ?? "") \(g.home.abbr)").monospacedDigit()
                Text("· " + g.detail).foregroundStyle(.white.opacity(0.75))
            }
            .font(.body(14, .bold)).foregroundStyle(.white).lineLimit(1)
        } else {
            Text(title).font(.body(14, .bold)).foregroundStyle(.white).lineLimit(1)
        }
    }
}

/// An AVPlayer drawn in a plain layer (Multi-View boxes, the TV's screen).
struct PlayerLayerView: UIViewRepresentable {
    let player: AVPlayer
    var fill = false

    final class LayerView: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    }

    func makeUIView(context: Context) -> LayerView {
        let v = LayerView()
        v.backgroundColor = .black
        v.playerLayer.player = player
        v.playerLayer.videoGravity = fill ? .resizeAspectFill : .resizeAspect
        return v
    }

    func updateUIView(_ v: LayerView, context: Context) {
        if v.playerLayer.player !== player { v.playerLayer.player = player }
    }
}

/// Apple's AirPlay button.
struct AirPlayButton: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let v = AVRoutePickerView()
        v.tintColor = .white
        v.activeTintColor = UIColor(Hub.amber)
        v.prioritizesVideoDevices = true
        return v
    }
    func updateUIView(_ v: AVRoutePickerView, context: Context) {}
}

/// iPhone: players turn the screen sideways (and back when they close). iPad stays as it is.
@MainActor
enum Orientation {
    static func set(_ o: UIInterfaceOrientationMask) {
        guard UIDevice.current.userInterfaceIdiom == .phone,
              let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
                .first(where: { $0.session.role == .windowApplication }) else { return }
        AppDelegate.orientations = o
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: o == .landscape ? .landscapeRight : .portrait)) { _ in }
        scene.keyWindow?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
    }
}
