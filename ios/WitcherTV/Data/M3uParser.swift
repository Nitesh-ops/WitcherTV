import Foundation

/// Lightweight, fault-tolerant M3U / M3U8 playlist parser tailored for Indian FTA playlists
/// (ported from Android M3uParser.kt — preserves Hindi-first sorting, EXTVLCOPT headers, and categories).
enum M3uParser {
    private static let attrRegex = try! NSRegularExpression(pattern: #"([a-zA-Z0-9_-]+)="([^"]*)""#)
    private static let resRegex = try! NSRegularExpression(pattern: #"\((\d{3,4}p)\)"#, options: .caseInsensitive)
    private static let geoRegex = try! NSRegularExpression(pattern: #"\[Geo-blocked\]"#, options: .caseInsensitive)
    private static let not247Regex = try! NSRegularExpression(pattern: #"\[Not 24/7\]"#, options: .caseInsensitive)

    static func parse(_ content: String) -> [Channel] {
        var results: [Channel] = []
        results.reserveCapacity(512)
        var seenUrls = Set<String>()
        seenUrls.reserveCapacity(512)

        var pendingName = ""
        var pendingId = ""
        var pendingLogo = ""
        var pendingGroup = ""
        var pendingUserAgent: String?
        var pendingReferrer: String?
        var pendingLanguage = ""

        content.enumerateLines { rawLine, _ in
            let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !line.isEmpty else { return }

            let lower = line.lowercased()
            if lower.hasPrefix("#extinf:") {
                let commaIdx = findTitleComma(in: line)
                let metaPart: String
                if let commaIdx {
                    metaPart = String(line[..<commaIdx])
                    let afterComma = line.index(after: commaIdx)
                    pendingName = String(line[afterComma...]).trimmingCharacters(in: .whitespacesAndNewlines)
                } else {
                    metaPart = line
                    pendingName = ""
                }

                var attrs: [String: String] = [:]
                let nsMeta = metaPart as NSString
                let matches = attrRegex.matches(in: metaPart, range: NSRange(location: 0, length: nsMeta.length))
                for m in matches where m.numberOfRanges >= 3 {
                    let key = nsMeta.substring(with: m.range(at: 1)).lowercased()
                    let val = nsMeta.substring(with: m.range(at: 2)).trimmingCharacters(in: .whitespacesAndNewlines)
                    attrs[key] = val
                }

                pendingId = attrs["tvg-id"] ?? ""
                pendingLogo = attrs["tvg-logo"] ?? ""
                pendingGroup = attrs["group-title"] ?? ""
                pendingUserAgent = attrs["http-user-agent"].flatMap { $0.isEmpty ? nil : $0 }
                pendingReferrer = attrs["http-referrer"].flatMap { $0.isEmpty ? nil : $0 }
                    ?? attrs["http-referer"].flatMap { $0.isEmpty ? nil : $0 }
                pendingLanguage = attrs["tvg-language"] ?? ""
            } else if lower.hasPrefix("#extvlcopt:") {
                if let colonIdx = line.firstIndex(of: ":") {
                    let opt = String(line[line.index(after: colonIdx)...]).trimmingCharacters(in: .whitespacesAndNewlines)
                    if let eqIdx = opt.firstIndex(of: "=") {
                        let key = String(opt[..<eqIdx]).trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                        let value = String(opt[opt.index(after: eqIdx)...]).trimmingCharacters(in: .whitespacesAndNewlines)
                        if !value.isEmpty {
                            switch key {
                            case "http-user-agent":
                                pendingUserAgent = value
                            case "http-referrer", "http-referer":
                                pendingReferrer = value
                            default:
                                break
                            }
                        }
                    }
                }
            } else if line.hasPrefix("#") {
                return
            } else if lower.hasPrefix("http://") || lower.hasPrefix("https://") {
                if seenUrls.insert(line).inserted {
                    let rawTitle = pendingName.isEmpty ? extractFallbackName(from: line) : pendingName
                    let resHint = firstCapture(resRegex, in: rawTitle)?.lowercased() ?? ""
                    let isGeo = hasMatch(geoRegex, in: rawTitle)
                    let isNot247 = hasMatch(not247Regex, in: rawTitle)
                    var cleanName = replacing(resRegex, in: rawTitle, with: "")
                    cleanName = replacing(geoRegex, in: cleanName, with: "")
                    cleanName = replacing(not247Regex, in: cleanName, with: "")
                    cleanName = cleanName
                        .replacingOccurrences(of: "\\s{2,}", with: " ", options: .regularExpression)
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    if cleanName.isEmpty { cleanName = rawTitle }

                    let category = classifyCategory(rawGroup: pendingGroup, name: cleanName)
                    let langGroup = classifyLanguageRank(name: cleanName, tvgLang: pendingLanguage, rawGroup: pendingGroup)
                    let baseGroup = pendingGroup.isEmpty ? category.displayName : pendingGroup
                    let storedGroup = (langGroup == 0) ? "Hindi|\(baseGroup)" : baseGroup

                    results.append(
                        Channel(
                            number: results.count + 1,
                            channelId: pendingId,
                            name: cleanName,
                            streamUrl: line,
                            logoUrl: pendingLogo,
                            category: category,
                            rawGroup: storedGroup,
                            resolutionHint: resHint,
                            userAgent: pendingUserAgent,
                            referrer: pendingReferrer,
                            isGeoBlocked: isGeo,
                            isNot24x7: isNot247
                        )
                    )
                }

                pendingName = ""
                pendingId = ""
                pendingLogo = ""
                pendingGroup = ""
                pendingUserAgent = nil
                pendingReferrer = nil
                pendingLanguage = ""
            }
        }

        let sorted = results.sorted { a, b in
            let la = languageRank(from: a)
            let lb = languageRank(from: b)
            if la != lb { return la < lb }

            let pa = priorityRank(a)
            let pb = priorityRank(b)
            if pa != pb { return pa < pb }

            if a.category.rawValue != b.category.rawValue {
                return a.category.rawValue < b.category.rawValue
            }

            return a.name.localizedCaseInsensitiveCompare(b.name) == .orderedAscending
        }

        return sorted.enumerated().map { idx, ch in
            Channel(
                number: idx + 1,
                channelId: ch.channelId,
                name: ch.name,
                streamUrl: ch.streamUrl,
                logoUrl: ch.logoUrl,
                category: ch.category,
                rawGroup: ch.rawGroup,
                resolutionHint: ch.resolutionHint,
                userAgent: ch.userAgent,
                referrer: ch.referrer,
                isGeoBlocked: ch.isGeoBlocked,
                isNot24x7: ch.isNot24x7
            )
        }
    }

    private static func languageRank(from ch: Channel) -> Int {
        if ch.rawGroup.hasPrefix("Hindi|") { return 0 }
        return classifyLanguageRank(name: ch.name, tvgLang: "", rawGroup: ch.rawGroup)
    }

    private static func classifyLanguageRank(name: String, tvgLang: String, rawGroup: String) -> Int {
        let lang = tvgLang.lowercased()
        let n = name.lowercased()
        let g = rawGroup.lowercased()

        if lang.contains("hindi") || lang == "hin" { return 0 }
        if lang.contains("marathi") || lang.contains("gujarat") || lang.contains("punjab") || lang.contains("bhojpur") { return 1 }
        if lang.contains("bengal") || lang.contains("bangla") || lang.contains("odia") || lang.contains("oriya") || lang.contains("assam") { return 2 }
        if lang.contains("tamil") || lang.contains("telugu") || lang.contains("kannad") || lang.contains("malayal") { return 3 }
        if lang.contains("urdu") || lang.contains("english") { return 4 }

        let nonHindiGroup1 = ["marathi", "gujarati", "gujarat", "punjabi", "punjab", "bhojpuri", "rajasthani", "haryanvi", "chhattisgarhi"]
        let nonHindiGroup2 = ["bengali", "bangla", "kolkata", "odia", "oriya", "assamese", "assam", "manipur", "tripura", "sikkim", "arun prabha"]
        let nonHindiGroup3 = ["tamil", "telugu", "kannada", "malayalam", "malayal", "suvarna", "kairali", "asianet", "sun tv", "surya", "gemini", "udaya", "etv ", "polimer", "puthiya", "sakshi", "ntr", "abn", "v6", "tnews", "10 tv", "6 tv", "99tv", "7s ", "aaryaa", "aaseervatham", "24 news", "mathrubhumi", "manorama", "reporter tv", "janam tv", "kaumudy", "amrita", "chandana", "saptagiri", "yadagiri", "podhigai", "sahyadri", "girnar"]
        let nonHindiGroup4 = ["urdu", "kashmir", "sindhi", "nepali", "mizo", "khasi", "english", "global", "world", "international", "uk", "usa"]

        if nonHindiGroup1.contains(where: { n.contains($0) }) { return 1 }
        if nonHindiGroup2.contains(where: { n.contains($0) }) { return 2 }
        if nonHindiGroup3.contains(where: { n.contains($0) }) { return 3 }
        if nonHindiGroup4.contains(where: { n.contains($0) }) { return 4 }

        let hay = "\(n) \(g)"
        let hindiKeywords = [
            "hindi", "dd national", "dd news", "dd sports", "dd india", "dd bharati", "dd kisan",
            "dd bihar", "dd up", "dd uttar", "dd madhya", "dd rajasthan", "dd haryana",
            "dd himachal", "dd uttarakhand", "dd jharkhand", "dd chhattisgarh",
            "aaj tak", "ndtv india", "india tv", "zee news", "zee hindustan", "zee bihar", "zee mp", "zee up", "zee rajasthan",
            "abp news", "abp ganga", "republic bharat", "news18 india", "news 18 india", "news18 up", "news18 bihar", "news18 mp", "news18 rajasthan",
            "tv9 bharatvarsh", "good news today", "news24", "news 24", "times now navbharat", "sudarshan", "india news", "sahara samay", "bharat samachar",
            "samachar", "khabar", "bharat", "hindustan", "aaj ki", "janta tv", "sadhna", "k news", "live bharat", "jan tv", "news nation", "news state", "bansal news", "inh news", "swaraj",
            "aastha", "sanskar", "satsang", "bhakti", "dharma", "divya", "ishwar", "darshan", "shri", "ram", "shiv", "krishna", "vedic", "arihant", "aadinath", "jinvani", "paras", "mahavira", "peace of mind",
            "anmol cinema", "b4u movies", "b4u kadak", "b4u music", "sony max", "sony entertainment", "sony wah", "goldmines", "filmy", "cinema tv", "shemaroo", "dangal", "enterr10", "big magic", "nazara", "ishara", "manoranjan", "all time movies", "dhoom", "showbox",
            "9xm", "9x jalwa", "mastiii", "zing", "music india", "yrf", "sangeet",
            "star sports khel", "kabaddi", "sansad tv", "gyan darshan", "swayam prabha", "pm e-vidya", "e-vidya", "shutter", "epic", "chumbak", "the q", "unique", "atrangi", "wow", "josh", "apna"
        ]
        if hindiKeywords.contains(where: { hay.contains($0) }) { return 0 }

        return 1
    }

    private static func findTitleComma(in line: String) -> String.Index? {
        var inQuotes = false
        for idx in line.indices {
            let ch = line[idx]
            if ch == "\"" {
                inQuotes.toggle()
            } else if ch == "," && !inQuotes {
                return idx
            }
        }
        return line.lastIndex(of: ",")
    }

    private static func extractFallbackName(from url: String) -> String {
        let lastSegment = url.split(separator: "/").last.map(String.init) ?? ""
        let noQuery = lastSegment.split(separator: "?").first.map(String.init) ?? lastSegment
        let noExt = noQuery.split(separator: ".").first.map(String.init) ?? noQuery
        let cleaned = noExt
            .replacingOccurrences(of: "_", with: " ")
            .replacingOccurrences(of: "-", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return cleaned.isEmpty ? "Live Channel" : cleaned
    }

    private static func priorityRank(_ ch: Channel) -> Int {
        let n = ch.name.lowercased()
        if n.hasPrefix("dd national") { return 0 }
        if n.hasPrefix("dd news") { return 1 }
        if n.hasPrefix("dd sports") { return 2 }
        if n.hasPrefix("dd india") { return 3 }
        if n.hasPrefix("aaj tak") { return 4 }
        if n.hasPrefix("ndtv") { return 5 }
        if n.hasPrefix("india tv") { return 6 }
        if n.hasPrefix("republic") { return 7 }
        if n.hasPrefix("zee news") { return 8 }
        if n.hasPrefix("news18") || n.hasPrefix("news 18") { return 9 }
        if n.hasPrefix("dd ") { return 10 }
        if n.hasPrefix("aastha") || n.hasPrefix("sanskar") { return 11 }
        if n.hasPrefix("9xm") || n.hasPrefix("9x ") { return 12 }
        switch ch.category {
        case .sports: return 13
        case .movies: return 15
        case .news: return 18
        case .entertainment: return 20
        case .devotional: return 22
        case .music: return 24
        case .kids: return 26
        default: return 30
        }
    }

    private static func classifyCategory(rawGroup: String, name: String) -> ChannelCategory {
        let tokens = rawGroup
            .lowercased()
            .split(whereSeparator: { ";,/|".contains($0) })
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }

        for t in tokens {
            if t.contains("sport") || t.contains("cricket") || t.contains("kabaddi") { return .sports }
            if t.contains("movie") || t.contains("cinema") || t.contains("film") { return .movies }
            if t.contains("kid") || t.contains("animation") || t.contains("cartoon") { return .kids }
            if t.contains("news") || t.contains("business") || t.contains("legislative") { return .news }
            if t.contains("music") { return .music }
            if t.contains("relig") || t.contains("devot") || t.contains("spirit") { return .devotional }
            if t.contains("educat") || t.contains("document") || t.contains("science") || t.contains("culture") { return .education }
            if t.contains("entertain") || t.contains("comedy") || t.contains("family") || t.contains("classic") || t.contains("lifestyle") { return .entertainment }
            if t.contains("general") { return .general }
        }

        let n = name.lowercased()
        if n.contains("sport") || n.contains("cricket") || n.contains("kabaddi") || n.contains("ten ") { return .sports }
        if n.contains("movie") || n.contains("cinema") || n.contains("filmy") || n.contains("b4u") || n.contains("goldmines") { return .movies }
        if n.contains("news") || n.contains("samachar") || n.contains("aaj tak") || n.contains("ndtv") || n.contains("tv9") || n.contains("abp") { return .news }
        if n.contains("bhakti") || n.contains("aastha") || n.contains("sanskar") || n.contains("satsang") || n.contains("darshan") || n.contains("gurbani") { return .devotional }
        if n.contains("music") || n.contains("9xm") || n.contains("mastiii") || n.contains("songs") || n.contains("jalwa") { return .music }
        if n.contains("kids") || n.contains("cartoon") || n.contains("pogo") || n.contains("junior") { return .kids }
        if n.contains("gyan") || n.contains("swayam") || n.contains("vidya") || n.contains("edu") { return .education }
        return .other
    }

    private static func firstCapture(_ regex: NSRegularExpression, in text: String) -> String? {
        let ns = text as NSString
        guard let match = regex.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)),
              match.numberOfRanges >= 2 else { return nil }
        return ns.substring(with: match.range(at: 1))
    }

    private static func hasMatch(_ regex: NSRegularExpression, in text: String) -> Bool {
        let ns = text as NSString
        return regex.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)) != nil
    }

    private static func replacing(_ regex: NSRegularExpression, in text: String, with replacement: String) -> String {
        let ns = text as NSString
        return regex.stringByReplacingMatches(in: text, range: NSRange(location: 0, length: ns.length), withTemplate: replacement)
    }
}
