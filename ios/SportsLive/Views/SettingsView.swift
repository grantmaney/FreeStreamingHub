import SwiftUI

struct SettingsView: View {
    @ObservedObject private var app = AppState.shared
    @Environment(\.dismiss) private var dismiss
    @State private var typed = ""
    @State private var editing = false
    @State private var bad = false
    @State private var castLog: [String] = []

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if app.site != nil && !editing {
                        LabeledContent("Stream site") { Label("Saved", systemImage: "checkmark.circle.fill").foregroundStyle(Hub.amber) }
                        Button("Change address") { typed = ""; editing = true }
                    } else {
                        TextField("https://…", text: $typed)
                            .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
                        Button("Save") {
                            if app.setSite(typed) {
                                bad = false
                                editing = false
                                typed = ""
                                Task { await LiveStore.shared.refresh() }
                            } else {
                                bad = true
                            }
                        }
                        .disabled(typed.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                } header: { Text("Stream site") } footer: {
                    Text(bad ? "That doesn't look like a web address. It should start with https://."
                         : "The same site the TV app finds games on (SPORTS_FEED_SOURCE_4 on your PC). It's kept on this phone only, in its Keychain, and never shown again.")
                }
                Section {
                    Text("**One game:** tap the Cast or AirPlay button in the player.")
                    Text("**Multi-View:** open Control Center › Screen Mirroring › your TV, then start Multi-View. The grid shows on the TV and this phone becomes the controller.")
                    Text("Keep Sports LIVE open on the phone while casting: the TV gets the game through it.")
                } header: { Text("Watching on a TV") }
                .font(.body(14))
                Section {
                    if castLog.isEmpty {
                        Text("Nothing yet. Play a game and tap AirPlay or Cast, then look here.")
                    } else {
                        ForEach(Array(castLog.enumerated()), id: \.offset) { _, line in
                            Text(line).font(.system(size: 12, design: .monospaced))
                        }
                    }
                } header: { Text("Casting check") } footer: {
                    Text("What a TV asked this phone for during AirPlay or Chromecast, and how it went. If casting doesn't play, a screenshot of this helps find out why.")
                }
                .font(.body(13)).foregroundStyle(Hub.textDim)
                Section("About") {
                    LabeledContent("Version", value: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0")
                    Text("Scores from ESPN. A personal project: streams come from a third-party website; this app hosts nothing.")
                }
                .font(.body(13)).foregroundStyle(Hub.textDim)
            }
            .scrollContentBackground(.hidden)
            .background(Hub.ink.ignoresSafeArea())
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .onAppear { castLog = StreamProxy.shared.castLog }
        }
        .preferredColorScheme(.dark)
        .tint(Hub.amber)
    }
}
