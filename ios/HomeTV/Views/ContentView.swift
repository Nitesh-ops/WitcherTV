import SwiftUI

struct PlayerLaunchContext: Identifiable {
    let id = UUID()
    let playlist: [Channel]
    let startIndex: Int
    let listTitle: String
}

struct ContentView: View {
    @EnvironmentObject private var prefs: PrefsManager
    @EnvironmentObject private var repository: ChannelRepository

    @State private var activePlayer: PlayerLaunchContext?
    @State private var didCheckAutoPlay = false

    var body: some View {
        ZStack {
            Theme.bgPrimary.ignoresSafeArea()
            HomeView { playlist, index, title in
                activePlayer = PlayerLaunchContext(playlist: playlist, startIndex: index, listTitle: title)
            }
        }
        .onAppear {
            guard repository.channels.isEmpty else { return }
            repository.loadInitial(prefs: prefs)
            if !didCheckAutoPlay {
                didCheckAutoPlay = true
                if prefs.autoPlayLastChannel,
                   let lastKey = prefs.lastChannelKey,
                   let idx = repository.channels.firstIndex(where: { $0.stableKey == lastKey }) {
                    let title = ChannelCategory.all.localizedName(prefs.appLanguage)
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                        activePlayer = PlayerLaunchContext(playlist: repository.channels, startIndex: idx, listTitle: title)
                    }
                }
            }
        }
        .fullScreenCover(item: $activePlayer) { ctx in
            PlayerView(
                initialPlaylist: ctx.playlist,
                initialIndex: ctx.startIndex,
                listTitle: ctx.listTitle
            )
            .environmentObject(prefs)
            .environmentObject(repository)
        }
    }
}
