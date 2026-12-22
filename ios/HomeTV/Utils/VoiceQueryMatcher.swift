import Foundation

enum VoiceAction {
    case playChannel(Channel)
    case openCategory(ChannelCategory)
    case filterQuery(String)
    case tuneNumber(Int)
}

/// Understands spoken voice commands in BOTH English and Hindi (plus Hinglish).
/// Ported from Android VoiceQueryMatcher.kt with Unicode-safe boundary regexes.
enum VoiceQueryMatcher {
    private static let fillerWords = [
        "play", "open", "show", "watch", "switch to", "turn on", "put on", "go to", "find", "search",
        "channel", "number", "no.", "no",
        "चलाओ", "लगाओ", "लगा दो", "चला दो", "खोलो", "खोल दो", "दिखाओ", "दिखा दो", "सर्च करो", "खोजो", "देखना है", "देखना", "चैनल", "नंबर", "पर", "वाला",
        "chalao", "chala do", "chala", "lagao", "laga do", "kholo", "dikhao", "dekhna hai", "search karo"
    ]

    private static let phraseMap: [(String, String)] = [
        ("आज तक", "aaj tak"),
        ("आजतक", "aaj tak"),
        ("डीडी नेशनल", "dd national"),
        ("डीडी न्यूज़", "dd news"),
        ("डीडी न्यूज", "dd news"),
        ("डीडी समाचार", "dd news"),
        ("डीडी स्पोर्ट्स", "dd sports"),
        ("डीडी इंडिया", "dd india"),
        ("डीडी भारती", "dd bharati"),
        ("दूरदर्शन", "dd national"),
        ("इंडिया टीवी", "india tv"),
        ("इंडिया न्यूज़", "india news"),
        ("ज़ी न्यूज़", "zee news"),
        ("जी न्यूज", "zee news"),
        ("जी न्यूज़", "zee news"),
        ("एनडीटीवी", "ndtv"),
        ("एबीपी न्यूज़", "abp news"),
        ("एबीपी", "abp"),
        ("रिपब्लिक भारत", "republic bharat"),
        ("रिपब्लिक", "republic"),
        ("टीवी 9", "tv9"),
        ("टीवी9", "tv9"),
        ("टीवी नाइन", "tv9"),
        ("न्यूज़ 18", "news18"),
        ("न्यूज 18", "news18"),
        ("आस्था", "aastha"),
        ("संस्कार", "sanskar"),
        ("सत्संग", "satsang"),
        ("स्टार स्पोर्ट्स", "star sports"),
        ("सोनी मैक्स", "sony max"),
        ("सोनी", "sony"),
        ("अनमोल सिनेमा", "anmol cinema"),
        ("बी4यू", "b4u"),
        ("बी फोर यू", "b4u"),
        ("नाइन एक्स एम", "9xm"),
        ("मस्ती", "mastiii"),
        ("कबड्डी", "kabaddi")
    ]

    private static let hindiNumbers: [String: Int] = [
        "एक": 1, "दो": 2, "तीन": 3, "चार": 4, "पांच": 5, "पाँच": 5,
        "छह": 6, "सात": 7, "आठ": 8, "नौ": 9, "दस": 10,
        "one": 1, "two": 2, "three": 3, "four": 4, "five": 5,
        "six": 6, "seven": 7, "eight": 8, "nine": 9, "ten": 10
    ]

    private static let categoryKeywords: [(ChannelCategory, [String])] = [
        (.favorites, ["favorites", "favourite", "fav", "पसंदीदा", "फेवरेट"]),
        (.news, ["news", "samachar", "khabar", "समाचार", "न्यूज़", "न्यूज", "खबर", "खबरें"]),
        (.sports, ["sports", "sport", "cricket", "khel", "खेल", "स्पोर्ट्स", "स्पोर्ट", "क्रिकेट"]),
        (.movies, ["movies", "movie", "cinema", "film", "films", "फ़िल्में", "फिल्म", "फिल्में", "मूवी", "मूवीज़", "सिनेमा"]),
        (.entertainment, ["entertainment", "serial", "drama", "comedy", "मनोरंजन", "सीरियल", "कॉमेडी", "नातक", "नाटक"]),
        (.music, ["music", "songs", "song", "gana", "gane", "संगीत", "गाना", "गाने", "म्यूज़िक", "म्यूजिक"]),
        (.devotional, ["devotional", "bhakti", "religious", "spiritual", "bhajan", "भक्ति", "धर्म", "आध्यात्मिक", "भजन", "सत्संग"]),
        (.kids, ["kids", "kid", "cartoon", "cartoons", "bacche", "बच्चे", "बच्चों", "कार्टून", "किड्स"]),
        (.education, ["education", "study", "documentary", "science", "शिक्षा", "पढ़ाई", "विज्ञान", "एजुकेशन"]),
        (.all, ["all channels", "all", "sabhi", "सभी चैनल", "सभी", "सारे"])
    ]

    static func resolve(_ rawSpoken: String, channels: [Channel]) -> VoiceAction {
        let original = rawSpoken.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = original.lowercased()
            .replacingOccurrences(of: "[.,!?।\"']+", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "\\s{2,}", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)

        let cleaned = stripFillers(lower)

        // 1. Direct channel number (e.g. "9", "channel 9", "चैनल नौ")
        var directNum: Int? = Int(cleaned)
        if directNum == nil,
           let range = cleaned.range(of: #"\b\d{1,4}\b"#, options: .regularExpression) {
            let numStr = String(cleaned[range])
            let remainder = cleaned.replacingOccurrences(of: numStr, with: "").trimmingCharacters(in: .whitespacesAndNewlines)
            if remainder.isEmpty {
                directNum = Int(numStr)
            }
        }
        if directNum == nil {
            directNum = hindiNumbers[cleaned]
        }
        if let num = directNum, channels.contains(where: { $0.number == num }) {
            return .tuneNumber(num)
        }

        // 2. Translate Hindi channel phrases
        var normalized = cleaned
        for (hiPhrase, enToken) in phraseMap {
            if lower.contains(hiPhrase) || cleaned.contains(hiPhrase) {
                normalized = enToken
                break
            }
        }

        // 3. Exact or close channel name match
        if let exact = channels.first(where: { $0.name.lowercased() == normalized })
            ?? channels.first(where: {
                let n = $0.name.lowercased()
                return n.hasPrefix("\(normalized) ") || n == "\(normalized) hd"
            }) {
            return .playChannel(exact)
        }

        // 4. Category keyword match
        for (cat, words) in categoryKeywords {
            if words.contains(where: { normalized == $0 || cleaned == $0 || lower == $0 }) {
                return .openCategory(cat)
            }
        }

        // 5. Partial matches
        let matches = channels.filter {
            $0.name.lowercased().contains(normalized) || $0.category.matchesSearch(normalized)
        }
        if matches.count == 1, let only = matches.first {
            return .playChannel(only)
        }

        let explicitPlayPattern = "(^|\\s)(play|open|चलाओ|लगाओ|खोलो|दिखाओ|chalao|lagao|kholo)(\\s|$)"
        if !matches.isEmpty, lower.range(of: explicitPlayPattern, options: [.regularExpression, .caseInsensitive]) != nil {
            let best = matches.first(where: { $0.name.lowercased().contains("hd") }) ?? matches[0]
            return .playChannel(best)
        }

        // 6. Fallback filter query
        return .filterQuery(normalized.isEmpty ? original : normalized)
    }

    private static func stripFillers(_ input: String) -> String {
        var result = input
        for word in fillerWords {
            let escaped = NSRegularExpression.escapedPattern(for: word)
            let pattern = "(^|\\s)\(escaped)(\\s|$)"
            result = result.replacingOccurrences(of: pattern, with: " ", options: [.regularExpression, .caseInsensitive])
        }
        return result
            .replacingOccurrences(of: "\\s{2,}", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
