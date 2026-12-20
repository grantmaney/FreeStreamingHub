import Foundation
import Network

/// A tiny web server on the phone that every player gets its games through: the phone's own
/// players, a TV over AirPlay, and Chromecast.
///
/// The streams only answer requests that carry the player site's headers (Referer and Origin),
/// which Apple's player, a TV and a Chromecast can't add. So playlists and video pieces both
/// come through here: fetched with those headers (and a browser's User-Agent), and handed out
/// with CORS, which Chromecast's player needs. As on the TV (HeaderFallbackFactory), a video
/// server that refuses the headers (401-404) is asked again without them, and remembered.
final class StreamProxy: @unchecked Sendable {
    static let shared = StreamProxy()

    private struct Session { let referer: String; let origin: String; var fmp4: Bool? }
    private var sessions: [String: Session] = [:]
    private var bareHosts = Set<String>()
    private var events: [String] = []
    private let lock = NSLock()
    private var listener: NWListener?
    private(set) var port: UInt16 = 0
    private let queue = DispatchQueue(label: "sportslive.proxy")
    private let http: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 15
        c.httpCookieStorage = nil
        return URLSession(configuration: c)
    }()
    private let ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

    func start() {
        guard listener == nil else { return }
        do {
            let params = NWParameters.tcp
            params.allowLocalEndpointReuse = true
            let l = try NWListener(using: params)
            l.newConnectionHandler = { [weak self] c in self?.serve(c) }
            l.stateUpdateHandler = { [weak self] state in
                if case .ready = state, let p = l.port?.rawValue { self?.port = p }
                if case .failed = state { self?.listener = nil }
            }
            l.start(queue: queue)
            listener = l
        } catch {}
    }

    func ready() async -> Bool {
        start()
        for _ in 0..<40 where port == 0 { try? await Task.sleep(nanoseconds: 50_000_000) }
        return port != 0
    }

    /// A session for one stream (its headers); returns its id.
    func open(referer: String, origin: String) -> String {
        let id = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(12).description
        lock.lock(); sessions[id] = Session(referer: referer, origin: origin, fmp4: nil); lock.unlock()
        return id
    }

    /// The playlist address for a player: the phone's own (127.0.0.1), or its Wi-Fi address for a TV.
    func playlistURL(_ upstream: URL, session: String, forTV: Bool) -> URL? {
        guard let host = forTV ? Self.wifiAddress() : "127.0.0.1" else { return nil }
        return URL(string: "http://\(host):\(port)/hls/\(session).m3u8?u=\(Self.enc(upstream.absoluteString))")
    }

    /// Fragmented MP4 (true) or MPEG-TS (false) pieces, once a track playlist has been read.
    func piecesAreFMP4(_ id: String) -> Bool? {
        lock.lock(); defer { lock.unlock() }
        return sessions[id]?.fmp4
    }

    // MARK: Casting check (Settings)

    func log(_ s: String) {
        let f = DateFormatter()
        f.dateFormat = "HH:mm:ss"
        lock.lock()
        events.append(f.string(from: Date()) + "  " + s)
        if events.count > 60 { events.removeFirst(events.count - 60) }
        lock.unlock()
        Demo.diag("cast log: " + s)
    }

    var castLog: [String] {
        lock.lock(); defer { lock.unlock() }
        return events
    }

    private func client(_ c: NWConnection) -> (fromPhone: Bool, name: String) {
        guard case let .hostPort(host, _) = c.endpoint else { return (true, "phone") }
        let h = "\(host)".components(separatedBy: "%").first ?? ""
        let ip = h.hasPrefix("::ffff:") ? String(h.dropFirst(7)) : h
        if ip.hasPrefix("127.") || ip == "::1" || ip == Self.wifiAddress() { return (true, "phone") }
        return (false, "TV ." + (ip.split(separator: ".").last.map(String.init) ?? ip))
    }

    private static func enc(_ s: String) -> String {
        s.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? s
    }

    /// The phone's IPv4 address on Wi-Fi (en0), if connected.
    static func wifiAddress() -> String? {
        var addr: String?
        var ifs: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifs) == 0, let first = ifs else { return nil }
        defer { freeifaddrs(ifs) }
        for p in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let i = p.pointee
            guard i.ifa_addr.pointee.sa_family == UInt8(AF_INET), String(cString: i.ifa_name) == "en0" else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            getnameinfo(i.ifa_addr, socklen_t(i.ifa_addr.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST)
            addr = String(cString: host)
        }
        return addr
    }

    // MARK: HTTP

    private func serve(_ c: NWConnection) {
        c.start(queue: queue)
        receiveHead(c, buffer: Data())
    }

    private func receiveHead(_ c: NWConnection, buffer: Data) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { [weak self] data, _, done, error in
            guard let self else { return }
            var buf = buffer
            if let data { buf.append(data) }
            if let r = buf.range(of: Data("\r\n\r\n".utf8)) {
                let head = String(decoding: buf[..<r.lowerBound], as: UTF8.self)
                Task { await self.respond(c, head: head) }
            } else if error != nil || done || buf.count > 16_384 {
                c.cancel()
            } else {
                self.receiveHead(c, buffer: buf)
            }
        }
    }

    private static func header(_ head: String, _ name: String) -> String? {
        head.components(separatedBy: "\r\n").first { $0.lowercased().hasPrefix(name + ":") }?
            .dropFirst(name.count + 1).trimmingCharacters(in: .whitespaces)
    }

    private func respond(_ c: NWConnection, head: String) async {
        let parts = (head.components(separatedBy: "\r\n").first ?? "").split(separator: " ")
        let method = parts.first.map(String.init) ?? "GET"
        let target = parts.count > 1 ? String(parts[1]) : "/"
        if method == "OPTIONS" { return send(c, 204, type: "text/plain", body: Data()) }
        guard let comps = URLComponents(string: "http://x" + target) else { return send(c, 400, type: "text/plain", body: Data()) }
        let path = comps.path
        let route = ["hls", "seg"].first { path.hasPrefix("/\($0)/") } ?? ""
        guard !route.isEmpty, let u = comps.queryItems?.first(where: { $0.name == "u" })?.value, let upstream = URL(string: u) else {
            return send(c, 404, type: "text/plain", body: Data())
        }
        let id = String(path.dropFirst(route.count + 2).prefix { $0 != "." })
        lock.lock(); let session = sessions[id]; lock.unlock()
        guard let session else { return send(c, 404, type: "text/plain", body: Data()) }
        let host = Self.header(head, "host") ?? "127.0.0.1:\(port)"
        let who = client(c)

        guard let (data, resp) = await fetch(upstream, session: session, range: route == "seg" ? Self.header(head, "range") : nil) else {
            if !who.fromPhone { log("\(who.name): \(route == "seg" ? "video piece" : "playlist") failed at the video server") }
            return send(c, 502, type: "text/plain", body: Data())
        }
        if route == "seg" {
            if !who.fromPhone {
                lock.lock(); let first = !events.contains { $0.hasSuffix("\(who.name): video pieces OK") }; lock.unlock()
                if first { log("\(who.name): video pieces OK") }
            }
            var extra: [String] = []
            if let cr = resp.value(forHTTPHeaderField: "Content-Range") { extra.append("Content-Range: \(cr)") }
            return send(c, resp.statusCode, type: resp.value(forHTTPHeaderField: "Content-Type") ?? "video/mp2t", body: data, extra: extra)
        }
        let text = String(decoding: data, as: UTF8.self)
        guard text.hasPrefix("#EXTM3U") else {
            // A key or anything else that came through: hand it over as it is.
            return send(c, 200, type: resp.value(forHTTPHeaderField: "Content-Type") ?? "application/octet-stream", body: data)
        }
        if text.contains("#EXTINF") {
            let fmp4 = text.contains("#EXT-X-MAP")
            lock.lock(); sessions[id]?.fmp4 = fmp4; lock.unlock()
        }
        if !who.fromPhone { log("\(who.name): playlist OK") }
        let out = rewrite(text, base: resp.url ?? upstream, session: id, host: host)
        send(c, 200, type: "application/vnd.apple.mpegurl", body: Data(out.utf8))
    }

    /// Fetches with the site's headers; a server that refuses them (401-404) is asked again
    /// without, and remembered, as the TV's player does.
    private func fetch(_ url: URL, session: Session, range: String?) async -> (Data, HTTPURLResponse)? {
        let host = url.host ?? ""
        lock.lock(); let bare = bareHosts.contains(host); lock.unlock()
        func ask(_ withSite: Bool) async -> (Data, HTTPURLResponse)? {
            var r = URLRequest(url: url)
            r.setValue(ua, forHTTPHeaderField: "User-Agent")
            if withSite {
                r.setValue(session.referer, forHTTPHeaderField: "Referer")
                r.setValue(session.origin, forHTTPHeaderField: "Origin")
            }
            if let range { r.setValue(range, forHTTPHeaderField: "Range") }
            guard let (d, resp) = try? await http.data(for: r), let h = resp as? HTTPURLResponse else { return nil }
            return (d, h)
        }
        if !bare, let first = await ask(true) {
            if first.1.statusCode == 200 || first.1.statusCode == 206 { return first }
            guard (401...404).contains(first.1.statusCode) else { return nil }
        }
        guard let second = await ask(false), second.1.statusCode == 200 || second.1.statusCode == 206 else { return nil }
        if !bare { lock.lock(); bareHosts.insert(host); lock.unlock() }
        return second
    }

    /// Absolute links, all through this server: playlists (and keys) at /hls/, pieces at /seg/.
    private func rewrite(_ text: String, base: URL, session: String, host: String) -> String {
        func playlist(_ s: String) -> String {
            guard let abs = URL(string: s, relativeTo: base)?.absoluteURL else { return s }
            return "http://\(host)/hls/\(session).m3u8?u=\(Self.enc(abs.absoluteString))"
        }
        func piece(_ s: String) -> String {
            guard let abs = URL(string: s, relativeTo: base)?.absoluteURL else { return s }
            let ext = abs.pathExtension.isEmpty ? "ts" : abs.pathExtension.lowercased()
            return "http://\(host)/seg/\(session).\(ext)?u=\(Self.enc(abs.absoluteString))"
        }
        var out: [String] = []
        var nextIsPlaylist = false
        for raw in text.components(separatedBy: "\n") {
            let line = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if line.isEmpty { out.append(line); continue }
            if line.hasPrefix("#") {
                if line.hasPrefix("#EXT-X-STREAM-INF") { nextIsPlaylist = true }
                if let r = line.range(of: "URI=\"[^\"]*\"", options: .regularExpression) {
                    let uri = String(line[r].dropFirst(5).dropLast())
                    let isPlaylist = line.hasPrefix("#EXT-X-MEDIA") || line.hasPrefix("#EXT-X-I-FRAME-STREAM-INF")
                    let isKey = line.hasPrefix("#EXT-X-KEY") || line.hasPrefix("#EXT-X-SESSION-KEY")
                    let new = (isPlaylist || isKey) ? playlist(uri) : piece(uri)
                    out.append(line.replacingCharacters(in: r, with: "URI=\"\(new)\""))
                } else {
                    out.append(line)
                }
                continue
            }
            // Some playlists don't end in .m3u8 (".../load-playlist"): a line after
            // #EXT-X-STREAM-INF is always a playlist.
            let isPlaylist = nextIsPlaylist || line.lowercased().contains(".m3u8")
            out.append(isPlaylist ? playlist(line) : piece(line))
            nextIsPlaylist = false
        }
        return out.joined(separator: "\n")
    }

    private func send(_ c: NWConnection, _ status: Int, type: String, body: Data, extra: [String] = []) {
        let reason = status == 200 ? "OK" : status == 204 ? "No Content" : status == 206 ? "Partial Content" : "Error"
        let head = "HTTP/1.1 \(status) \(reason)\r\nContent-Type: \(type)\r\nContent-Length: \(body.count)\r\n" +
            extra.map { $0 + "\r\n" }.joined() +
            "Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: *\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
            "Cache-Control: no-cache\r\nConnection: close\r\n\r\n"
        var d = Data(head.utf8); d.append(body)
        c.send(content: d, completion: .contentProcessed { _ in c.cancel() })
    }
}
