import Foundation

/// What changes in the next hours, ready to be put into words by the interface.
public struct Outlook: Equatable, Sendable {
    public enum Wind: Equatable, Sendable {
        case increases(to: Double, at: Date)
        case decreases(to: Double, at: Date)
        case steady
    }

    public enum Rain: Equatable, Sendable {
        case now(until: Date?)
        case starts(at: Date)
        case none
    }

    public struct Turn: Equatable, Sendable {
        public var to: CompassPoint
        public var at: Date
    }

    public var wind: Wind?
    public var turn: Turn?
    public var rain: Rain?
    /// Hours of forecast behind the rain sentence.
    public var rainHours: Int

    static let windHours = 12
    static let rainWindow = 24
    static let windStep = 4.0
    static let turnAngle = 45.0
    static let minimumTurnSpeed = 5.0
    static let rainThreshold = 0.2

    public init(hours: [HourForecast]) {
        rainHours = 0
        let near = hours.prefix(Self.windHours + 1)

        if let now = near.first?.windSpeed, near.count > 1, near.allSatisfy({ $0.windSpeed != nil }) {
            let peak = near.max { $0.windSpeed! < $1.windSpeed! }!
            let low = near.min { $0.windSpeed! < $1.windSpeed! }!
            let rises = peak.windSpeed! - now >= Self.windStep
            let falls = now - low.windSpeed! >= Self.windStep
            // A rise matters more than a fall, so it wins when both happen.
            if rises {
                wind = .increases(to: peak.windSpeed!, at: peak.start)
            } else if falls {
                wind = .decreases(to: low.windSpeed!, at: low.start)
            } else {
                wind = .steady
            }
        }

        if let direction = near.first?.windDirection {
            let list = Array(near)
            func turned(_ hour: HourForecast) -> Bool {
                guard let d = hour.windDirection, let s = hour.windSpeed else { return false }
                return s >= Self.minimumTurnSpeed && Angle.difference(d, direction) >= Self.turnAngle
            }
            // Two hours in a row, so a single odd value does not become news.
            if let i = list.indices.dropFirst().first(where: { $0 + 1 < list.count && turned(list[$0]) && turned(list[$0 + 1]) }) {
                turn = Turn(to: CompassPoint(degrees: list[i].windDirection!), at: list[i].start)
            }
        }

        let wet = Array(hours.prefix(Self.rainWindow).prefix { $0.rain != nil })
        rainHours = wet.count
        if let first = wet.first {
            if first.rain! >= Self.rainThreshold {
                rain = .now(until: wet.first { $0.rain! < Self.rainThreshold }?.start)
            } else if let start = wet.first(where: { $0.rain! >= Self.rainThreshold }) {
                rain = .starts(at: start.start)
            } else {
                rain = Rain.none
            }
        }
    }
}
