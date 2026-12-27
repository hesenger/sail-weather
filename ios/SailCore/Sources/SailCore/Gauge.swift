import Foundation

/// Rain measured at a place, by a gauge or by weather radars.
public struct Gauge: Equatable, Sendable {
    public var coordinate: Coordinate
    /// Millimetres in the last hour.
    public var rain: Double
    public var measuredAt: Date

    public init(coordinate: Coordinate, rain: Double, measuredAt: Date) {
        self.coordinate = coordinate
        self.rain = rain
        self.measuredAt = measuredAt
    }
}

/// The published files of measured rain. Each one has a whole coast.
public enum RainSource: String, Sendable {
    case brazil = "rain.json"
    case usWest = "rain-us-west.json"
    case usCentral = "rain-us-central.json"
    case usEast = "rain-us-east.json"

    /// Nil where nothing is measured, so nothing is downloaded.
    public init?(for place: Coordinate) {
        if (-34...6).contains(place.latitude), (-54 ... -32).contains(place.longitude) {
            self = .brazil
        } else if (24...50).contains(place.latitude), (-126 ... -66).contains(place.longitude) {
            self = place.longitude < -107 ? .usWest : place.longitude < -82 ? .usCentral : .usEast
        } else {
            return nil
        }
    }

    public var isRadar: Bool { self != .brazil }
}

public enum MeasuredRain {
    /// Nautical miles. Showers are small, so a gauge farther away tells little about this place.
    static let reach = 5.0
    /// Gauges kept on the device, so that a boat that moves still has them.
    static let keptReach = 60.0
    static let validity: TimeInterval = 3600
    /// Less than one tick of the gauge is not rain.
    static let threshold = 0.2

    /// The closest gauge, when it measured rain in the last hour. The closest one decides alone: rain at a farther one
    /// is not rain here. A dry gauge says nothing, because it may rain between two of them, so the forecast stays.
    public static func near(_ place: Coordinate, in gauges: [Gauge], now: Date) -> Gauge? {
        guard let closest = gauges.min(by: { $0.coordinate.distance(to: place) < $1.coordinate.distance(to: place) }),
              closest.rain >= threshold, closest.coordinate.distance(to: place) <= reach,
              now.timeIntervalSince(closest.measuredAt) <= validity else { return nil }
        return closest
    }
}
