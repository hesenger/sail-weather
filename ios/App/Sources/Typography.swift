import SwiftUI
import UIKit

/// The Archivo typeface. Sizes follow the text size chosen in the system.
struct Archivo: ViewModifier {
    @ScaledMetric private var size: CGFloat
    private let weight: CGFloat
    private let width: CGFloat
    private let maximum: CGFloat

    init(size: CGFloat, weight: CGFloat = 600, width: CGFloat = 100, maximum: CGFloat = .infinity, relativeTo style: Font.TextStyle = .body) {
        _size = ScaledMetric(wrappedValue: size, relativeTo: style)
        self.weight = weight
        self.width = width
        self.maximum = maximum
    }

    func body(content: Content) -> some View {
        content.font(ArchivoFont.font(size: min(size, maximum), weight: weight, width: width))
    }
}

extension View {
    /// Wind and gust now. Capped: it is already readable from afar.
    func heroNumber() -> some View { modifier(Archivo(size: 102, weight: 800, width: 72, maximum: 113, relativeTo: .largeTitle)) }
    func cellNumber() -> some View { modifier(Archivo(size: 32, weight: 800, width: 78, relativeTo: .title)) }
    func label() -> some View { modifier(Archivo(size: 17)) }
    func sentence() -> some View { modifier(Archivo(size: 17)) }
    func value() -> some View { modifier(Archivo(size: 28, weight: 800, width: 88, relativeTo: .title)) }
}

@MainActor
private enum ArchivoFont {
    private struct Key: Hashable { let size, weight, width: CGFloat }
    private static var cache: [Key: Font] = [:]

    static func font(size: CGFloat, weight: CGFloat, width: CGFloat) -> Font {
        let key = Key(size: size, weight: weight, width: width)
        if let font = cache[key] { return font }
        let weightAxis = 0x7767_6874, widthAxis = 0x7764_7468 // "wght" and "wdth"
        let descriptor = UIFontDescriptor(fontAttributes: [
            .family: "Archivo",
            UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String): [weightAxis: weight, widthAxis: width],
            .featureSettings: [[UIFontDescriptor.FeatureKey.type: kNumberSpacingType,
                                UIFontDescriptor.FeatureKey.selector: kMonospacedNumbersSelector]],
        ])
        let font = Font(UIFont(descriptor: descriptor, size: size))
        cache[key] = font
        return font
    }
}

/// Icons from the asset catalog, colored like the text around them.
struct Icon: View {
    let name: String
    @ScaledMetric private var size: CGFloat

    init(_ name: String, size: CGFloat = 20) {
        self.name = name
        _size = ScaledMetric(wrappedValue: size)
    }

    var body: some View {
        Image(name).resizable().scaledToFit().frame(width: size, height: size).accessibilityHidden(true)
    }
}
