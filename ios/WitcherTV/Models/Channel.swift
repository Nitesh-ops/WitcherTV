import Foundation

enum QualityMode: String, CaseIterable, Identifiable, Codable {
    case auto = "auto"
    case hd1080 = "1080p"
    case hd720 = "720p"
    case sd480 = "480p"

    var id: String { rawValue }

    var labelKey: String {
        switch self {
        case .auto: return "qual_auto_label"
        case .hd1080: return "qual_1080_label"
        case .hd720: return "qual_720_label"
        case .sd480: return "qual_480_label"
        }
    }

    var descKey: String {
        switch self {
        case .auto: return "qual_auto_desc"
        case .hd1080: return "qual_1080_desc"
        case .hd720: return "qual_720_desc"
        case .sd480: return "qual_480_desc"
        }
    }

    var maxPresentationSize: CGSize {
        switch self {
        case .auto: return .zero
        case .hd1080: return CGSize(width: 1920, height: 1080)
        case .hd720: return CGSize(width: 1280, height: 720)
        case .sd480: return CGSize(width: 854, height: 480)
        }
    }

    var preferredPeakBitRate: Double {
        switch self {
        case .auto: return 0
        case .hd1080: return 6_000_000
        case .hd720: return 3_000_000
        case .sd480: return 1_200_000
        }
    }

    func localizedLabel(_ lang: String) -> String {
        L10n.string(labelKey, lang: lang)
    }

    func localizedShortLabel(_ lang: String) -> String {
        switch self {
        case .auto: return L10n.string("qual_auto_short", lang: lang)
        case .hd1080: return "1080p"
        case .hd720: return "720p"
        case .sd480: return "480p"
        }
    }

    func localizedDesc(_ lang: String) -> String {
        L10n.string(descKey, lang: lang)
    }

    static func fromId(_ id: String?) -> QualityMode {
        guard let id else { return .auto }
        return QualityMode(rawValue: id) ?? .auto
    }
}

enum ChannelCategory: Int, CaseIterable, Identifiable, Codable {
    case all = 0
    case favorites
    case news
    case sports
    case movies
    case entertainment
    case music
    case devotional
    case kids
    case education
    case general
    case other

    var id: Int { rawValue }

    var displayName: String {
        switch self {
        case .all: return "All"
        case .favorites: return "Favorites"
        case .news: return "News"
        case .sports: return "Sports"
        case .movies: return "Movies"
        case .entertainment: return "Entertainment"
        case .music: return "Music"
        case .devotional: return "Devotional"
        case .kids: return "Kids"
        case .education: return "Education"
        case .general: return "General"
        case .other: return "Other"
        }
    }

    var hindiName: String {
        switch self {
        case .all: return "सभी"
        case .favorites: return "पसंदीदा"
        case .news: return "समाचार"
        case .sports: return "खेल"
        case .movies: return "फ़िल्में"
        case .entertainment: return "मनोरंजन"
        case .music: return "संगीत"
        case .devotional: return "भक्ति"
        case .kids: return "बच्चे"
        case .education: return "शिक्षा"
        case .general: return "सामान्य"
        case .other: return "अन्य"
        }
    }

    var labelKey: String {
        switch self {
        case .all: return "cat_all"
        case .favorites: return "cat_favorites"
        case .news: return "cat_news"
        case .sports: return "cat_sports"
        case .movies: return "cat_movies"
        case .entertainment: return "cat_entertainment"
        case .music: return "cat_music"
        case .devotional: return "cat_devotional"
        case .kids: return "cat_kids"
        case .education: return "cat_education"
        case .general: return "cat_general"
        case .other: return "cat_other"
        }
    }

    var symbolName: String {
        switch self {
        case .all: return "square.grid.2x2"
        case .favorites: return "star.fill"
        case .news: return "newspaper"
        case .sports: return "sportscourt"
        case .movies: return "film"
        case .entertainment: return "tv"
        case .music: return "music.note"
        case .devotional: return "sparkles"
        case .kids: return "face.smiling"
        case .education: return "book"
        case .general: return "dot.radiowaves.left.and.right"
        case .other: return "rectangle.stack"
        }
    }

    func localizedName(_ lang: String) -> String {
        L10n.string(labelKey, lang: lang)
    }

    func matchesSearch(_ queryLower: String) -> Bool {
        displayName.lowercased().contains(queryLower) ||
            hindiName.lowercased().contains(queryLower)
    }
}

struct Channel: Identifiable, Hashable, Codable {
    let number: Int
    let channelId: String
    let name: String
    let streamUrl: String
    let logoUrl: String
    let category: ChannelCategory
    let rawGroup: String
    let resolutionHint: String
    let userAgent: String?
    let referrer: String?
    let isGeoBlocked: Bool
    let isNot24x7: Bool

    var id: String { streamUrl }

    var stableKey: String {
        channelId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? streamUrl : channelId
    }

    var initials: String {
        let cleaned = name
            .replacingOccurrences(of: "[^A-Za-z0-9 ]", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let words = cleaned.split(whereSeparator: { $0.isWhitespace })
        if words.count >= 2 {
            let a = words[0].prefix(1)
            let b = words[1].prefix(1)
            return "\(a)\(b)".uppercased()
        } else if let first = words.first {
            return String(first.prefix(2)).uppercased()
        }
        return "TV"
    }
}
