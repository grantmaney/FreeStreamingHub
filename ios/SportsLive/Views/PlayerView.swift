import AVKit
import SwiftUI

/// One game full screen: Apple's controls (Picture in Picture, AirPlay), the live score on
/// top, and the Cast button. While a Chromecast plays it, the phone is a remote.
struct PlayerView: View {
    @StateObject private var model: StreamPlayer
    @ObservedObject private var cast = Cast.shared
    @ObservedObject private var store = LiveStore.shared
    let close: () -> Void
    @State private var chrome = true
    @State private var chromeTask: Task<Void, Never>?
    @State private var castStarted = false
    @State private var external = false
    @State private var extObs: NSKeyValueObservation?

    init(item: LiveStore.Item, close: @escaping () -> Void) {
        _model = StateObject(wrappedValue: StreamPlayer(item: item, external: true))
        self.close = close
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if cast.connected && castStarted {
                CastRemote(title: model.item.title, game: model.game)
            } else {
                VideoSurface(player: model.player, onTap: showChrome).ignoresSafeArea()
                if external {
                    Label("Playing on AirPlay", systemImage: "airplayvideo").font(.body(16, .semibold)).foregroundStyle(.white)
                }
                switch model.phase {
                case .loading:
                    VStack(spacing: 12) {
                        ProgressView().tint(Hub.amber)
                        Text("Starting the stream…").font(.body(15, .semibold)).foregroundStyle(Hub.textDim)
                    }
                case .failed(let msg):
                    VStack(spacing: 16) {
                        Image(systemName: "exclamationmark.triangle").font(.system(size: 32)).foregroundStyle(Hub.amber)
                        Text(msg).font(.body(16)).foregroundStyle(.white).multilineTextAlignment(.center).frame(maxWidth: 420)
                        HStack {
                            Button("Try again") { model.retry() }.buttonStyle(HubButtonStyle())
                            Button("Close") { close() }.buttonStyle(HubButtonStyle(primary: false))
                        }
                    }
                    .padding(30)
                case .playing:
                    EmptyView()
                }
            }
            topBar
        }
        .statusBarHidden(!chrome)
        .persistentSystemOverlays(.hidden)
        .task { await model.start() }
        .onAppear {
            showChrome()
            Orientation.set(.landscape)
            extObs = model.player.observe(\.isExternalPlaybackActive, options: [.initial, .new]) { p, _ in
                let on = p.isExternalPlaybackActive
                Task { @MainActor in
                    if on != external { StreamProxy.shared.log(on ? "AirPlay: video playing on the TV" : "AirPlay: video back on the phone") }
                    external = on
                }
            }
        }
        .onDisappear {
            model.stop()
            if castStarted { cast.stopCasting() }
            Orientation.set(.allButUpsideDown)
        }
        .onChange(of: cast.connected) { _, on in if on { startCasting() } else if castStarted { stopCasting() } }
        .onChange(of: model.phase) { _, p in if p == .playing && cast.connected && !castStarted { startCasting() } }
    }

    private var topBar: some View {
        VStack {
            HStack(spacing: 14) {
                Button(action: close) {
                    Image(systemName: "xmark").font(.system(size: 17, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 40, height: 40).background(.black.opacity(0.45), in: Circle())
                }
                .accessibilityLabel("Close")
                ScoreLine(game: model.game, title: model.item.title)
                Spacer()
                CastButton().frame(width: 30, height: 30)
                AirPlayButton().frame(width: 32, height: 32)
            }
            .padding(.horizontal, 16).padding(.top, 8)
            .background(LinearGradient(colors: [.black.opacity(0.6), .clear], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea().allowsHitTesting(false))
            Spacer()
        }
        .opacity(chrome || model.phase != .playing || castStarted ? 1 : 0)
        .animation(.easeInOut(duration: 0.25), value: chrome)
    }

    private func showChrome() {
        chrome = true
        chromeTask?.cancel()
        chromeTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            if !Task.isCancelled { chrome = false }
        }
    }

    private func startCasting() {
        guard let url = model.tvURL else { return }
        model.player.pause()
        castStarted = true
        let session = model.session
        Task { @MainActor in
            // The piece format is known once the phone has read a track playlist (normally at once).
            var fmp4 = StreamProxy.shared.piecesAreFMP4(session)
            for _ in 0..<20 where fmp4 == nil {
                try? await Task.sleep(nanoseconds: 250_000_000)
                fmp4 = StreamProxy.shared.piecesAreFMP4(session)
            }
            cast.load(url: url, title: model.item.title, subtitle: model.item.league, poster: model.game?.home.logo,
                      startAt: 0, subtitles: nil, fmp4: fmp4)
        }
    }

    private func stopCasting() {
        castStarted = false
        model.player.play()
    }
}

/// What the phone shows while a Chromecast plays the game: a remote.
struct CastRemote: View {
    let title: String
    let game: Game?
    @ObservedObject private var cast = Cast.shared
    @State private var muted = false

    var body: some View {
        VStack(spacing: 22) {
            Spacer()
            if let g = game {
                HStack(spacing: 28) {
                    TeamLogo(url: g.away.logo, size: 64)
                    Text("\(g.away.score ?? "")  –  \(g.home.score ?? "")").font(.display(48)).monospacedDigit().foregroundStyle(.white)
                    TeamLogo(url: g.home.logo, size: 64)
                }
                Text(g.detail).font(.body(15, .semibold)).foregroundStyle(Hub.textDim)
            } else {
                Text(title).font(.display(36)).foregroundStyle(.white).multilineTextAlignment(.center)
            }
            Label("Playing on \(cast.deviceName ?? "Chromecast")", systemImage: "tv.and.mediabox")
                .font(.body(16, .semibold)).foregroundStyle(Hub.amber)
            HStack(spacing: 44) {
                Button { cast.togglePlay() } label: { Image(systemName: cast.playing ? "pause.fill" : "play.fill").font(.system(size: 40)) }
                Button { muted.toggle(); cast.setMuted(muted) } label: {
                    Image(systemName: muted ? "speaker.slash.fill" : "speaker.wave.2.fill").font(.system(size: 30))
                }
            }
            .foregroundStyle(.white)
            Button("Stop casting") { cast.stopCasting() }.buttonStyle(HubButtonStyle(primary: false))
            Spacer()
        }
        .padding(30)
    }
}

/// AVPlayerViewController (Picture in Picture, AirPlay), with a tap watcher for the app's own buttons.
struct VideoSurface: UIViewControllerRepresentable {
    let player: AVPlayer
    let onTap: () -> Void

    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let vc = AVPlayerViewController()
        vc.player = player
        vc.allowsPictureInPicturePlayback = true
        vc.canStartPictureInPictureAutomaticallyFromInline = true
        vc.updatesNowPlayingInfoCenter = true
        vc.entersFullScreenWhenPlaybackBegins = false
        vc.exitsFullScreenWhenPlaybackEnds = false
        vc.videoGravity = .resizeAspect
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.tapped))
        tap.cancelsTouchesInView = false
        tap.delegate = context.coordinator
        vc.view.addGestureRecognizer(tap)
        return vc
    }

    func updateUIViewController(_ vc: AVPlayerViewController, context: Context) {
        context.coordinator.onTap = onTap
        if vc.player !== player { vc.player = player }
    }

    func makeCoordinator() -> Coordinator { Coordinator(onTap: onTap) }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var onTap: () -> Void
        init(onTap: @escaping () -> Void) { self.onTap = onTap }
        @objc func tapped() { onTap() }
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
    }
}
