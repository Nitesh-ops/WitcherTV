import Foundation

enum L10n {
    static let langEnglish = "en"
    static let langHindi = "hi"

    private static var bundleCache: [String: Bundle] = [:]

    static func string(_ key: String, lang: String) -> String {
        let code = (lang == langHindi) ? langHindi : langEnglish
        let bundle = bundleFor(code: code)
        return NSLocalizedString(key, tableName: nil, bundle: bundle, value: key, comment: "")
    }

    static func format(_ key: String, lang: String, _ args: CVarArg...) -> String {
        let template = string(key, lang: lang)
        return String(format: template, locale: Locale(identifier: lang == langHindi ? "hi_IN" : "en_IN"), arguments: args)
    }

    private static func bundleFor(code: String) -> Bundle {
        if let cached = bundleCache[code] {
            return cached
        }
        if let path = Bundle.main.path(forResource: code, ofType: "lproj"),
           let bundle = Bundle(path: path) {
            bundleCache[code] = bundle
            return bundle
        }
        return Bundle.main
    }
}
