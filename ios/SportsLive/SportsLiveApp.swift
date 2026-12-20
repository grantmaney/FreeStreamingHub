import AVFoundation
import SwiftUI

final class AppDelegate: NSObject, UIApplicationDelegate {
    /// Which ways the screen may turn (the iPhone player locks it sideways).
    static var orientations: UIInterfaceOrientationMask = .allButUpsideDown

    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        UIDevice.current.userInterfaceIdiom == .pad ? .all : Self.orientations
    }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        // Sound keeps playing with the silent switch on, in Picture in Picture and over AirPlay.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback, policy: .longFormVideo, options: [])
        Cast.setUp()
        StreamProxy.shared.start()
        let nav = UINavigationBarAppearance()
        nav.configureWithOpaqueBackground()
        nav.backgroundColor = UIColor(Hub.ink)
        nav.shadowColor = .clear
        let display = UIFont(name: "BebasNeue-Regular", size: 40) ?? .systemFont(ofSize: 34, weight: .bold)
        nav.largeTitleTextAttributes = [.font: display, .foregroundColor: UIColor(Hub.text)]
        nav.titleTextAttributes = [.font: UIFont(name: "Manrope", size: 17) ?? .systemFont(ofSize: 17, weight: .semibold),
                                   .foregroundColor: UIColor(Hub.text)]
        UINavigationBar.appearance().standardAppearance = nav
        UINavigationBar.appearance().compactAppearance = nav
        UINavigationBar.appearance().scrollEdgeAppearance = nav
        return true
    }

    /// A TV connected with AirPlay Screen Mirroring gets its own window: Multi-View draws its
    /// grid there full screen (TVScene), while the phone shows the controls.
    func application(_ application: UIApplication, configurationForConnecting session: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let config = UISceneConfiguration(name: nil, sessionRole: session.role)
        if session.role == .windowExternalDisplayNonInteractive {
            config.delegateClass = TVSceneDelegate.self
        }
        return config
    }
}

@main
struct SportsLiveApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate

    var body: some Scene {
        WindowGroup {
            RootView()
        }
    }
}
