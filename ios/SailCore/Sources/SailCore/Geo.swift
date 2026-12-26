import Foundation

public struct Coordinate: Hashable, Sendable, Codable {
    public var latitude: Double
    public var longitude: Double

    public init(latitude: Double, longitude: Double) {
        self.latitude = latitude
        self.longitude = longitude
    }

    /// Great-circle distance in nautical miles.
    public func distance(to other: Coordinate) -> Double {
        let lat1 = latitude * .pi / 180, lat2 = other.latitude * .pi / 180
        let dLat = lat2 - lat1
        let dLon = (other.longitude - longitude) * .pi / 180
        let a = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * 3440.065 * asin(min(1, sqrt(a)))
    }

    /// Degrees and decimal minutes, for example `23° 06.000' S  044° 15.000' W`.
    public var degreesAndMinutes: String {
        Self.format(latitude, digits: 2, positive: "N", negative: "S") + "  "
            + Self.format(longitude, digits: 3, positive: "E", negative: "W")
    }

    private static func format(_ value: Double, digits: Int, positive: String, negative: String) -> String {
        // Work in thousandths of a minute so rounding never shows 60.000'.
        let total = Int((abs(value) * 60_000).rounded())
        func pad(_ number: Int, _ width: Int) -> String {
            let text = String(number)
            return String(repeating: "0", count: max(0, width - text.count)) + text
        }
        let minutes = pad(total % 60_000 / 1000, 2) + "." + pad(total % 1000, 3)
        return "\(pad(total / 60_000, digits))° \(minutes)' \(value < 0 ? negative : positive)"
    }
}

public enum Angle {
    /// Smallest difference between two directions, 0...180.
    public static func difference(_ a: Double, _ b: Double) -> Double {
        let d = abs(a - b).truncatingRemainder(dividingBy: 360)
        return d > 180 ? 360 - d : d
    }

    /// Weighted mean of directions in degrees. Nil when they cancel out.
    public static func mean(_ values: [(direction: Double, weight: Double)]) -> Double? {
        var x = 0.0, y = 0.0
        for (direction, weight) in values {
            x += cos(direction * .pi / 180) * weight
            y += sin(direction * .pi / 180) * weight
        }
        guard hypot(x, y) > 1e-6 else { return nil }
        let degrees = atan2(y, x) * 180 / .pi
        return degrees < 0 ? degrees + 360 : degrees
    }
}

/// Eight-point compass, named by where the wind or wave comes from.
public enum CompassPoint: Int, CaseIterable, Sendable {
    case north, northeast, east, southeast, south, southwest, west, northwest

    public init(degrees: Double) {
        let normalized = (degrees.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360)
        self = Self(rawValue: Int((normalized / 45).rounded()) % 8)!
    }
}
