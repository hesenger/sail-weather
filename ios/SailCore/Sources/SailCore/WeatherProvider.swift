import Foundation

/// Hourly wind at one point. A missing value is nil, never zero.
/// Gust and rain describe the hour that ends at the given time, so the first time of a run has none.
public struct WindSeries: Equatable, Sendable {
    /// Knots.
    public var speed: [Double?]
    public var gust: [Double?]
    /// Where the wind comes from. Nil in a complete calm.
    public var direction: [Double?]
    /// Millimetres.
    public var rain: [Double?]
}

public struct WaveSeries: Equatable, Sendable {
    public var height: [Double?]
    public var direction: [Double?]
    public var period: [Double?]
}

/// What the server has: one model run, cut into tiles.
public struct PublishedRun: Equatable, Sendable {
    public var initializedAt: Date
    public var hours: Int
    public var tiles: Set<TileID>

    public var times: [Date] { (0..<hours).map { initializedAt.addingTimeInterval(Double($0) * 3600) } }
}

/// A tile of 2 x 2 degrees, named by its south-west corner.
public struct TileID: Hashable, Sendable {
    public static let degrees = 2
    /// Points per side, one every 0.1 degree.
    static let side = 20

    public let south: Int
    public let west: Int

    public init(south: Int, west: Int) {
        self.south = south
        self.west = west
    }

    /// The tile that holds a point given in tenths of a degree.
    init(latitudeTenths: Int, longitudeTenths: Int) {
        func corner(_ tenths: Int) -> Int { Int((Double(tenths) / Double(Self.side)).rounded(.down)) * Self.degrees }
        self.init(south: corner(latitudeTenths), west: corner(longitudeTenths))
    }

    /// For example `-24-046` or `+38+002`.
    public init?(name: String) {
        guard name.utf8.count == 7, let south = Int(name.prefix(3)), let west = Int(name.suffix(4)) else { return nil }
        self.init(south: south, west: west)
    }

    public var name: String {
        func pad(_ value: Int, _ width: Int) -> String {
            let digits = String(abs(value))
            return (value < 0 ? "-" : "+") + String(repeating: "0", count: max(0, width - digits.count)) + digits
        }
        return pad(south, 2) + pad(west, 3)
    }
}

/// The points of a tile, row by row from its south-west corner.
public struct ForecastTile: Equatable, Sendable {
    public var wind: [WindSeries]
    public var waves: [WaveSeries]
}

public enum NetworkPolicy: Sendable {
    /// Respects Low Data Mode.
    case automatic
    /// Asked for by the user, so it may use the network in Low Data Mode.
    case userInitiated
}

public protocol WeatherProvider: Sendable {
    func latestRun(policy: NetworkPolicy) async throws -> PublishedRun
    func tile(_ id: TileID, of run: PublishedRun, policy: NetworkPolicy) async throws -> ForecastTile
    /// Degrees Celsius at each point of a tile, hour by hour.
    func temperature(_ id: TileID, of run: PublishedRun, policy: NetworkPolicy) async throws -> [[Double?]]
    /// Rain measured now along a whole coast.
    func gauges(_ source: RainSource, policy: NetworkPolicy) async throws -> [Gauge]
}

public enum SyncFailure: String, Error, Equatable, Sendable, Codable {
    case offline, lowDataMode, timeout, rateLimited, server, invalidData, storage
    /// The published forecast does not include this place.
    case outsideCoverage
}
