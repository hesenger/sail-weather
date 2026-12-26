import Observation
import SwiftUI

/// The language of the interface: the one of the device, or one chosen in the app. Changes at once, without a restart.
@MainActor @Observable
final class Language {
    enum Choice: String, CaseIterable {
        case automatic, portuguese = "pt-BR", english = "en", spanish = "es"

        /// Each language is named in itself, so it can be found from any other.
        var ownName: String? {
            switch self {
            case .automatic: nil
            case .portuguese: "Português"
            case .english: "English"
            case .spanish: "Español"
            }
        }
    }

    static let shared = Language()
    private static let key = "language"

    var choice: Choice {
        didSet { UserDefaults.standard.set(choice.rawValue, forKey: Self.key) }
    }

    private init() {
        choice = UserDefaults.standard.string(forKey: Self.key).flatMap(Choice.init) ?? .automatic
    }

    /// `en`, `es` or `pt`, for the names on the map and the pages of the site.
    var mapLanguage: String {
        let code = choice == .automatic ? Bundle.main.preferredLocalizations.first ?? "en" : choice.rawValue
        return String(code.prefix(2))
    }

    /// The policy in the language on screen. English has no prefix.
    var privacyPolicy: URL {
        URL(string: "https://simplestcode.io\(mapLanguage == "en" ? "" : "/" + mapLanguage)/sail-weather/privacy/")!
    }

    /// Words follow the choice. The clock (12 or 24 hours) follows the device.
    var locale: Locale {
        guard choice != .automatic else { return .autoupdatingCurrent }
        var components = Locale.Components(identifier: choice.rawValue)
        components.region = Locale.autoupdatingCurrent.region
        components.hourCycle = Locale.autoupdatingCurrent.hourCycle
        return Locale(components: components)
    }
}

/// Text in the language of the interface. Views that call this are redrawn when the language changes.
@MainActor
func tr(_ text: LocalizedStringResource) -> String {
    var text = text
    text.locale = Language.shared.locale
    return String(localized: text)
}
