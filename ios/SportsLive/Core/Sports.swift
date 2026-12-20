import Foundation

/// Live scores from ESPN (no key), the same boards the TV app reads (data/Sports.kt), and the
/// TV app's rules for pairing a found stream with its game (matchStreams in Sports.kt).

enum League: String, CaseIterable, Identifiable {
    case nfl, mlb, nba, nhl, cfb, cbb, wnba, mls, epl
    var id: String { rawValue }

    var label: String {
        switch self {
        case .nfl: return "NFL"
        case .mlb: return "MLB"
        case .nba: return "NBA"
        case .nhl: return "NHL"
        case .cfb: return "College Football"
        case .cbb: return "College Basketball"
        case .wnba: return "WNBA"
        case .mls: return "MLS"
        case .epl: return "Premier League"
        }
    }

    var path: String {
        switch self {
        case .nfl: return "football/nfl"
        case .mlb: return "baseball/mlb"
        case .nba: return "basketball/nba"
        case .nhl: return "hockey/nhl"
        case .cfb: return "football/college-football"
        case .cbb: return "basketball/mens-college-basketball"
        case .wnba: return "basketball/wnba"
        case .mls: return "soccer/usa.1"
        case .epl: return "soccer/eng.1"
        }
    }

    /// NFL and college football list a whole week at a time.
    var weekly: Bool { self == .nfl || self == .cfb }

    /// Merged scoreboard queries (college needs groups, or ESPN returns only ranked teams' games).
    var boardQueries: [String] {
        switch self {
        case .cfb: return ["groups=90&limit=400", "groups=35&limit=400"]
        case .cbb: return ["groups=50&limit=400"]
        default: return [""]
        }
    }

    /// Other names the stream site uses for this league.
    var aliases: [String] {
        switch self {
        case .cfb: return ["NCAAF", "CFB", "NCAA Football"]
        case .cbb: return ["NCAAB", "CBB", "NCAA Basketball", "College Basketball"]
        case .epl: return ["EPL", "English Premier League"]
        default: return []
        }
    }

    func matches(_ category: String) -> Bool {
        let c = category.lowercased()
        return label.lowercased() == c || rawValue == c || aliases.contains { $0.lowercased() == c }
    }
}

enum GameState { case live, upcoming, final }

struct Team: Hashable {
    let id: String
    let name: String        // "San Diego Padres"
    let shortName: String   // "Padres"
    let abbr: String        // "SD"
    let logo: URL?
    let score: String?
    let winner: Bool
    let rank: Int?
}

struct Game: Identifiable, Hashable {
    let id: String
    let league: League
    let away: Team
    let home: Team
    let state: GameState
    /// ESPN's short status: "Top 7th", "Q3 5:32", "Halftime", "Final", "8:15 PM".
    let detail: String
    let start: Date?
    let broadcasts: [String]
    var key: String { league.rawValue + ":" + id }
    var teams: [Team] { [away, home] }
}

@MainActor
final class Scores {
    static let shared = Scores()
    private let base = "https://site.api.espn.com/apis/site/v2/sports/"
    private var boards: [String: (at: Date, ttl: TimeInterval, games: [Game])] = [:]

    /// Today's games in every league (plus tomorrow's for daily sports, the week for football).
    /// Boards with a live game are re-read every 15 s, others every 2 min.
    func games() async -> [Game] {
        var out: [Game] = []
        await withTaskGroup(of: [Game].self) { group in
            for l in League.allCases { group.addTask { await self.leagueGames(l) } }
            for await g in group { out += g }
        }
        var seen = Set<String>()
        return out.filter { seen.insert($0.key).inserted }
    }

    private func leagueGames(_ l: League) async -> [Game] {
        if l.weekly { return await board(l, date: nil) }
        // ESPN's undated board stays on yesterday until late morning, so today and tomorrow are
        // asked for by date too; the undated one still carries last night's games still going.
        async let now = board(l, date: nil)
        async let today = board(l, date: Date())
        async let tomorrow = board(l, date: Date().addingTimeInterval(86_400))
        var seen = Set<String>()
        return (await now + today + tomorrow).filter { seen.insert($0.id).inserted }
    }

    private func board(_ l: League, date: Date?) async -> [Game] {
        let day = date.map { Self.dayFormat.string(from: $0) }
        let key = l.path + (day ?? "")
        if let c = boards[key], Date().timeIntervalSince(c.at) < c.ttl { return c.games }
        var games: [Game] = []
        for extra in l.boardQueries {
            let query = [day.map { "dates=" + $0 }, extra.isEmpty ? nil : extra].compactMap { $0 }
            let url = base + l.path + "/scoreboard" + (query.isEmpty ? "" : "?" + query.joined(separator: "&"))
            guard let u = URL(string: url), let (data, resp) = try? await URLSession.shared.data(from: u),
                  (resp as? HTTPURLResponse)?.statusCode == 200,
                  let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return boards[key]?.games ?? []
            }
            games += Self.parseBoard(root, league: l)
        }
        let ttl: TimeInterval = games.contains { $0.state == .live } ? 15 : 120
        boards[key] = (Date(), ttl, games)
        return games
    }

    private static let dayFormat: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "yyyyMMdd"
        f.timeZone = TimeZone(identifier: "America/New_York")
        return f
    }()

    static func parseBoard(_ root: [String: Any], league: League) -> [Game] {
        (root["events"] as? [[String: Any]] ?? []).compactMap { parseEvent($0, league: league) }
    }

    private static func parseEvent(_ e: [String: Any], league: League) -> Game? {
        guard let id = e["id"] as? String,
              let comp = (e["competitions"] as? [[String: Any]])?.first,
              let competitors = comp["competitors"] as? [[String: Any]], competitors.count >= 2 else { return nil }
        let homeJ = competitors.first { $0["homeAway"] as? String == "home" } ?? competitors[0]
        let awayJ = competitors.first { $0["homeAway"] as? String == "away" } ?? competitors[1]
        let status = (e["status"] ?? comp["status"]) as? [String: Any]
        let type = status?["type"] as? [String: Any]
        let state: GameState
        switch type?["state"] as? String {
        case "in": state = .live
        case "post": state = .final
        default: state = .upcoming
        }
        let names = (comp["broadcasts"] as? [[String: Any]] ?? []).flatMap { $0["names"] as? [String] ?? [] }
        var seen = Set<String>()
        return Game(
            id: id, league: league, away: parseTeam(awayJ), home: parseTeam(homeJ), state: state,
            detail: (type?["shortDetail"] ?? type?["detail"]) as? String ?? "",
            start: parseDate((e["date"] ?? comp["date"]) as? String),
            broadcasts: names.map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty && seen.insert($0).inserted })
    }

    private static func parseTeam(_ c: [String: Any]) -> Team {
        let t = c["team"] as? [String: Any] ?? [:]
        // ESPN's dark-background logos keep navy and black teams visible on dark cards.
        let logo = (t["logoDark"] as? String) ?? (t["logo"] as? String)?.replacingOccurrences(of: "/500/", with: "/500-dark/")
        let rank = ((c["curatedRank"] as? [String: Any])?["current"] as? Int).flatMap { (1...25).contains($0) ? $0 : nil }
        let name = (t["displayName"] ?? t["name"]) as? String ?? ""
        return Team(
            id: (c["id"] ?? t["id"]) as? String ?? "",
            name: name,
            shortName: (t["shortDisplayName"] ?? t["name"] ?? t["abbreviation"]) as? String ?? name,
            abbr: t["abbreviation"] as? String ?? "",
            logo: logo.flatMap(URL.init(string:)),
            score: c["score"] as? String,
            winner: c["winner"] as? Bool ?? false,
            rank: rank)
    }

    private static func parseDate(_ s: String?) -> Date? {
        guard let s else { return nil }
        let f = ISO8601DateFormatter()
        if let d = f.date(from: s) { return d }
        // ESPN often leaves out the seconds: "2026-12-19T01:00Z".
        return f.date(from: s.replacingOccurrences(of: "Z", with: ":00Z"))
    }
}

// MARK: Pairing streams with games (the TV app's matchStreams)

enum Matcher {
    /// Every stream that belongs to each game (by Game.key), best first. A stream belongs to a
    /// game when its category fits the league (or is a catch-all) and its title names both teams,
    /// or names one team by a name no other team in that league uses today.
    static func streamsByGame(_ games: [Game], _ events: [LiveEvent]) -> [String: [LiveEvent]] {
        var teamKeys: [String: Set<String>] = [:]          // league:teamId -> name keys
        for g in games { for t in g.teams { teamKeys[g.league.rawValue + ":" + t.id] = nameKeys(t) } }
        var owners: [String: Set<String>] = [:]            // key -> league:teamId using it
        for (id, keys) in teamKeys { for k in keys { owners[k, default: []].insert(id) } }

        var found: [String: [(LiveEvent, Bool)]] = [:]
        let soon = Date().addingTimeInterval(90 * 60)
        for e in events {
            if individualSports.contains(e.category.lowercased()) { continue }
            let title = norm(e.title)
            let own = League.allCases.first { $0.matches(e.category) }
            func named(_ g: Game, _ t: Team, uniqueOnly: Bool) -> Bool {
                let opp = g.teams.first { $0.id != t.id }.flatMap { teamKeys[g.league.rawValue + ":" + $0.id] } ?? []
                return (teamKeys[g.league.rawValue + ":" + t.id] ?? []).contains { k in
                    hasName(title, k) && !opp.contains(k) &&
                        (!uniqueOnly || (owners[k] ?? []).filter { $0.hasPrefix(g.league.rawValue + ":") }.count == 1)
                }
            }
            func namesBoth(_ g: Game) -> Bool { g.teams.allSatisfy { named(g, $0, uniqueOnly: false) } }
            var candidates: [Game]
            if let own {
                let fits = games.filter { $0.league == own }
                candidates = fits.filter(namesBoth)
                if candidates.isEmpty {
                    // Filed under the wrong sport: a game on now in another league naming both teams.
                    candidates = games.filter { g in
                        g.league != own && (g.state == .live || (g.state == .upcoming && (g.start ?? .distantFuture) < soon)) && namesBoth(g)
                    }
                }
                if candidates.isEmpty { candidates = fits.filter { g in g.teams.contains { named(g, $0, uniqueOnly: true) } } }
            } else {
                candidates = games.filter(namesBoth)
            }
            let rank: (Game) -> Int = { $0.state == .live ? 0 : $0.state == .upcoming ? 1 : 2 }
            guard let game = candidates.min(by: { a, b in
                rank(a) != rank(b) ? rank(a) < rank(b) : (a.start ?? .distantFuture) < (b.start ?? .distantFuture)
            }) else { continue }
            found[game.key, default: []].append((e, namesBoth(game)))
        }
        return found.mapValues { list in list.sorted { a, b in (a.1 ? 1 : 0) > (b.1 ? 1 : 0) }.map { $0.0 } }
    }

    private static let individualSports: Set<String> = [
        "ufc", "mma", "boxing", "fight", "fights", "f1", "formula 1", "formula-1", "nascar", "indycar", "motogp", "racing",
        "pga", "golf", "liv", "tennis", "wwe", "aew", "wrestling", "darts", "snooker",
    ]
    private static let longerAfter: Set<String> = ["state", "tech", "a", "southern", "christian", "baptist", "wesleyan", "international", "oh", "ohio", "chicago"]
    private static let longerBefore: Set<String> = ["north", "south", "east", "west", "northern", "southern", "eastern", "western", "central", "new", "ut"]

    /// " sacramento state hornets ": lower case, words only, padded so " key " finds whole words.
    static func norm(_ s: String) -> String {
        var t = " " + s.lowercased().replacingOccurrences(of: "&", with: " and ") + " "
        t = t.replacingOccurrences(of: #"\bst\b\.?"#, with: "state", options: .regularExpression)
        t = t.replacingOccurrences(of: "[^a-z0-9]+", with: " ", options: .regularExpression)
        return " " + t.trimmingCharacters(in: .whitespaces) + " "
    }

    private static func nameKeys(_ t: Team) -> Set<String> {
        let last = t.name.split(separator: " ").last.map(String.init) ?? t.name
        return Set([t.name, t.shortName, last].map(norm).filter { $0.trimmingCharacters(in: .whitespaces).count >= 3 })
    }

    /// True if [title] names [key] on its own, not as part of a longer school name.
    static func hasName(_ title: String, _ key: String) -> Bool {
        var from = title.startIndex
        while let r = title.range(of: key, range: from..<title.endIndex) {
            from = title.index(after: r.lowerBound)
            let after = title[r.upperBound...].split(separator: " ", omittingEmptySubsequences: false).first.map(String.init) ?? ""
            let before = title[..<title.index(after: r.lowerBound)].trimmingCharacters(in: .whitespaces)
                .split(separator: " ").last.map(String.init) ?? ""
            if longerAfter.contains(after) || longerBefore.contains(before) { continue }
            return true
        }
        return false
    }
}
