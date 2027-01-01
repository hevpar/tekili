import Foundation

public enum TekiliLanguage {
    public static let preference = "tekiliLanguageChoice"
    public static let system = "system"
    public static let languages = [
        ("ku", "Kurdî (Kurmancî)"), ("ckb", "کوردی (سۆرانی)"),
        ("de", "Deutsch"), ("en", "English"), ("el", "Ελληνικά"),
        ("fr", "Français"), ("it", "Italiano"), ("nl", "Nederlands"),
        ("ca", "Català"), ("sv", "Svenska")
    ]

    public static func resolve(_ choice: String, preferred: [String] = Locale.preferredLanguages) -> String {
        let code = choice == system
            ? preferred.first.map { Locale(identifier: $0).languageCode ?? "ku" } ?? "ku"
            : choice
        return languages.contains { $0.0 == code } ? code : "ku"
    }

    public static var current: String {
        resolve(groupDefaults.string(forKey: preference) ?? "ku")
    }

    public static func string(_ key: String) -> String {
        guard let url = Bundle.main.url(forResource: current, withExtension: "lproj"),
              let bundle = Bundle(url: url) else { return key }
        return bundle.localizedString(forKey: key, value: key, table: nil)
    }
}

// Keep Xcode's string extraction at existing Foundation-style call sites.
func NSLocalizedString(_ key: String, comment: String) -> String {
    TekiliLanguage.string(key)
}
