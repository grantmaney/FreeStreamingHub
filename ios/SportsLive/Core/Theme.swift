import SwiftUI

/// Sports LIVE's look, shared with the TV app's default theme ("night game"): graphite, one
/// scoreboard-amber accent, and red only for live.
enum Hub {
    static let ink = Color(red: 0.043, green: 0.055, blue: 0.075)        // #0B0E13 background
    static let surface = Color(red: 0.078, green: 0.094, blue: 0.129)    // #141821 cards
    static let surfaceHigh = Color(red: 0.114, green: 0.133, blue: 0.188) // #1D2230 chips, buttons
    static let line = Color(red: 0.165, green: 0.192, blue: 0.251)       // #2A3140 hairlines
    static let text = Color(red: 0.933, green: 0.945, blue: 0.965)       // #EEF1F6
    static let textDim = Color(red: 0.663, green: 0.694, blue: 0.749)    // #A9B1BF
    static let textFaint = Color(red: 0.541, green: 0.576, blue: 0.639)  // #8A93A3
    static let amber = Color(red: 0.949, green: 0.702, blue: 0.239)      // #F2B33D the accent
    static let live = Color(red: 0.839, green: 0.227, blue: 0.184)       // #D63A2F live, nothing else
}

extension Font {
    /// Bebas Neue: big headings.
    static func display(_ size: CGFloat) -> Font { .custom("BebasNeue-Regular", size: size, relativeTo: .title) }
    /// Manrope: everything else, scores included.
    static func body(_ size: CGFloat, _ weight: Font.Weight = .regular) -> Font {
        .custom("Manrope", size: size, relativeTo: .body).weight(weight)
    }
}

/// A primary (white) or secondary (dark) pill button.
struct HubButtonStyle: ButtonStyle {
    var primary = true
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.body(15, .semibold))
            .padding(.horizontal, 16)
            .frame(minHeight: 42)
            .background(primary ? Hub.text : Hub.surfaceHigh, in: Capsule())
            .foregroundStyle(primary ? Hub.ink : Hub.text)
            .opacity(configuration.isPressed ? 0.75 : 1)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(.easeOut(duration: 0.12), value: configuration.isPressed)
    }
}

/// The red "LIVE" pill.
struct LiveBadge: View {
    var body: some View {
        Text("LIVE").font(.body(11, .heavy)).tracking(0.8)
            .padding(.horizontal, 6).padding(.vertical, 2)
            .background(Hub.live, in: RoundedRectangle(cornerRadius: 4))
            .foregroundStyle(.white)
    }
}

/// The app's logo (the "four sports" mark), as on the TV.
struct LogoMark: View {
    var size: CGFloat = 30
    var body: some View {
        Image("Logo").resizable().frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: size * 0.22))
            .accessibilityHidden(true)
    }
}
