import Foundation

/// What Home shows: games with streams (live first) and games coming up, refreshed while the
/// app is open: scores every 15 s, the stream search every 3 min (the finder limits itself).
@MainActor
final class LiveStore: ObservableObject {
    static let shared = LiveStore()

    /// A watchable game: its ESPN card (nil for fights, races and the like) and its links, best first.
    struct Item: Identifiable, Hashable {
        let id: String
        let game: Game?
        let title: String
        let league: String
        var streams: [LiveEvent]
    }

    @Published private(set) var items: [Item] = []
    @Published private(set) var comingUp: [Game] = []
    @Published private(set) var searching = false
    @Published private(set) var siteUnreadable = false
    @Published private(set) var loaded = false
    private var games: [Game] = []
    private var events: [LiveEvent] = []
    private var loop: Task<Void, Never>?

    func start() {
        guard loop == nil else { return }
        loop = Task { [weak self] in
            var tick = 0
            while !Task.isCancelled {
                guard let self else { return }
                await self.refreshScores()
                if tick % 4 == 0 { await self.search(force: false) }
                tick += 1
                try? await Task.sleep(nanoseconds: 15_000_000_000)
            }
        }
    }

    /// Pull to refresh: scores now, and a stream search if the last one is 45 s old.
    func refresh() async {
        await refreshScores()
        await search(force: true)
    }

    /// The latest links for an item (after a re-check), for a player whose stream stopped.
    func freshStreams(for item: Item, failed: LiveEvent?) async -> [LiveEvent] {
        if let failed { await StreamFinder.shared.recheck(failed) }
        await pullEvents()
        return items.first { $0.id == item.id }?.streams ?? []
    }

    func item(_ id: String) -> Item? { items.first { $0.id == id } }

    private func refreshScores() async {
        games = await Scores.shared.games()
        rebuild()
    }

    private func search(force: Bool) async {
        if AppState.shared.demo { rebuild(); return }
        await StreamFinder.shared.setSite(AppState.shared.site)
        guard AppState.shared.site != nil else { rebuild(); return }
        searching = true
        // The first results (live games) land mid-search; check for them while it runs.
        let watcher = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 4_000_000_000)
                await self?.pullEvents()
            }
        }
        await StreamFinder.shared.refreshIfStale(force: force)
        watcher.cancel()
        siteUnreadable = await StreamFinder.shared.lastPassFailed
        searching = false
        await pullEvents()
    }

    private func pullEvents() async {
        events = await StreamFinder.shared.events
        rebuild()
    }

    private func rebuild() {
        var out: [Item] = []
        if AppState.shared.demo {
            // Demo: the first few live (else upcoming) games, each "streaming" Apple's test video.
            let pick = (games.filter { $0.state == .live } + games.filter { $0.state == .upcoming }).prefix(6)
            out = pick.map { g in
                let e = LiveEvent(id: "demo" + g.key, title: "\(g.away.name) vs \(g.home.name)", category: g.league.label,
                                  url: Demo.stream, referer: "https://example.com/", origin: "https://example.com", gamePage: "demo")
                return Item(id: g.key, game: g, title: e.title, league: g.league.label, streams: [e])
            }
        } else {
            let byGame = Matcher.streamsByGame(games, events)
            var used = Set<String>()
            for g in games {
                guard let list = byGame[g.key], !list.isEmpty else { continue }
                list.forEach { used.insert($0.id) }
                out.append(Item(id: g.key, game: g, title: "\(g.away.shortName) vs \(g.home.shortName)", league: g.league.label, streams: list))
            }
            // Streams without an ESPN game (fights, races, leagues ESPN's boards don't cover), by title.
            var other: [String: Item] = [:]
            for e in events where !used.contains(e.id) {
                let k = e.category + "|" + Matcher.norm(e.title)
                if other[k] == nil { other[k] = Item(id: "x" + k, game: nil, title: e.title, league: e.category, streams: []) }
                other[k]?.streams.append(e)
            }
            out += other.values.sorted { $0.title < $1.title }
        }
        // Live games first, then by start time.
        func rank(_ i: Item) -> Int {
            guard let g = i.game else { return 1 }
            return g.state == .live ? 0 : g.state == .upcoming ? 2 : 3
        }
        items = out.sorted { a, b in
            rank(a) != rank(b) ? rank(a) < rank(b) : (a.game?.start ?? .distantPast) < (b.game?.start ?? .distantPast)
        }
        // Coming up: the next 6 hours' pro and ranked college games without a stream yet.
        let soon = Date().addingTimeInterval(6 * 3600)
        let watched = Set(items.compactMap { $0.game?.key })
        comingUp = games.filter { g in
            g.state == .upcoming && !watched.contains(g.key) && (g.start ?? .distantFuture) < soon &&
                ((g.league != .cfb && g.league != .cbb) || g.teams.contains { $0.rank != nil })
        }.sorted { ($0.start ?? .distantFuture) < ($1.start ?? .distantFuture) }
        if !loaded && !games.isEmpty { Demo.diag("home: \(items.count) games with streams, \(comingUp.count) coming up") }
        loaded = loaded || !games.isEmpty
    }
}
