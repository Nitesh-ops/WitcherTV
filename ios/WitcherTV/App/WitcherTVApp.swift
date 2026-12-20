import AVFoundation
import SwiftUI

@main
struct WitcherTVApp: App {
    @StateObject private var prefs = PrefsManager()
    @StateObject private var repository = ChannelRepository()

    init() {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback, options: [])
        try? AVAudioSession.sharedInstance().setActive(true)
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(prefs)
                .environmentObject(repository)
                .preferredColorScheme(.dark)
                .tint(Theme.accentFocus)
        }
    }
}
