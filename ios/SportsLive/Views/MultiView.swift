import AVKit
import SwiftUI

/// Multi-View's state, shared by the phone's screen and the TV's (AirPlay Screen Mirroring):
/// up to 4 games, the one you hear, and the one made big (if any).
@MainActor
final class MultiView: ObservableObject {
    static let shared = MultiView()
    @Published private(set) var boxes: [StreamPlayer] = []
    @Published var active = 0 { didSet { applySound() } }
    @Published var expanded: Int?
    /// A TV is connected as a second screen: the grid is drawn there.
    @Published var tvConnected = false

    func start(_ items: [LiveStore.Item]) {
        stop()
        boxes = items.prefix(4).map { StreamPlayer(item: $0, external: false) }
        active = 0
        expanded = nil
        for b in boxes { Task { await b.start() } }
        applySound()
        Demo.diag("multi: \(boxes.count) boxes")
    }

    func stop() {
        boxes.forEach { $0.stop() }
        boxes = []
    }

    func remove(_ i: Int) {
        guard boxes.indices.contains(i) else { return }
        boxes[i].stop()
        boxes.remove(at: i)
        expanded = nil
        active = min(active, max(0, boxes.count - 1))
    }

    /// Only the box you're on plays its sound (the others play muted, as on the TV).
    private func applySound() {
        for (i, b) in boxes.enumerated() { b.player.isMuted = i != active }
    }
}

/// The phone's Multi-View screen: the grid, or (with a TV connected) the controls.
struct MultiViewScreen: View {
    let items: [LiveStore.Item]
    let close: () -> Void
    @ObservedObject private var mv = MultiView.shared
    @State private var chrome = true

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if mv.tvConnected {
                TVControls(close: close)
            } else {
                MultiGrid(boxes: mv.boxes, active: mv.active, expanded: mv.expanded, showTitles: true) { i in
                    if mv.active == i { chrome.toggle() } else { mv.active = i }
                } doubleTap: { i in
                    mv.expanded = mv.expanded == i ? nil : i
                }
                .ignoresSafeArea()
                if chrome { phoneBar }
            }
        }
        .statusBarHidden(true)
        .persistentSystemOverlays(.hidden)
        .onAppear {
            MultiView.shared.start(items)
            if !mv.tvConnected { Orientation.set(.landscape) }
        }
        .onDisappear {
            MultiView.shared.stop()
            Orientation.set(.allButUpsideDown)
        }
    }

    private var phoneBar: some View {
        VStack {
            HStack(spacing: 12) {
                Button(action: close) {
                    Image(systemName: "xmark").font(.system(size: 16, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 38, height: 38).background(.black.opacity(0.5), in: Circle())
                }
                .accessibilityLabel("Close")
                Text("Tap a game to hear it · double-tap to make it big")
                    .font(.body(12, .semibold)).foregroundStyle(.white.opacity(0.85))
                    .padding(.horizontal, 10).padding(.vertical, 6).background(.black.opacity(0.5), in: Capsule())
                Spacer()
                Menu {
                    Text("Multi-View goes to a TV with AirPlay Screen Mirroring: open Control Center › Screen Mirroring › your TV.")
                } label: {
                    Image(systemName: "airplayvideo").font(.system(size: 17)).foregroundStyle(.white)
                        .frame(width: 38, height: 38).background(.black.opacity(0.5), in: Circle())
                }
            }
            .padding(.horizontal, 14).padding(.top, 8)
            Spacer()
        }
    }
}

/// The phone while the grid is on the TV: pick the game you hear, make one big, remove one.
struct TVControls: View {
    let close: () -> Void
    @ObservedObject private var mv = MultiView.shared

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Label("Multi-View is on your TV", systemImage: "tv").font(.body(17, .bold)).foregroundStyle(Hub.amber)
                Spacer()
                Button("Close", action: close).buttonStyle(HubButtonStyle(primary: false))
            }
            Text("Tap a game to hear it. Tap the expand button to show it big on the TV.")
                .font(.body(14)).foregroundStyle(Hub.textDim)
            ScrollView {
                VStack(spacing: 10) {
                    ForEach(Array(mv.boxes.enumerated()), id: \.element.id) { i, b in
                        BoxControl(box: b, active: mv.active == i, isBig: mv.expanded == i,
                                   hear: { mv.active = i },
                                   toggleBig: { mv.expanded = mv.expanded == i ? nil : i },
                                   remove: mv.boxes.count > 1 ? { mv.remove(i) } : nil)
                    }
                }
            }
        }
        .padding(20)
    }
}

struct BoxControl: View {
    @ObservedObject var box: StreamPlayer
    let active: Bool
    let isBig: Bool
    let hear: () -> Void
    let toggleBig: () -> Void
    let remove: (() -> Void)?

    var body: some View {
        HStack(spacing: 12) {
            Button(action: hear) {
                HStack(spacing: 10) {
                    Image(systemName: active ? "speaker.wave.2.fill" : "speaker.slash").foregroundStyle(active ? Hub.amber : Hub.textFaint)
                        .frame(width: 26)
                    VStack(alignment: .leading, spacing: 3) {
                        ScoreLine(game: box.game, title: box.item.title)
                        if case .failed = box.phase { Text("Stream stopped").font(.body(12)).foregroundStyle(Hub.amber) }
                    }
                    Spacer()
                }
            }
            .buttonStyle(.plain)
            Button(action: toggleBig) { Image(systemName: isBig ? "rectangle.grid.2x2" : "arrow.up.left.and.arrow.down.right") }
                .foregroundStyle(.white)
            if let remove { Button(action: remove) { Image(systemName: "xmark.circle") }.foregroundStyle(Hub.textFaint) }
        }
        .padding(14)
        .background(Hub.surface, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(active ? Hub.amber : Hub.line, lineWidth: active ? 2 : 1))
    }
}

/// The grid for 1 to 4 boxes, as on the TV: two side by side, one big + two small, or 2×2
/// (stacked instead when the screen is taller than wide). One box can be made big.
struct MultiGrid: View {
    let boxes: [StreamPlayer]
    let active: Int
    let expanded: Int?
    var showTitles = true
    var tap: (Int) -> Void = { _ in }
    var doubleTap: (Int) -> Void = { _ in }

    var body: some View {
        GeometryReader { geo in
            let frames = Self.layout(count: boxes.count, expanded: expanded, in: geo.size)
            ZStack(alignment: .topLeading) {
                ForEach(Array(boxes.enumerated()), id: \.element.id) { i, b in
                    if i < frames.count, frames[i].width > 0 {
                        Tile(box: b, active: i == active && boxes.count > 1, showTitle: showTitles)
                            .frame(width: frames[i].width, height: frames[i].height)
                            .offset(x: frames[i].minX, y: frames[i].minY)
                            .onTapGesture(count: 2) { doubleTap(i) }
                            .onTapGesture { tap(i) }
                    }
                }
            }
            .animation(.easeInOut(duration: 0.25), value: expanded)
        }
        .background(Color.black)
    }

    /// Box frames (a hidden box gets a zero frame, so its player keeps going).
    static func layout(count: Int, expanded: Int?, in size: CGSize) -> [CGRect] {
        let w = size.width, h = size.height, gap: CGFloat = 4
        if let e = expanded, e < count {
            return (0..<count).map { $0 == e ? CGRect(origin: .zero, size: size) : .zero }
        }
        func fit(_ r: CGRect) -> CGRect {   // a 16:9 box centered in r
            let bw = min(r.width, r.height * 16 / 9), bh = bw * 9 / 16
            return CGRect(x: r.midX - bw / 2, y: r.midY - bh / 2, width: bw, height: bh)
        }
        let tall = h > w
        switch count {
        case 0: return []
        case 1: return [fit(CGRect(origin: .zero, size: size))]
        case 2:
            return tall
                ? [fit(CGRect(x: 0, y: 0, width: w, height: h / 2 - gap / 2)), fit(CGRect(x: 0, y: h / 2 + gap / 2, width: w, height: h / 2 - gap / 2))]
                : [fit(CGRect(x: 0, y: 0, width: w / 2 - gap / 2, height: h)), fit(CGRect(x: w / 2 + gap / 2, y: 0, width: w / 2 - gap / 2, height: h))]
        case 3 where !tall:
            let bigW = w * 2 / 3 - gap / 2, smallW = w / 3 - gap / 2
            return [fit(CGRect(x: 0, y: 0, width: bigW, height: h)),
                    fit(CGRect(x: bigW + gap, y: 0, width: smallW, height: h / 2 - gap / 2)),
                    fit(CGRect(x: bigW + gap, y: h / 2 + gap / 2, width: smallW, height: h / 2 - gap / 2))]
        default:
            let cw = w / 2 - gap / 2, ch = h / 2 - gap / 2
            return (0..<min(count, 4)).map { i in
                fit(CGRect(x: CGFloat(i % 2) * (cw + gap), y: CGFloat(i / 2) * (ch + gap), width: cw, height: ch))
            }
        }
    }
}

/// One box: the video, a frame when it's the one you hear, its score and its own spinner/error.
struct Tile: View {
    @ObservedObject var box: StreamPlayer
    let active: Bool
    var showTitle = true

    var body: some View {
        ZStack {
            PlayerLayerView(player: box.player)
            if box.phase == .loading || (box.buffering && box.phase == .playing) {
                ProgressView().tint(.white)
            }
            if case .failed = box.phase {
                VStack(spacing: 8) {
                    Text("Stream stopped").font(.body(13, .semibold)).foregroundStyle(.white)
                    Button("Try again") { box.retry() }.font(.body(13, .bold)).foregroundStyle(Hub.amber)
                }
            }
            if showTitle {
                VStack {
                    Spacer()
                    HStack(spacing: 6) {
                        if active { Image(systemName: "speaker.wave.2.fill").foregroundStyle(Hub.amber) }
                        ScoreLine(game: box.game, title: box.item.title)
                        Spacer(minLength: 0)
                    }
                    .font(.body(12, .bold))
                    .padding(.horizontal, 8).padding(.vertical, 5)
                    .background(LinearGradient(colors: [.clear, .black.opacity(0.75)], startPoint: .top, endPoint: .bottom))
                }
            }
        }
        .overlay(Rectangle().stroke(active ? Hub.amber : .clear, lineWidth: 3))
        .contentShape(Rectangle())
    }
}

// MARK: The TV's screen (AirPlay Screen Mirroring)

/// A TV connected with Screen Mirroring gets this window: the Multi-View grid full screen,
/// or the app's name while Multi-View isn't open (a single game plays there through AirPlay).
final class TVSceneDelegate: NSObject, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let ws = scene as? UIWindowScene else { return }
        let w = UIWindow(windowScene: ws)
        w.rootViewController = UIHostingController(rootView: TVScreen())
        w.isHidden = false
        window = w
        Task { @MainActor in
            MultiView.shared.tvConnected = true
            StreamProxy.shared.log("Screen Mirroring: Multi-View can show on the TV")
        }
    }

    func sceneDidDisconnect(_ scene: UIScene) {
        window = nil
        Task { @MainActor in MultiView.shared.tvConnected = false }
    }
}

struct TVScreen: View {
    @ObservedObject private var mv = MultiView.shared
    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if mv.boxes.isEmpty {
                VStack(spacing: 18) {
                    LogoMark(size: 96)
                    Text("Sports LIVE").font(.display(64)).foregroundStyle(.white)
                    Text("Open Multi-View on your phone").font(.body(22)).foregroundStyle(Hub.textDim)
                }
            } else {
                MultiGrid(boxes: mv.boxes, active: mv.active, expanded: mv.expanded, showTitles: true).ignoresSafeArea()
            }
        }
        .preferredColorScheme(.dark)
    }
}
