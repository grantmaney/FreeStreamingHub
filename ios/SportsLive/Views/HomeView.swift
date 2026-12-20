import SwiftUI

/// What's on screen over everything: one game, or Multi-View.
enum Playing: Identifiable, Equatable {
    case one(LiveStore.Item)
    case multi([LiveStore.Item])
    var id: String {
        switch self {
        case .one(let i): return "1" + i.id
        case .multi(let l): return "m" + l.map(\.id).joined(separator: ",")
        }
    }
}

struct RootView: View {
    @ObservedObject private var app = AppState.shared
    @ObservedObject private var store = LiveStore.shared
    @State private var playing: Playing?
    @State private var settings = false
    @State private var picking = false
    @State private var picked: [String] = []

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    if !app.isReady {
                        SetupCard { settings = true }
                    } else {
                        statusLine
                        if store.items.isEmpty && store.loaded && !store.searching {
                            Text("No games streaming right now.").font(.body(15)).foregroundStyle(Hub.textDim)
                                .padding(.vertical, 20)
                        }
                        ForEach(store.items) { item in
                            GameCard(item: item, picking: picking, picked: picked.contains(item.id)) { tap(item) }
                        }
                        if !store.comingUp.isEmpty {
                            Text("COMING UP").font(.body(13, .bold)).tracking(1).foregroundStyle(Hub.textFaint).padding(.top, 14)
                            ForEach(store.comingUp) { g in UpcomingRow(game: g) }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, picking ? 90 : 24)
            }
            .refreshable { await store.refresh() }
            .background(Hub.ink.ignoresSafeArea())
            .navigationTitle("Sports LIVE")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { LogoMark(size: 28) }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    if app.isReady && store.items.count > 1 {
                        Button(picking ? "Cancel" : "Multi-View") { picking.toggle(); picked = [] }
                            .font(.body(15, .semibold))
                    }
                    Button { settings = true } label: { Image(systemName: "gearshape") }
                }
            }
            .overlay(alignment: .bottom) { if picking { pickBar } }
        }
        .tint(Hub.amber)
        .preferredColorScheme(.dark)
        .sheet(isPresented: $settings) { SettingsView() }
        .fullScreenCover(item: $playing) { p in
            switch p {
            case .one(let item): PlayerView(item: item) { playing = nil }
            case .multi(let items): MultiViewScreen(items: items) { playing = nil }
            }
        }
        .task {
            store.start()
            await demoOpen()
        }
    }

    private var statusLine: some View {
        HStack(spacing: 8) {
            if store.searching {
                ProgressView().controlSize(.small)
                Text(store.items.isEmpty ? "Searching for streams…" : "Checking for more…")
            } else if store.siteUnreadable {
                Image(systemName: "exclamationmark.triangle")
                Text("Can't reach the stream site right now. Pull down to try again.")
            }
        }
        .font(.body(13)).foregroundStyle(Hub.textDim)
        .padding(.top, 4)
    }

    private var pickBar: some View {
        HStack {
            Text(picked.isEmpty ? "Pick up to 4 games" : "\(picked.count) of 4 picked").font(.body(15, .semibold))
            Spacer()
            Button("Watch") {
                let items = picked.compactMap { store.item($0) }
                picking = false
                picked = []
                if !items.isEmpty { playing = .multi(items) }
            }
            .buttonStyle(HubButtonStyle())
            .disabled(picked.count < 2)
            .opacity(picked.count < 2 ? 0.5 : 1)
        }
        .padding(.horizontal, 20).padding(.vertical, 14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 18))
        .padding(.horizontal, 12).padding(.bottom, 8)
    }

    private func tap(_ item: LiveStore.Item) {
        if picking {
            if let i = picked.firstIndex(of: item.id) { picked.remove(at: i) } else if picked.count < 4 { picked.append(item.id) }
        } else {
            playing = .one(item)
        }
    }

    /// CI screenshots open the player or Multi-View once games have loaded.
    private func demoOpen() async {
        guard app.demo, Demo.screen != "home" else { return }
        for _ in 0..<40 where store.items.isEmpty { try? await Task.sleep(nanoseconds: 500_000_000) }
        switch Demo.screen {
        case "player": if let i = store.items.first { playing = .one(i) }
        case "multi": playing = .multi(Array(store.items.prefix(4)))
        case "settings": settings = true
        default: break
        }
    }
}

/// One game with a stream: teams, logos, score and clock (live), league and how many links.
struct GameCard: View {
    let item: LiveStore.Item
    var picking = false
    var picked = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 6) {
                        if item.game?.state == .live || item.game == nil { LiveBadge() }
                        Text(item.league.uppercased()).font(.body(11, .bold)).tracking(0.8).foregroundStyle(Hub.textFaint)
                        Spacer()
                        if let g = item.game { Text(status(g)).font(.body(12, .semibold)).foregroundStyle(g.state == .live ? Hub.amber : Hub.textDim) }
                    }
                    if let g = item.game {
                        TeamRow(team: g.away, showScore: g.state != .upcoming, leading: leads(g, g.away))
                        TeamRow(team: g.home, showScore: g.state != .upcoming, leading: leads(g, g.home))
                    } else {
                        Text(item.title).font(.body(17, .semibold)).foregroundStyle(Hub.text).lineLimit(2)
                    }
                }
                if picking {
                    Image(systemName: picked ? "checkmark.circle.fill" : "circle")
                        .font(.system(size: 24)).foregroundStyle(picked ? Hub.amber : Hub.textFaint)
                } else {
                    Image(systemName: "play.circle.fill").font(.system(size: 32)).foregroundStyle(Hub.text.opacity(0.9))
                }
            }
            .padding(14)
            .background(Hub.surface, in: RoundedRectangle(cornerRadius: 16))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(picked ? Hub.amber : Hub.line, lineWidth: picked ? 2 : 1))
        }
        .buttonStyle(.plain)
    }

    private func status(_ g: Game) -> String {
        if g.state == .upcoming, let s = g.start { return s.formatted(date: .omitted, time: .shortened) }
        return g.detail
    }

    private func leads(_ g: Game, _ t: Team) -> Bool {
        guard g.state != .upcoming, let a = Double(g.away.score ?? ""), let h = Double(g.home.score ?? "") else { return false }
        return t.id == g.away.id ? a > h : h > a
    }
}

struct TeamRow: View {
    let team: Team
    let showScore: Bool
    var leading = false

    var body: some View {
        HStack(spacing: 10) {
            TeamLogo(url: team.logo, size: 28)
            if let r = team.rank { Text("\(r)").font(.body(11, .bold)).foregroundStyle(Hub.textFaint) }
            Text(team.shortName).font(.body(17, leading ? .bold : .medium))
                .foregroundStyle(leading || !showScore ? Hub.text : Hub.textDim).lineLimit(1)
            Spacer()
            if showScore, let s = team.score {
                Text(s).font(.body(20, .bold)).monospacedDigit().foregroundStyle(leading ? Hub.text : Hub.textDim)
                    .contentTransition(.numericText())
            }
        }
    }
}

struct TeamLogo: View {
    let url: URL?
    var size: CGFloat = 28
    var body: some View {
        AsyncImage(url: url) { img in img.resizable().scaledToFit() } placeholder: {
            Circle().fill(Hub.surfaceHigh)
        }
        .frame(width: size, height: size)
    }
}

/// A game starting soon, with no stream yet.
struct UpcomingRow: View {
    let game: Game
    var body: some View {
        HStack(spacing: 10) {
            TeamLogo(url: game.away.logo, size: 22)
            Text("\(game.away.shortName) at \(game.home.shortName)").font(.body(15, .medium)).foregroundStyle(Hub.text).lineLimit(1)
            TeamLogo(url: game.home.logo, size: 22)
            Spacer()
            VStack(alignment: .trailing, spacing: 2) {
                Text(game.start?.formatted(date: .omitted, time: .shortened) ?? "").font(.body(13, .semibold)).foregroundStyle(Hub.textDim)
                Text(game.league.label).font(.body(11)).foregroundStyle(Hub.textFaint)
            }
        }
        .padding(.vertical, 8).padding(.horizontal, 12)
        .background(Hub.surface.opacity(0.6), in: RoundedRectangle(cornerRadius: 12))
    }
}

/// First start: the stream site's address goes in Settings.
struct SetupCard: View {
    let open: () -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("One step to start").font(.display(30)).foregroundStyle(Hub.text)
            Text("Sports LIVE finds games on the same stream site as the TV app. Type its address in Settings once; it stays on this phone only.")
                .font(.body(15)).foregroundStyle(Hub.textDim)
            Button("Open Settings", action: open).buttonStyle(HubButtonStyle())
        }
        .padding(18)
        .background(Hub.surface, in: RoundedRectangle(cornerRadius: 18))
        .padding(.top, 12)
    }
}
