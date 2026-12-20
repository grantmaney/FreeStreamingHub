import Foundation
import Security

/// The phone's secret settings, kept in the Keychain (never logged, shown or sent anywhere but
/// to the site itself): the stream site's address, typed in once in Settings.
enum Keychain {
    private static let service = "com.grant.sportslive"

    static func load(_ account: String) -> String? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                kSecAttrAccount as String: account, kSecReturnData as String: true,
                                kSecMatchLimit as String: kSecMatchLimitOne]
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func save(_ value: String?, account: String) {
        let base: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                   kSecAttrAccount as String: account]
        SecItemDelete(base as CFDictionary)
        guard let value, !value.isEmpty else { return }
        var add = base
        add[kSecValueData as String] = Data(value.utf8)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(add as CFDictionary, nil)
    }
}

/// App-wide state: the stream site, and demo mode (CI screenshots, no site needed).
@MainActor
final class AppState: ObservableObject {
    static let shared = AppState()

    /// The stream site's home page (https://...), or nil until it's typed in.
    @Published private(set) var site: String?
    /// `-demo` launch argument: real scores from ESPN, Apple's test video as every game's stream.
    let demo = ProcessInfo.processInfo.arguments.contains("-demo")

    private init() {
        site = Keychain.load("site")
    }

    var isReady: Bool { demo || site != nil }

    /// Saves the address if it looks like one; returns false (and keeps the old one) if not.
    @discardableResult
    func setSite(_ raw: String) -> Bool {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        while s.hasSuffix("/") { s.removeLast() }
        if !s.isEmpty && !s.lowercased().hasPrefix("http") { s = "https://" + s }
        guard let u = URL(string: s), u.scheme?.hasPrefix("http") == true, u.host != nil else { return false }
        site = s
        Keychain.save(s, account: "site")
        return true
    }

    func clearSite() {
        site = nil
        Keychain.save(nil, account: "site")
    }
}

/// CI demo mode: `-demo -screen home|player|multi|settings` opens a page by itself.
enum Demo {
    static var screen: String {
        let a = ProcessInfo.processInfo.arguments
        guard let i = a.firstIndex(of: "-screen"), i + 1 < a.count else { return "home" }
        return a[i + 1]
    }
    /// Apple's public test stream, standing in for every game in demo mode.
    static let stream = URL(string: "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8")!

    /// Progress lines for CI's log ("SportsDiag"): counts and states only, never links.
    static func diag(_ s: String) {
        if ProcessInfo.processInfo.arguments.contains("-demo") { NSLog("SportsDiag %@", s) }
    }
}
