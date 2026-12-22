import Foundation

final class PrefsManager: ObservableObject {
    static let defaultPlaylistURL = "https://iptv-org.github.io/iptv/countries/in.m3u"
    static let releasesURL = URL(string: "https://github.com/Nitesh-ops/WitcherTV/releases/latest")!

    private enum Keys {
        static let quality = "quality_mode"
        static let playlistURL = "playlist_url"
        static let lastChannel = "last_channel_key"
        static let autoPlayLast = "auto_play_last"
        static let appLanguage = "app_language"
        static let lastSync = "last_sync_ms"
        static let favorites = "favorite_channels"
    }

    private let defaults = UserDefaults.standard

    @Published var qualityMode: QualityMode {
        didSet { defaults.set(qualityMode.rawValue, forKey: Keys.quality) }
    }

    @Published var playlistURL: String {
        didSet {
            let trimmed = playlistURL.trimmingCharacters(in: .whitespacesAndNewlines)
            defaults.set(trimmed, forKey: Keys.playlistURL)
        }
    }

    @Published var lastChannelKey: String? {
        didSet { defaults.set(lastChannelKey, forKey: Keys.lastChannel) }
    }

    @Published var autoPlayLastChannel: Bool {
        didSet { defaults.set(autoPlayLastChannel, forKey: Keys.autoPlayLast) }
    }

    @Published var appLanguage: String {
        didSet {
            let normalized = (appLanguage == L10n.langHindi) ? L10n.langHindi : L10n.langEnglish
            if normalized != appLanguage {
                appLanguage = normalized
            }
            defaults.set(normalized, forKey: Keys.appLanguage)
        }
    }

    @Published var lastSyncDate: Date? {
        didSet {
            if let lastSyncDate {
                defaults.set(lastSyncDate.timeIntervalSince1970, forKey: Keys.lastSync)
            } else {
                defaults.removeObject(forKey: Keys.lastSync)
            }
        }
    }

    @Published private(set) var favorites: Set<String>

    init() {
        self.qualityMode = QualityMode.fromId(defaults.string(forKey: Keys.quality))

        let savedURL = defaults.string(forKey: Keys.playlistURL)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if savedURL.hasPrefix("http://") || savedURL.hasPrefix("https://") {
            self.playlistURL = savedURL
        } else {
            self.playlistURL = Self.defaultPlaylistURL
        }

        self.lastChannelKey = defaults.string(forKey: Keys.lastChannel)
        self.autoPlayLastChannel = defaults.bool(forKey: Keys.autoPlayLast)

        let savedLang = defaults.string(forKey: Keys.appLanguage) ?? L10n.langEnglish
        self.appLanguage = (savedLang == L10n.langHindi) ? L10n.langHindi : L10n.langEnglish

        let syncTs = defaults.double(forKey: Keys.lastSync)
        self.lastSyncDate = syncTs > 0 ? Date(timeIntervalSince1970: syncTs) : nil

        let savedFavs = defaults.stringArray(forKey: Keys.favorites) ?? []
        self.favorites = Set(savedFavs)
    }

    func isFavorite(_ channelKey: String) -> Bool {
        favorites.contains(channelKey)
    }

    @discardableResult
    func toggleFavorite(_ channelKey: String) -> Bool {
        let added: Bool
        if favorites.contains(channelKey) {
            favorites.remove(channelKey)
            added = false
        } else {
            favorites.insert(channelKey)
            added = true
        }
        defaults.set(Array(favorites), forKey: Keys.favorites)
        return added
    }

    func clearFavorites() {
        favorites.removeAll()
        defaults.removeObject(forKey: Keys.favorites)
    }
}
