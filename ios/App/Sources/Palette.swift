import SwiftUI
import UIKit

/// Two sets of colors: strong contrast on white for direct sun, soft text on black for the night.
/// tools/check_contrast.py verifies the contrast of these values.
enum Palette {
    static let panel = color(light: 0xFFFFFF, dark: 0x000000)
    static let tile = color(light: 0xEAEFF3, dark: 0x1B2025)
    static let text = color(light: 0x000000, dark: 0xECEAE2)
    static let label = color(light: 0x33373A, dark: 0xB9BDB8)
    static let line = color(light: 0x7A8288, dark: 0x4A5157)
    static let action = color(light: 0x0033A0, dark: 0x82BBFF)
    static let good = color(light: 0x08551F, dark: 0x62D184)
    static let warning = color(light: 0x7A3300, dark: 0xFFB459)
    static let error = color(light: 0x960018, dark: 0xFF8A80)

    /// Background and number color of a wind or gust value, from its own strength.
    static func wind(_ knots: Double?) -> (fill: Color, text: Color) {
        switch WindLevel(knots: knots) {
        case .light: (windLight, .white)
        case .moderate: (windModerate, .black)
        case .strong: (windStrong, .white)
        case nil: (tile, text)
        }
    }

    /// Background and number color of the rain in an hour. Nil when there is no rain to point out.
    static func rain(_ millimeters: Double?) -> (fill: Color, text: Color)? {
        switch RainLevel(millimeters: millimeters) {
        case .light: (rainLight, color(light: 0x000000, dark: 0xFFFFFF))
        case .moderate: (rainModerate, .black)
        case .heavy: (rainHeavy, .white)
        case nil: nil
        }
    }

    private static let windLight = color(light: 0x0033A0, dark: 0x1B46B0)
    private static let windModerate = color(light: 0xFFC800, dark: 0xD1A000)
    private static let windStrong = color(light: 0xC8102E, dark: 0xB3142B)
    private static let rainLight = color(light: 0xC4F0F7, dark: 0x17606E)
    private static let rainModerate = color(light: 0x6FD3E8, dark: 0x2BA8C0)
    private static let rainHeavy = color(light: 0x6A1FA0, dark: 0x7E3DB8)

    private static func color(light: UInt32, dark: UInt32) -> Color {
        Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? rgb(dark) : rgb(light) })
    }

    private static func rgb(_ hex: UInt32) -> UIColor {
        UIColor(red: CGFloat(hex >> 16 & 0xFF) / 255, green: CGFloat(hex >> 8 & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
    }
}

enum WindLevel {
    case light, moderate, strong

    /// Uses the rounded value, so the color always matches the number on screen.
    init?(knots: Double?) {
        guard let knots else { return nil }
        switch knots.rounded() {
        case ..<11: self = .light
        case ..<17: self = .moderate
        default: self = .strong
        }
    }
}

/// Millimetres in an hour, with the usual limits of the weather services.
enum RainLevel {
    case light, moderate, heavy

    /// Uses the rounded value, so the color always matches the number on screen.
    init?(millimeters: Double?) {
        guard let millimeters else { return nil }
        switch (millimeters * 10).rounded() {
        case ..<2: return nil
        case ..<25: self = .light
        case ..<100: self = .moderate
        default: self = .heavy
        }
    }
}
