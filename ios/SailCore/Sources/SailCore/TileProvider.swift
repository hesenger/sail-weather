import Foundation

/// Reads the forecast tiles published by https://github.com/hesenger/sail-weather-data
public struct TileProvider: WeatherProvider {
    static let base = URL(string: "https://sailweather-data.simplestcode.io/v1/")!

    private let session: URLSession

    public init() {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 20
        configuration.timeoutIntervalForResource = 60
        configuration.waitsForConnectivity = false
        configuration.urlCache = nil
        session = URLSession(configuration: configuration)
    }

    public func latestRun(policy: NetworkPolicy) async throws -> PublishedRun {
        try TileParser.run(from: await load("index.json", policy))
    }

    public func tile(_ id: TileID, of run: PublishedRun, policy: NetworkPolicy) async throws -> ForecastTile {
        try TileParser.tile(from: await load(Self.path(id, run), policy), id: id, run: run)
    }

    public func temperature(_ id: TileID, of run: PublishedRun, policy: NetworkPolicy) async throws -> [[Double?]] {
        try TileParser.temperature(from: await load(Self.path(id, run, suffix: "-air"), policy), id: id, run: run)
    }

    public func gauges(_ source: RainSource, policy: NetworkPolicy) async throws -> [Gauge] {
        try TileParser.gauges(from: await load(source.rawValue, policy))
    }

    static func path(_ id: TileID, _ run: PublishedRun, suffix: String = "") -> String {
        let style = Date.VerbatimFormatStyle(
            format: "\(year: .padded(4))\(month: .twoDigits)\(day: .twoDigits)T\(hour: .twoDigits(clock: .twentyFourHour, hourCycle: .zeroBased))\(minute: .twoDigits)Z",
            locale: Locale(identifier: "en_US_POSIX"), timeZone: .gmt, calendar: Calendar(identifier: .gregorian))
        return "runs/\(run.initializedAt.formatted(style))/\(id.name)\(suffix).bin"
    }

    private func load(_ path: String, _ policy: NetworkPolicy) async throws -> Data {
        // A plus sign in a path is literal, so the names need no escaping.
        var request = URLRequest(url: URL(string: path, relativeTo: Self.base)!)
        request.allowsConstrainedNetworkAccess = policy == .userInitiated
        let data: Data, response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch let error as URLError {
            throw Self.failure(for: error)
        }
        switch (response as? HTTPURLResponse)?.statusCode ?? 0 {
        case 200: return data
        case 429: throw SyncFailure.rateLimited
        default: throw SyncFailure.server
        }
    }

    static func failure(for error: URLError) -> any Error {
        if error.networkUnavailableReason == .constrained { return SyncFailure.lowDataMode }
        switch error.code {
        case .cancelled: return CancellationError()
        case .timedOut: return SyncFailure.timeout
        case .notConnectedToInternet, .networkConnectionLost, .cannotFindHost, .cannotConnectToHost,
             .dnsLookupFailed, .dataNotAllowed, .internationalRoamingOff:
            return SyncFailure.offline
        default: return SyncFailure.server
        }
    }
}

enum TileParser {
    private struct Index: Decodable {
        let run: Date
        let hours: Int
        let tiles: [String]
    }

    static func run(from data: Data) throws -> PublishedRun {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        guard let index = try? decoder.decode(Index.self, from: data), (48...240).contains(index.hours)
        else { throw SyncFailure.invalidData }
        let tiles = index.tiles.compactMap(TileID.init(name:))
        guard !tiles.isEmpty, tiles.count == index.tiles.count else { throw SyncFailure.invalidData }
        return PublishedRun(initializedAt: index.run, hours: index.hours, tiles: Set(tiles))
    }

    private struct RainFile: Decodable {
        let gauges: [[Double]]
    }

    /// Each gauge is `[latitude, longitude, millimetres in the last hour, Unix time]`.
    static func gauges(from data: Data) throws -> [Gauge] {
        guard let file = try? JSONDecoder().decode(RainFile.self, from: data),
              file.gauges.allSatisfy({ $0.count == 4 && (0...500).contains($0[2]) }) else { throw SyncFailure.invalidData }
        return file.gauges.map {
            Gauge(coordinate: Coordinate(latitude: $0[0], longitude: $0[1]), rain: $0[2], measuredAt: Date(timeIntervalSince1970: $0[3]))
        }
    }

    private static let headerSize = 24
    private static let missing = Int16.min

    /// The layout is written by `encode` in the main.go of sail-weather-data: a header, then for each variable the
    /// low bytes and the high bytes of the change since the previous hour.
    /// Gives one variable at a time, point by point, divided by its scale.
    private static func decode(_ file: Data, id: TileID, run: PublishedRun, variables: Int) throws -> (Int, Double) -> [[Double?]] {
        let bytes = [UInt8](try unzip(file))
        let points = TileID.side * TileID.side, hours = run.hours, count = points * hours
        func integer(_ offset: Int, _ size: Int) -> UInt64 {
            (0..<size).reduce(0) { $0 | UInt64(bytes[offset + $1]) << (8 * UInt64($1)) }
        }
        guard bytes.count == headerSize + variables * 2 * count, Array(bytes[0..<4]) == Array("SWD1".utf8),
              Int64(bitPattern: integer(4, 8)) == run.initializedAt.epoch,
              Int16(truncatingIfNeeded: integer(12, 2)) == Int16(id.south), Int16(truncatingIfNeeded: integer(14, 2)) == Int16(id.west),
              integer(16, 2) == TileID.side, integer(18, 2) == hours, integer(20, 2) == variables
        else { throw SyncFailure.invalidData }

        return { variable, scale in
            let low = headerSize + variable * 2 * count, high = low + count
            return (0..<points).map { point in
                var value: Int16 = 0
                return (0..<hours).map { hour in
                    let i = hour * points + point
                    value &+= Int16(bitPattern: UInt16(bytes[low + i]) | UInt16(bytes[high + i]) << 8)
                    return value == missing ? nil : Double(value) / scale
                }
            }
        }
    }

    static func temperature(from file: Data, id: TileID, run: PublishedRun) throws -> [[Double?]] {
        try decode(file, id: id, run: run, variables: 1)(0, 10)
    }

    static func tile(from file: Data, id: TileID, run: PublishedRun) throws -> ForecastTile {
        let values = try decode(file, id: id, run: run, variables: 7), points = TileID.side * TileID.side
        let knots = 3600.0 / 1852
        let u = values(0, 10), v = values(1, 10), gust = values(2, 10 / knots), rain = values(3, 10)
        let height = values(4, 50), waveDirection = values(5, 1), period = values(6, 10)
        return ForecastTile(
            wind: (0..<points).map { p in
                var series = WindSeries(speed: [], gust: gust[p], direction: [], rain: rain[p])
                for (u, v) in zip(u[p], v[p]) {
                    guard let u, let v else {
                        series.speed.append(nil)
                        series.direction.append(nil)
                        continue
                    }
                    series.speed.append(hypot(u, v) * knots)
                    series.direction.append(u == 0 && v == 0 ? nil : (atan2(-u, -v) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360))
                }
                return series
            },
            waves: (0..<points).map { WaveSeries(height: height[$0], direction: waveDirection[$0], period: period[$0]) })
    }

    /// Plain gzip: a 10 byte header without optional fields, the compressed data, a checksum and the original size.
    private static func unzip(_ file: Data) throws -> Data {
        let file = Data(file)
        guard file.count > 18, file.prefix(4) == Data([0x1F, 0x8B, 8, 0]) else { throw SyncFailure.invalidData }
        let size = file.suffix(4).enumerated().reduce(0) { $0 | Int($1.element) << (8 * $1.offset) }
        guard let data = try? (file.dropFirst(10).dropLast(8) as NSData).decompressed(using: .zlib) as Data, data.count == size
        else { throw SyncFailure.invalidData }
        return data
    }
}
