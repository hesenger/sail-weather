import Foundation
import SailCore
import SwiftUI

/// Numbers and times as shown on screen, in the language of the interface and the time zone of the device.
/// Missing values become a dash.
@MainActor
enum Format {
    static let missing = "–"

    static var locale: Locale { Language.shared.locale }

    static var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .autoupdatingCurrent
        calendar.locale = locale
        return calendar
    }

    /// `14h`, or `2 PM` where the clock has 12 hours.
    static func hour(_ date: Date) -> String {
        switch locale.hourCycle {
        case .oneToTwelve, .zeroToEleven: date.formatted(style.hour(.defaultDigits(amPM: .abbreviated)))
        default: "\(calendar.component(.hour, from: date))h"
        }
    }

    static func dateTime(_ date: Date, now: Date) -> String {
        let time = date.formatted(style.hour(.defaultDigits(amPM: .abbreviated)).minute(.twoDigits))
        if calendar.isDate(date, inSameDayAs: now) { return tr("time.today \(time)") }
        return date.formatted(style.day().month(.abbreviated).hour(.defaultDigits(amPM: .abbreviated)).minute(.twoDigits))
    }

    static func weekday(_ date: Date) -> String { date.formatted(style.weekday(.abbreviated)) }

    private static var style: Date.FormatStyle { Date.FormatStyle(locale: locale, calendar: calendar, timeZone: .autoupdatingCurrent) }

    static func knots(_ value: Double?) -> String { value.map { String(Int($0.rounded())) } ?? missing }

    static func decimal(_ value: Double?) -> String {
        value.map { $0.formatted(.number.precision(.fractionLength(1)).locale(locale)) } ?? missing
    }

    static func seconds(_ value: Double?) -> String { value.map { String(Int($0.rounded())) } ?? missing }

    static func temperature(_ celsius: Double?, _ unit: TemperatureUnit) -> String {
        celsius.map { String(Int(unit.value($0).rounded())) } ?? missing
    }

    /// Nautical miles, with a decimal only where it matters.
    static func miles(_ value: Double) -> String { value < 9.95 ? decimal(value) : value.formatted(.number.precision(.fractionLength(0)).locale(locale)) }

    /// Short age: `agora`, `12 min`, `3 h`, `2 d`.
    static func age(_ date: Date, now: Date) -> String {
        let minutes = max(0, Int(now.timeIntervalSince(date) / 60))
        if minutes < 1 { return tr("age.now") }
        if minutes < 60 { return tr("age.minutes \(minutes)") }
        if minutes < 48 * 60 { return tr("age.hours \(minutes / 60)") }
        return tr("age.days \(minutes / 1440)")
    }
}

/// Chosen in the app, because reading in the sun or at night should not depend on the system setting.
enum Appearance: String, CaseIterable {
    case automatic, light, dark

    static let key = "appearance"

    var colorScheme: ColorScheme? {
        switch self {
        case .automatic: nil
        case .light: .light
        case .dark: .dark
        }
    }

    var name: LocalizedStringKey {
        switch self {
        case .automatic: "appearance.automatic"
        case .light: "appearance.light"
        case .dark: "appearance.dark"
        }
    }
}

enum TemperatureUnit: String, CaseIterable {
    case celsius, fahrenheit

    static let key = "temperatureUnit"

    /// The one the device uses, until another is chosen in the app.
    static var ofDevice: Self { UnitTemperature(forLocale: .autoupdatingCurrent) == .fahrenheit ? .fahrenheit : .celsius }

    var symbol: String { self == .celsius ? "°C" : "°F" }

    func value(_ celsius: Double) -> Double { self == .celsius ? celsius : celsius * 9 / 5 + 32 }
}

@MainActor
extension CompassPoint {
    /// One or two letters, for example `NE`.
    var shortName: String {
        switch self {
        case .north: tr("compass.short.north")
        case .northeast: tr("compass.short.northeast")
        case .east: tr("compass.short.east")
        case .southeast: tr("compass.short.southeast")
        case .south: tr("compass.short.south")
        case .southwest: tr("compass.short.southwest")
        case .west: tr("compass.short.west")
        case .northwest: tr("compass.short.northwest")
        }
    }

    var name: String {
        switch self {
        case .north: tr("compass.north")
        case .northeast: tr("compass.northeast")
        case .east: tr("compass.east")
        case .southeast: tr("compass.southeast")
        case .south: tr("compass.south")
        case .southwest: tr("compass.southwest")
        case .west: tr("compass.west")
        case .northwest: tr("compass.northwest")
        }
    }
}
