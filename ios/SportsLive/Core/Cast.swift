import Foundation
import SwiftUI
#if canImport(GoogleCast)
import GoogleCast
#endif

/// Chromecast (Google Cast SDK, Google's free default receiver): plays one game on any
/// Chromecast or Google TV. The TV fetches the game through this phone's StreamProxy (so the
/// phone has to stay on the same Wi-Fi with Sports LIVE open). Multi-View casts over AirPlay
/// instead (the default receiver plays one video).
@MainActor
final class Cast: NSObject, ObservableObject {
    static let shared = Cast()

    @Published private(set) var connected = false
    @Published private(set) var deviceName: String?
    @Published private(set) var playing = false
    @Published private(set) var position: Double = 0
    @Published private(set) var duration: Double = 0
    @Published private(set) var idle = true
    private var poll: Timer?

    static func setUp() {
        #if canImport(GoogleCast)
        let criteria = GCKDiscoveryCriteria(applicationID: kGCKDefaultMediaReceiverApplicationID)
        let options = GCKCastOptions(discoveryCriteria: criteria)
        options.physicalVolumeButtonsWillControlDeviceVolume = true
        options.suspendSessionsWhenBackgrounded = false
        GCKCastContext.setSharedInstanceWith(options)
        GCKCastContext.sharedInstance().useDefaultExpandedMediaControls = false
        GCKLogger.sharedInstance().delegate = nil
        GCKCastContext.sharedInstance().sessionManager.add(shared)
        #endif
    }

    #if canImport(GoogleCast)
    private var client: GCKRemoteMediaClient? { GCKCastContext.sharedInstance().sessionManager.currentCastSession?.remoteMediaClient }
    #endif

    private var loggedError = false

    /// Starts [url] (a StreamProxy playlist on the Wi-Fi address) on the Chromecast. [fmp4] says
    /// what the video pieces are (fragmented MP4 or MPEG-TS); the Chromecast can't tell by itself.
    func load(url: URL, title: String, subtitle: String?, poster: URL?, startAt: Double, subtitles: URL?, fmp4: Bool?) {
        #if canImport(GoogleCast)
        guard let client else { return }
        let meta = GCKMediaMetadata(metadataType: subtitle == nil ? .movie : .tvShow)
        meta.setString(title, forKey: kGCKMetadataKeyTitle)
        if let subtitle { meta.setString(subtitle, forKey: kGCKMetadataKeySubtitle) }
        if let poster { meta.addImage(GCKImage(url: poster, width: 342, height: 513)) }
        let b = GCKMediaInformationBuilder(contentURL: url)
        b.contentID = url.absoluteString
        b.streamType = .live
        b.contentType = "application/x-mpegURL"
        // Left unset, the Chromecast expects MPEG-TS pieces (the usual kind); MP4 has to be named.
        if fmp4 == true {
            b.hlsSegmentFormat = .FMP4
            b.hlsVideoSegmentFormat = .FMP4
        }
        StreamProxy.shared.log("Chromecast \(deviceName ?? ""): loading (\(fmp4 == true ? "MP4" : fmp4 == false ? "TS" : "unknown") pieces)")
        loggedError = false
        b.metadata = meta
        var active: [NSNumber]?
        if let subtitles, let track = GCKMediaTrack(identifier: 1, contentIdentifier: subtitles.absoluteString, contentType: "text/vtt",
                                      type: .text, textSubtype: .subtitles, name: "English", languageCode: "en", customData: nil) {
            b.mediaTracks = [track]
            active = [1]
            let style = GCKMediaTextTrackStyle.createDefault()
            style.backgroundColor = GCKColor(cssString: "#00000099")
            style.fontScale = 1.1
            b.textTrackStyle = style
        }
        let opts = GCKMediaLoadOptions()
        if startAt > 0 { opts.playPosition = startAt }  // live games start at the live edge
        opts.autoplay = true
        opts.activeTrackIDs = active
        let request = client.loadMedia(b.build(), with: opts)
        request.delegate = self
        startPolling()
        #endif
    }

    func togglePlay() {
        #if canImport(GoogleCast)
        guard let client else { return }
        if playing { client.pause() } else { client.play() }
        #endif
    }

    func seek(to t: Double) {
        #if canImport(GoogleCast)
        let o = GCKMediaSeekOptions()
        o.interval = max(0, t)
        o.resumeState = .unchanged
        client?.seek(with: o)
        position = max(0, t)
        #endif
    }

    func setMuted(_ muted: Bool) {
        #if canImport(GoogleCast)
        client?.setStreamMuted(muted)
        #endif
    }

    func stopCasting() {
        #if canImport(GoogleCast)
        client?.stop()
        GCKCastContext.sharedInstance().sessionManager.endSessionAndStopCasting(true)
        #endif
    }

    private func startPolling() {
        poll?.invalidate()
        poll = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.refresh() }
        }
    }

    private func refresh() {
        #if canImport(GoogleCast)
        guard let client, let status = client.mediaStatus else { idle = true; playing = false; return }
        position = client.approximateStreamPosition()
        duration = status.mediaInformation?.streamDuration ?? duration
        if !duration.isFinite { duration = 0 }
        playing = status.playerState == .playing || status.playerState == .buffering
        idle = status.playerState == .idle
        if idle && status.idleReason == .error && !loggedError {
            loggedError = true
            StreamProxy.shared.log("Chromecast: the TV stopped with an error")
        }
        #endif
    }
}

#if canImport(GoogleCast)
extension Cast: GCKRequestDelegate {
    nonisolated func requestDidComplete(_ request: GCKRequest) {
        Task { @MainActor in StreamProxy.shared.log("Chromecast: the TV accepted the video") }
    }
    nonisolated func request(_ request: GCKRequest, didFailWithError error: GCKError) {
        let msg = error.localizedDescription
        Task { @MainActor in StreamProxy.shared.log("Chromecast: the TV refused the video (\(msg))") }
    }
}

extension Cast: GCKSessionManagerListener {
    nonisolated func sessionManager(_ m: GCKSessionManager, didStart session: GCKSession) {
        let name = session.device.friendlyName
        Task { @MainActor in self.connected = true; self.deviceName = name; self.startPolling() }
    }
    nonisolated func sessionManager(_ m: GCKSessionManager, didResumeSession session: GCKSession) {
        let name = session.device.friendlyName
        Task { @MainActor in self.connected = true; self.deviceName = name; self.startPolling() }
    }
    nonisolated func sessionManager(_ m: GCKSessionManager, didEnd session: GCKSession, withError error: Error?) {
        Task { @MainActor in self.connected = false; self.deviceName = nil; self.poll?.invalidate(); self.idle = true; self.playing = false }
    }
    nonisolated func sessionManager(_ m: GCKSessionManager, didFailToStart session: GCKSession, withError error: Error) {
        Task { @MainActor in self.connected = false; self.deviceName = nil }
    }
}

/// Google's Cast button (it shows only when a Chromecast is on the Wi-Fi).
struct CastButton: UIViewRepresentable {
    func makeUIView(context: Context) -> GCKUICastButton {
        let b = GCKUICastButton(frame: CGRect(x: 0, y: 0, width: 28, height: 28))
        b.tintColor = .white
        return b
    }
    func updateUIView(_ v: GCKUICastButton, context: Context) {}
}
#else
struct CastButton: View { var body: some View { EmptyView() } }
#endif
