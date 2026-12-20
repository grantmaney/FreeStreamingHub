import Foundation

/// One playable stream the finder found: a game's player, its playlist, and the headers the
/// stream's server wants (the player frame as Referer, its site as Origin).
struct LiveEvent: Identifiable, Hashable {
    let id: String
    let title: String
    /// The league name the matcher expects ("NFL", "NCAAB", "Live Sports").
    let category: String
    let url: URL
    let referer: String
    let origin: String
    /// The site's game page it came from (for re-checking when it stops).
    let gamePage: String
}

/// Finds the streams in the app, from the stream site typed into Settings: a Swift copy of the
/// TV app's data/StreamFinder.kt (same steps, same checks, same limits):
///  1. the home page and each sport page in its menu list games as links /<sport>/<slug>/<id>
///     whose text holds the status ("IN PROGRESS", a start time, ...);
///  2. a live (or later-today) game's page holds player frames from another host, whose code
///     names the playlist (SOURCE = "...");
///  3. a playlist only counts when it's live and moving: not finished, not stale, its newest
///     pieces download, and new pieces keep coming.
/// The site's address and the links are treated like keys: never logged or shown.
actor StreamFinder {
    static let shared = StreamFinder()

    private let ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    private let atOnce = 4
    private let passEvery: TimeInterval = 180
    private let forcedMin: TimeInterval = 45
    private let maxLater = 40
    private let keepFor: TimeInterval = 600
    private let maxLinks = 3
    private let dropAfter = 2
    private let maxLevels = 4
    private let firstSightReads = 3
    private let staleAfter: TimeInterval = 900
    private let stuckAfter: TimeInterval = 60
    private let maxPageBytes = 3 * 1024 * 1024

    private let http: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 15
        c.timeoutIntervalForResource = 25
        c.httpCookieStorage = nil
        return URLSession(configuration: c)
    }()

    struct Card { let url: String; let text: String; let sport: String }
    struct Player: Hashable { let url: String; let referer: String; let origin: String; let title: String }
    enum Live { case yes, no, ended, unknown }
    private struct Moving { let last: String; let changedAt: Date }

    /// The streams found (empty before the first pass), and placeholders for games starting later.
    private(set) var events: [LiveEvent] = []
    private(set) var foundAt: Date?
    private(set) var lastPassFailed = false
    private(set) var running = false
    private var lastStart = Date.distantPast
    private var site: String?

    private var known: [String: (players: [Player], at: Date)] = [:]
    private var lastCards: [String: Card] = [:]
    private var foundByGame: [String: [Player]] = [:]
    private var gameOfStream: [String: String] = [:]
    private var strikes: [String: Int] = [:]
    private var missedPasses: [String: Int] = [:]
    private var moving: [String: Moving] = [:]

    func setSite(_ s: String?) {
        guard s != site else { return }
        site = s
        events = []; known = [:]; lastCards = [:]; foundByGame = [:]; gameOfStream = [:]
        lastStart = .distantPast
    }

    /// Runs a pass when the last one is old enough (forced: at most every 45 s). Returns when it's done.
    func refreshIfStale(force: Bool = false) async {
        guard let site, !running else { return }
        let since = Date().timeIntervalSince(lastStart)
        guard since >= (force ? forcedMin : passEvery) else { return }
        lastStart = Date()
        running = true
        defer { running = false }
        do {
            try await pass(site)
            lastPassFailed = false
        } catch {
            lastPassFailed = true
        }
    }

    /// Checks one stream's game page again now (the player calls this when the stream stops).
    func recheck(_ e: LiveEvent) async {
        guard lastCards[e.gamePage] != nil else { return }
        foundByGame[e.gamePage] = await checkGame(e.gamePage, base: Self.siteOf(e.gamePage))
        publish()
    }

    // MARK: One pass

    private func pass(_ source: String) async throws {
        guard let (homeUrl, home) = await get(source + "/", referer: nil) else { throw URLError(.cannotLoadFromNetwork) }
        let base = Self.siteOf(homeUrl)
        var cards: [String: Card] = [:]
        var order: [String] = []
        func addAll(_ page: String) {
            for c in Self.parseCards(page, base: base) {
                if let old = cards[c.url] { if c.text.count > old.text.count { cards[c.url] = c } } else { cards[c.url] = c; order.append(c.url) }
            }
        }
        addAll(home)
        var landed: Set<String> = [homeUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))]
        let pages = await limited(Self.sportPages(home, base: base)) { url in await self.get(url, referer: base + "/") }
        for p in pages {
            guard let (url, html) = p else { continue }
            if landed.insert(url.trimmingCharacters(in: CharacterSet(charactersIn: "/"))).inserted { addAll(html) }
        }

        // A game that had working links stays one more pass when the site's list leaves it out once.
        for k in cards.keys { missedPasses[k] = nil }
        for (url, old) in lastCards where cards[url] == nil && !(foundByGame[url] ?? []).isEmpty {
            let missed = (missedPasses[url] ?? 0) + 1
            if missed < dropAfter { cards[url] = old; order.append(url); missedPasses[url] = missed } else { missedPasses[url] = nil }
        }

        let all = order.compactMap { cards[$0] }
        let live = all.filter { c in
            let st = Self.stateOf(c.text)
            return st == "live" || st == "unknown" || (st != "final" && !(foundByGame[c.url] ?? []).isEmpty)
        }
        let liveUrls = Set(live.map(\.url))
        let later = Array(all.filter { !liveUrls.contains($0.url) && Self.stateOf($0.text) == "later" && $0.text.range(of: "tomorrow", options: .caseInsensitive) == nil }.prefix(maxLater))
        lastCards = cards
        foundByGame = foundByGame.filter { cards[$0.key] != nil }
        Demo.diag("finder: \(cards.count) games listed, \(live.count) live, \(later.count) later")

        // Live games first, published as soon as they're done; then the ones starting later today.
        for list in [live, later] {
            let results = await limited(list) { c -> (String, [Player]) in
                let players = await self.checkGame(c.url, base: base)
                return (c.url, players)
            }
            for (url, players) in results { foundByGame[url] = players }
            publish()
        }
    }

    /// Runs [work] on each item, [atOnce] at a time, keeping the order.
    private func limited<T, R: Sendable>(_ items: [T], _ work: @escaping @Sendable (T) async -> R) async -> [R] where T: Sendable {
        var out: [R?] = Array(repeating: nil, count: items.count)
        var next = 0
        await withTaskGroup(of: (Int, R).self) { group in
            while next < min(atOnce, items.count) {
                let i = next, item = items[i]
                next += 1
                group.addTask { let r = await work(item); return (i, r) }
            }
            while let (i, r) = await group.next() {
                out[i] = r
                if next < items.count {
                    let j = next, item = items[j]
                    next += 1
                    group.addTask { let r = await work(item); return (j, r) }
                }
            }
        }
        return out.compactMap { $0 }
    }

    /// The game's links that are on right now (up to [maxLinks]).
    private func checkGame(_ gameUrl: String, base: String) async -> [Player] {
        let now = Date()
        let players = await readPlayers(gameUrl, base: base)
        var verdicts: [(Player, Live)] = []
        for p in players {
            let v = await liveNow(p)
            verdicts.append((p, v))
        }
        let wasGood = Set((known[gameUrl]?.players ?? []).map { Self.noQuery($0.url) })
        var good: [Player] = []
        for (p, v) in verdicts {
            let k = Self.noQuery(p.url)
            switch v {
            case .yes: strikes[k] = nil; good.append(p)
            case .ended: strikes[k] = nil
            case .unknown: if wasGood.contains(k) { good.append(p) }
            case .no:
                let n = (strikes[k] ?? 0) + 1
                strikes[k] = n
                if wasGood.contains(k) && n < dropAfter { good.append(p) }
            }
        }
        good = Array(good.prefix(maxLinks))
        let unsure = players.isEmpty || verdicts.contains { $0.1 == .unknown }
        if !good.isEmpty {
            known[gameUrl] = (good, now)
            for p in good { gameOfStream[p.url] = gameUrl }
            return good
        }
        if unsure, let k = known[gameUrl], now.timeIntervalSince(k.at) < keepFor { return k.players }
        known[gameUrl] = nil
        return []
    }

    private func publish() {
        var out: [LiveEvent] = []
        var seen = Set<String>()
        for c in lastCards.values {
            let league = Self.leagueOf(c.sport)
            let players = foundByGame[c.url] ?? []
            let title = Self.cleanTitle(players.first { !$0.title.isEmpty }?.title ?? Self.titleFromCard(c.text))
            for p in players where seen.insert(p.url).inserted {
                guard let u = URL(string: p.url) else { continue }
                out.append(LiveEvent(id: String(p.url.hashValue, radix: 16), title: title, category: league, url: u,
                                     referer: p.referer, origin: p.origin, gamePage: c.url))
            }
        }
        events = out
        foundAt = Date()
    }

    // MARK: Requests

    /// (final URL, body) of a 200 answer, or nil.
    private func get(_ url: String, referer: String?, origin: String? = nil) async -> (String, String)? {
        guard let u = URL(string: url) else { return nil }
        var r = URLRequest(url: u)
        r.setValue(ua, forHTTPHeaderField: "User-Agent")
        if let referer { r.setValue(referer, forHTTPHeaderField: "Referer") }
        if let origin { r.setValue(origin, forHTTPHeaderField: "Origin") }
        guard let (data, resp) = try? await http.data(for: r), let h = resp as? HTTPURLResponse, h.statusCode == 200,
              data.count <= maxPageBytes else { return nil }
        return ((h.url ?? u).absoluteString, String(decoding: data, as: UTF8.self))
    }

    /// Status code of [url], reading at most its first bytes; asks again without the site's
    /// headers when refused (pieces on another network can refuse them, as on the TV).
    private func status(_ url: String, _ p: Player) async -> Int {
        func ask(_ site: Bool) async -> Int {
            guard let u = URL(string: url) else { return 0 }
            var r = URLRequest(url: u)
            r.setValue(ua, forHTTPHeaderField: "User-Agent")
            r.setValue("bytes=0-1023", forHTTPHeaderField: "Range")
            if site { r.setValue(p.referer, forHTTPHeaderField: "Referer"); r.setValue(p.origin, forHTTPHeaderField: "Origin") }
            return ((try? await http.data(for: r))?.1 as? HTTPURLResponse)?.statusCode ?? 0
        }
        let code = await ask(true)
        if code == 200 || code == 206 { return code }
        return await ask(false)
    }

    /// Every player frame on a game page that names a playlist (one per server).
    private func readPlayers(_ gameUrl: String, base: String) async -> [Player] {
        guard let (_, page) = await get(gameUrl, referer: base + "/") else { return [] }
        var out: [Player] = []
        var seenFrames = Set<String>()
        for frame in Self.frames(page, pageUrl: gameUrl) where seenFrames.insert(frame).inserted {
            if seenFrames.count > 6 { break }
            guard let (frameUrl, code) = await get(frame, referer: gameUrl), let p = Self.playerIn(code, frameUrl: frameUrl) else { continue }
            if !out.contains(where: { $0.url == p.url }) { out.append(p) }
        }
        return out
    }

    /// Is the stream on right now? See the TV app's liveNow for the reasons behind each step.
    private func liveNow(_ p: Player) async -> Live {
        guard let (masterUrl, master) = await get(p.url, referer: p.referer, origin: p.origin),
              master.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("#EXTM3U") else { return .no }
        let levels: [String]
        if master.contains("#EXT-X-STREAM-INF") {
            var seen = Set<String>()
            levels = Array(master.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespaces) }
                .filter { !$0.isEmpty && !$0.hasPrefix("#") }.compactMap { Self.resolve(masterUrl, $0) }
                .filter { seen.insert($0).inserted }.prefix(maxLevels))
        } else {
            levels = [masterUrl]
        }
        if levels.isEmpty { return .no }
        var mediaUrl = masterUrl
        var facts: Facts?
        var fallback: (String, Facts)?
        let now = Date()
        for level in levels {
            var landed = masterUrl, media = master
            if level != masterUrl {
                guard let r = await get(level, referer: p.referer, origin: p.origin) else { continue }
                landed = r.0
                media = r.1
            }
            guard let f = Self.mediaFacts(media) else { continue }
            if f.ended { return .ended }
            if let at = f.newestAt, now.timeIntervalSince(at) > staleAfter { return .ended }
            var code = 0
            for piece in f.recent {
                guard let u = Self.resolve(landed, piece) else { continue }
                code = await status(u, p)
                if code == 200 || code == 206 { break }
            }
            if code == 200 || code == 206 { mediaUrl = landed; facts = f; break }
            if fallback == nil { fallback = (landed, f) }
        }
        let linkKey = Self.noQuery(p.url)
        if facts == nil {
            // A link that already worked stays on while its playlist keeps moving.
            guard let fb = fallback, moving[linkKey] != nil else { return .no }
            mediaUrl = fb.0
            facts = fb.1
        }
        guard let f = facts else { return .no }
        let key = Self.noQuery(f.newest)
        let before = moving[linkKey]
        if before == nil || (before!.last == key && now.timeIntervalSince(before!.changedAt) > stuckAfter) {
            // First sight (or no news since): read it again until a new piece shows up.
            let wait = min(max(Double(f.target + 1), 3), 11)
            for _ in 0..<firstSightReads {
                try? await Task.sleep(nanoseconds: UInt64(wait * 1_000_000_000))
                let page = await get(mediaUrl, referer: p.referer, origin: p.origin)
                guard let again = page.flatMap({ Self.mediaFacts($0.1) }) else { return .unknown }
                if again.ended { return .ended }
                let key2 = Self.noQuery(again.newest)
                if key2 != key { moving[linkKey] = Moving(last: key2, changedAt: Date()); return .yes }
            }
            if before == nil { moving[linkKey] = Moving(last: key, changedAt: now) }
            return .no
        }
        if before!.last != key { moving[linkKey] = Moving(last: key, changedAt: now) }
        return .yes
    }

    // MARK: Parsing (the TV app's, line for line where it matters)

    struct Facts { let ended: Bool; let newest: String; let newestAt: Date?; let target: Int; let recent: [String] }

    static func mediaFacts(_ text: String) -> Facts? {
        guard text.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("#EXTM3U") else { return nil }
        let lines = text.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        let pieces = lines.filter { !$0.hasPrefix("#") }
        guard let newest = pieces.last else { return nil }
        let ended = lines.contains { $0.hasPrefix("#EXT-X-ENDLIST") } ||
            lines.contains { $0.replacingOccurrences(of: " ", with: "").uppercased() == "#EXT-X-PLAYLIST-TYPE:VOD" }
        var at: Date?
        var after = 0.0
        func inf(_ l: String) -> Double { Double(l.dropFirst(8).split(separator: ",").first?.trimmingCharacters(in: .whitespaces) ?? "") ?? 0 }
        for l in lines {
            if l.hasPrefix("#EXT-X-PROGRAM-DATE-TIME:") { at = parseDate(String(l.dropFirst(25))); after = 0 }
            else if l.hasPrefix("#EXTINF:"), at != nil { after += inf(l) }
        }
        let lastInf = lines.last { $0.hasPrefix("#EXTINF:") }.map(inf) ?? 0
        let newestAt = at.map { $0.addingTimeInterval(max(0, after - lastInf)) }
        let target = lines.first { $0.hasPrefix("#EXT-X-TARGETDURATION:") }.flatMap { Int($0.dropFirst(22).trimmingCharacters(in: .whitespaces)) } ?? 6
        return Facts(ended: ended, newest: newest, newestAt: newestAt, target: target, recent: Array(pieces.suffix(3).reversed()))
    }

    private static func parseDate(_ s: String) -> Date? {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let d = f.date(from: s.trimmingCharacters(in: .whitespaces)) { return d }
        f.formatOptions = [.withInternetDateTime]
        if let d = f.date(from: s.trimmingCharacters(in: .whitespaces)) { return d }
        // "+0000" style offsets.
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        for fmt in ["yyyy-MM-dd'T'HH:mm:ss.SSSZ", "yyyy-MM-dd'T'HH:mm:ssZ"] {
            df.dateFormat = fmt
            if let d = df.date(from: s.trimmingCharacters(in: .whitespaces)) { return d }
        }
        return nil
    }

    private static let sportLeague: [String: String] = [
        "cfb": "NCAAF", "ncaaf": "NCAAF", "ncaa": "NCAAB", "ncaab": "NCAAB", "nfl": "NFL", "nba": "NBA",
        "wnba": "WNBA", "nhl": "NHL", "mlb": "MLB", "mls": "MLS", "f1": "F1", "formula-1": "F1",
        "nascar": "NASCAR", "ufc": "UFC", "mma": "UFC",
    ]
    private static let sports: Set<String> = Set(sportLeague.keys).union(["boxing", "aew", "wwe", "soccer", "football", "golf", "tennis", "racing", "motogp", "indycar"])

    static func leagueOf(_ sport: String) -> String { sportLeague[sport] ?? "Live Sports" }

    /// "https://site.example/a/b" -> "https://site.example".
    static func siteOf(_ url: String) -> String { url.components(separatedBy: "/").prefix(3).joined(separator: "/") }

    static func noQuery(_ s: String) -> String { s.components(separatedBy: "?").first ?? s }

    static func resolve(_ base: String, _ ref: String) -> String? {
        guard let b = URL(string: base) else { return nil }
        return URL(string: ref, relativeTo: b)?.absoluteURL.absoluteString
    }

    /// All matches of [pattern] in [text], each as its capture groups (0 = the whole match).
    static func matches(_ pattern: String, _ text: String, _ opts: NSRegularExpression.Options = [.caseInsensitive]) -> [[String]] {
        guard let re = try? NSRegularExpression(pattern: pattern, options: opts) else { return [] }
        let ns = text as NSString
        return re.matches(in: text, range: NSRange(location: 0, length: ns.length)).map { m in
            (0..<m.numberOfRanges).map { i in m.range(at: i).location == NSNotFound ? "" : ns.substring(with: m.range(at: i)) }
        }
    }

    static func has(_ pattern: String, _ text: String, _ opts: NSRegularExpression.Options = [.caseInsensitive]) -> Bool {
        text.range(of: pattern, options: opts.contains(.caseInsensitive) ? [.regularExpression, .caseInsensitive] : .regularExpression) != nil
    }

    private static let anchor = #"<a\b([^>]*)>(.*?)</a>"#
    private static let href = #"\bhref\s*=\s*["']([^"']+)["']"#

    static func gameSport(_ url: String) -> String? {
        guard let u = URL(string: url) else { return nil }
        let parts = u.pathComponents.filter { $0 != "/" && !$0.isEmpty }
        guard parts.count >= 3 else { return nil }
        if sports.contains(parts[0].lowercased()) { return parts[0].lowercased() }
        if sports.contains(parts[1].lowercased()) { return parts[1].lowercased() }
        return nil
    }

    static func parseCards(_ page: String, base: String) -> [Card] {
        matches(anchor, page, [.caseInsensitive, .dotMatchesLineSeparators]).compactMap { m in
            guard let h = matches(href, m[1]).first?[1],
                  let url = resolve(base + "/", unescape(h))?.components(separatedBy: "#").first,
                  url.hasPrefix(base), let sport = gameSport(url) else { return nil }
            let text = unescape(m[2].replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression))
                .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces)
            return Card(url: url, text: text, sport: sport)
        }
    }

    static func sportPages(_ page: String, base: String) -> [String] {
        var seen = Set<String>()
        return matches(anchor, page, [.caseInsensitive, .dotMatchesLineSeparators]).compactMap { m -> String? in
            guard let h = matches(href, m[1]).first?[1],
                  let url = resolve(base + "/", unescape(h))?.components(separatedBy: "#").first,
                  url.hasPrefix(base), has(#"streams\d*/?$"#, url) else { return nil }
            return url
        }.filter { seen.insert($0).inserted }.sorted()
    }

    static func frames(_ page: String, pageUrl: String) -> [String] {
        matches(#"<iframe[^>]+src=["']([^"']+)["']"#, page).compactMap { resolve(pageUrl, unescape($0[1])) }.filter { $0.hasPrefix("http") }
    }

    static func playerIn(_ code: String, frameUrl: String) -> Player? {
        guard let src = matches(#"\bSOURCE\s*=\s*["']([^"']+)["']"#, code, []).first?[1],
              let url = resolve(frameUrl, src.replacingOccurrences(of: "\\/", with: "/")) else { return nil }
        let title = matches(#"\bTITLE\s*=\s*["']([^"']+)["']"#, code, []).first.map { jsText($0[1]) } ?? ""
        return Player(url: url, referer: frameUrl, origin: siteOf(frameUrl), title: title)
    }

    /// live / later / final / unknown, from a game card's text.
    static func stateOf(_ text: String) -> String {
        let t = text.lowercased().replacingOccurrences(of: #"\blive streams?\b"#, with: " ", options: .regularExpression)
        if has(#"\b(final|ft|ended|finished|full time)\b"#, t) { return "final" }
        if let m = matches(#"(\d+)\s+(minute|hour|day)s?\s+ago"#, t).first, let n = Double(m[1]) {
            let hours = m[2] == "minute" ? n / 60 : m[2] == "hour" ? n : n * 24
            return hours <= 6 ? "live" : "final"
        }
        if has(#"\bin progress\b|\bhalf\b|\bquarter\b|\bperiod\b|\binning\b|\bovertime\b|\blive\b"#, t, []) { return "live" }
        if has(#"\b\d{1,2}:\d{2}\s*[ap]m\b|\bfrom now\b|\btomorrow\b"#, t) { return "later" }
        if has(#"\b(in progress|live|half|halftime|quarter|q[1-4]|period|[1-3](st|nd|rd) (period|half)|ot|overtime|inning|top|bot|bottom|mid|end of)\b|\bago\b"#, t) { return "live" }
        return "unknown"
    }

    /// "Brigham Young Cougars IN PROGRESS Baylor Bears Live Streams" -> "Brigham Young Cougars vs Baylor Bears".
    static func titleFromCard(_ text: String) -> String {
        let t = text.trimmingCharacters(in: .whitespaces)
            .replacingOccurrences(of: #"\s*Live Streams?\s*$"#, with: "", options: [.regularExpression, .caseInsensitive])
            .replacingOccurrences(of: #"\s+-\s+\d{1,2}:\d{2}\s*[AP]M\s+ET.*$"#, with: "", options: .regularExpression)
        let split = #"\s+(?:IN PROGRESS|FINAL|HALFTIME|\d{1,2}:\d{2}\s*[AP]M|\d{1,2}:\d{2}\s*-\s*[^A-Z]*\d?\w*\s*(?:HALF|QUARTER|PERIOD|QTR|OT)|\d\w*\s+(?:HALF|QUARTER|PERIOD))\s+"#
        if let r = t.range(of: split, options: .regularExpression) {
            let a = t[..<r.lowerBound].trimmingCharacters(in: .whitespaces)
            let b = t[r.upperBound...].trimmingCharacters(in: .whitespaces)
            if !b.isEmpty { return a + " vs " + b }
        }
        return t
    }

    /// Readable titles: status words in front ("LIVE", "In 7 min", "Today 7:30 PM") and a
    /// scoreline are taken out, keeping the teams (the TV's cleanTitle).
    static func cleanTitle(_ raw: String) -> String {
        var t = raw.trimmingCharacters(in: .whitespaces)
        let prefix = #"^(?:live\b|(?:starts?\s+)?in\s+\d+\s*(?:min(?:ute)?s?|m|h|hrs?|hours?)\b\.?|(?:today|tonight|tomorrow|tmrw)\b(?:\s+at)?(?:\s+\d{1,2}(?::\d{2})?(?:\s*[ap]\.?m\.?)?(?:\s+[ecmp][sd]?t\b)?)?)[\s:•·|\-–—]*"#
        while true {
            let next = t.replacingOccurrences(of: prefix, with: "", options: [.regularExpression, .caseInsensitive]).trimmingCharacters(in: .whitespaces)
            if next == t { break }
            t = next
        }
        t = t.replacingOccurrences(of: #"^\d{1,3}'?(?:\s*\+\s*\d{1,2})?'\s*"#, with: "", options: .regularExpression).trimmingCharacters(in: .whitespaces)
        if let m = matches(#"^([A-Za-z][^\d]*?)\s+\d{1,3}\s+([A-Za-z][^\d]*?)\s+\d{1,3}\s*$"#, t, []).first
            ?? matches(#"(?:^|\s)\d{1,3}\s+([A-Za-z][^\d]*?)\s+\d{1,3}\s+([A-Za-z][^\d]*?)\s*$"#, t, []).first {
            t = m[1].trimmingCharacters(in: .whitespaces) + " vs " + m[2].trimmingCharacters(in: .whitespaces)
        }
        t = t.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: CharacterSet(charactersIn: " -|•·:–—"))
        return t.isEmpty ? raw.trimmingCharacters(in: .whitespaces) : t
    }

    static func jsText(_ raw: String) -> String {
        var s = raw
        for m in matches(#"\\u([0-9a-fA-F]{4})"#, raw, []) {
            if let code = UInt32(m[1], radix: 16), let u = Unicode.Scalar(code) { s = s.replacingOccurrences(of: m[0], with: String(Character(u))) }
        }
        s = s.replacingOccurrences(of: "\\/", with: "/").replacingOccurrences(of: "\\'", with: "'").replacingOccurrences(of: "\\\"", with: "\"")
        return unescape(s)
    }

    static func unescape(_ s: String) -> String {
        var out = s
        for m in matches(#"&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|nbsp|#39);"#, s, []) {
            let e = m[1]
            var rep: String?
            switch e {
            case "amp": rep = "&"
            case "lt": rep = "<"
            case "gt": rep = ">"
            case "quot": rep = "\""
            case "apos", "#39": rep = "'"
            case "nbsp": rep = " "
            default:
                let code = e.hasPrefix("#x") ? UInt32(e.dropFirst(2), radix: 16) : UInt32(e.dropFirst())
                if let c = code, let u = Unicode.Scalar(c) { rep = String(Character(u)) }
            }
            if let rep { out = out.replacingOccurrences(of: m[0], with: rep) }
        }
        return out
    }
}
