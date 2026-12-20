import Foundation

struct PlaylistRefreshDiff {
    let totalCount: Int
    let addedCount: Int
    let updatedCount: Int
    let removedCount: Int
}

@MainActor
final class ChannelRepository: ObservableObject {
    @Published private(set) var channels: [Channel] = []
    @Published private(set) var isRefreshing = false
    @Published var statusMessage: String?

    private let cacheFileName = "cached_playlist.m3u"

    private var cacheFileURL: URL {
        let docs = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first!
        return docs.appendingPathComponent(cacheFileName)
    }

    func loadInitial(prefs: PrefsManager) {
        if let cachedData = try? Data(contentsOf: cacheFileURL),
           let cachedText = String(data: cachedData, encoding: .utf8) {
            let parsed = M3uParser.parse(cachedText)
            if !parsed.isEmpty {
                channels = parsed
                return
            }
        }

        if let bundledURL = Bundle.main.url(forResource: "default_channels", withExtension: "m3u"),
           let bundledData = try? Data(contentsOf: bundledURL),
           let bundledText = String(data: bundledData, encoding: .utf8) {
            channels = M3uParser.parse(bundledText)
        }

        // Trigger background refresh once a day
        let shouldAutoRefresh: Bool
        if let last = prefs.lastSyncDate {
            shouldAutoRefresh = Date().timeIntervalSince(last) > 86_400
        } else {
            shouldAutoRefresh = true
        }
        if shouldAutoRefresh {
            Task {
                _ = try? await refresh(from: prefs.playlistURL, prefs: prefs)
            }
        }
    }

    func refresh(from urlString: String, prefs: PrefsManager) async throws -> PlaylistRefreshDiff {
        guard let url = URL(string: urlString.trimmingCharacters(in: .whitespacesAndNewlines)),
              let scheme = url.scheme?.lowercased(),
              scheme == "http" || scheme == "https" else {
            throw URLError(.badURL)
        }

        isRefreshing = true
        defer { isRefreshing = false }

        let oldByKey = Dictionary(grouping: channels, by: { $0.stableKey }).compactMapValues { $0.first }
        let oldUrls = Set(channels.map { $0.streamUrl })

        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 25)
        request.setValue("*/*", forHTTPHeaderField: "Accept")
        request.setValue("WitcherTV-iOS/1.0", forHTTPHeaderField: "User-Agent")

        let (data, response) = try await URLSession.shared.data(for: request)
        if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            throw NSError(domain: "WitcherTV", code: http.statusCode, userInfo: [
                NSLocalizedDescriptionKey: "HTTP \(http.statusCode)"
            ])
        }

        guard let text = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) else {
            throw URLError(.cannotDecodeContentData)
        }

        let parsed = await Task.detached(priority: .userInitiated) {
            M3uParser.parse(text)
        }.value

        guard !parsed.isEmpty else {
            throw NSError(domain: "WitcherTV", code: -1, userInfo: [
                NSLocalizedDescriptionKey: "No playable channels found in playlist"
            ])
        }

        try? data.write(to: cacheFileURL, options: .atomic)
        channels = parsed
        prefs.lastSyncDate = Date()

        let newUrls = Set(parsed.map { $0.streamUrl })
        var added = 0
        var updated = 0
        for ch in parsed {
            if let old = oldByKey[ch.stableKey] {
                if old.streamUrl != ch.streamUrl || old.logoUrl != ch.logoUrl {
                    updated += 1
                }
            } else if !oldUrls.contains(ch.streamUrl) {
                added += 1
            }
        }
        let removed = oldUrls.subtracting(newUrls).count

        return PlaylistRefreshDiff(
            totalCount: parsed.count,
            addedCount: added,
            updatedCount: updated,
            removedCount: removed
        )
    }

    func findSiblingBackup(for current: Channel, excluding triedURLs: Set<String>) -> Channel? {
        let base = normalizeBaseName(current.name)
        guard base.count >= 3 else { return nil }
        return channels.first { candidate in
            candidate.streamUrl != current.streamUrl &&
                !triedURLs.contains(candidate.streamUrl) &&
                normalizeBaseName(candidate.name) == base
        }
    }

    private func normalizeBaseName(_ name: String) -> String {
        name.lowercased()
            .replacingOccurrences(of: #"\b(hd|sd|uhd|fhd|4k|plus|live|backup|alt)\b"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: "[^a-z0-9 ]", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "\\s{2,}", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
