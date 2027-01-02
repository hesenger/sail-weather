import Foundation

/// A complete, validated forecast for the area around the boat. It is stored and replaced as a whole.
public struct AreaForecast: Equatable, Sendable {
    public var id: UUID
    public var grid: ForecastGrid
    /// When the weather model started this run.
    public var run: Date
    public var downloadedAt: Date
    public var times: [Date]
    /// One series per grid point, in grid order.
    public var wind: [WindSeries]
    public var waves: [WaveSeries]
    /// Degrees Celsius. Nil until it is downloaded: it comes in files of its own, and the rest does not wait for it.
    public var temperature: [[Double?]]?

    /// The tiles that hold the points of a grid.
    static func tiles(for grid: ForecastGrid) -> Set<TileID> {
        let last = grid.side - 1
        // Tiles are larger than the grid step, and a grid never spans three of them.
        return Set([(0, 0), (0, last), (last, 0), (last, last)].map {
            let (latitude, longitude) = grid.tenths(row: $0.0, column: $0.1)
            return TileID(latitudeTenths: latitude, longitudeTenths: longitude)
        })
    }

    /// Cuts the area out of its tiles. Points in tiles that are not published stay without data.
    /// Throws `invalidData` unless every published point has a complete and plausible forecast.
    public init(id: UUID = UUID(), grid: ForecastGrid, run: PublishedRun, tiles: [TileID: ForecastTile], downloadedAt: Date) throws {
        let times = run.times, hours = times.count
        guard hours >= 48, run.initializedAt <= downloadedAt, times[hours - 1] > downloadedAt else { throw SyncFailure.invalidData }
        let none = [Double?](repeating: nil, count: hours)
        var wind: [WindSeries] = [], waves: [WaveSeries] = []
        for row in 0..<grid.side {
            for column in 0..<grid.side {
                let (latitude, longitude) = grid.tenths(row: row, column: column)
                let id = TileID(latitudeTenths: latitude, longitudeTenths: longitude)
                guard let tile = tiles[id] else {
                    guard !run.tiles.contains(id) else { throw SyncFailure.invalidData }
                    wind.append(WindSeries(speed: none, gust: none, direction: none, rain: none))
                    waves.append(WaveSeries(height: none, direction: none, period: none))
                    continue
                }
                let i = (latitude - id.south * 10) * TileID.side + longitude - id.west * 10
                try Self.check(tile.wind[i], hours)
                try Self.check(tile.waves[i], hours)
                wind.append(tile.wind[i])
                waves.append(tile.waves[i])
            }
        }
        self.init(stored: id, grid: grid, run: run.initializedAt, downloadedAt: downloadedAt, times: times, wind: wind, waves: waves)
    }

    /// The temperature at each point of the grid, cut out of its tiles with the same rules.
    static func temperature(grid: ForecastGrid, run: PublishedRun, tiles: [TileID: [[Double?]]]) throws -> [[Double?]] {
        try (0..<grid.side * grid.side).map {
            let (latitude, longitude) = grid.tenths(row: $0 / grid.side, column: $0 % grid.side)
            let id = TileID(latitudeTenths: latitude, longitudeTenths: longitude)
            guard let tile = tiles[id] else {
                guard !run.tiles.contains(id) else { throw SyncFailure.invalidData }
                return [Double?](repeating: nil, count: run.hours)
            }
            let values = tile[(latitude - id.south * 10) * TileID.side + longitude - id.west * 10]
            try check(values, run.hours, in: -60...60, required: true)
            return values
        }
    }

    private static func check(_ wind: WindSeries, _ hours: Int) throws {
        try check(wind.speed, hours, in: 0...200, required: true)
        try check(wind.gust, hours, in: 0...250, required: true, exceptFirst: true)
        try check(wind.rain, hours, in: 0...500, required: true, exceptFirst: true)
        try check(wind.direction, hours, in: 0...360, required: false)
        guard zip(wind.speed, wind.direction).allSatisfy({ $1 != nil || $0 == 0 }) else { throw SyncFailure.invalidData }
    }

    /// Points on land have no waves, so wave values may be missing.
    private static func check(_ waves: WaveSeries, _ hours: Int) throws {
        try check(waves.height, hours, in: 0...40, required: false)
        try check(waves.direction, hours, in: 0...360, required: false)
        try check(waves.period, hours, in: 0...60, required: false)
    }

    private static func check(_ values: [Double?], _ hours: Int, in range: ClosedRange<Double>, required: Bool,
                              exceptFirst: Bool = false) throws {
        guard values.count == hours,
              values.enumerated().allSatisfy({ i, value in value.map(range.contains) ?? (!required || exceptFirst && i == 0) })
        else { throw SyncFailure.invalidData }
    }

    /// Rebuilds a forecast that was validated before it was stored.
    init(stored id: UUID, grid: ForecastGrid, run: Date, downloadedAt: Date, times: [Date], wind: [WindSeries], waves: [WaveSeries],
         temperature: [[Double?]]? = nil) {
        self.id = id
        self.grid = grid
        self.run = run
        self.downloadedAt = downloadedAt
        self.times = times
        self.wind = wind
        self.waves = waves
        self.temperature = temperature
    }
}

/// One hour on screen. `start` 14:00 means the hour from 14:00 to 15:00.
public struct HourForecast: Equatable, Sendable, Identifiable {
    public var start: Date
    public var windSpeed: Double?
    public var windGust: Double?
    public var windDirection: Double?
    public var rain: Double?
    public var waveHeight: Double?
    public var waveDirection: Double?
    public var wavePeriod: Double?
    /// Degrees Celsius.
    public var temperature: Double?
    public var id: Date { start }
}

extension AreaForecast {
    /// Hours from the one that contains `now` onwards. Empty outside the area or after the forecast ends.
    public func hours(at coordinate: Coordinate, from now: Date) -> [HourForecast] {
        guard let neighbors = grid.neighbors(of: coordinate), let first = times.first else { return [] }
        let start = max(0, Int((now.timeIntervalSince(first) / 3600).rounded(.down)))
        guard start < times.count else { return [] }

        // Waves: blend only when all four corners are at sea, otherwise use the nearest corner that is.
        let seaCorners = neighbors.filter { waves[$0.index].height.contains { $0 != nil } }
        let waveCorners = seaCorners.count == neighbors.count
            ? neighbors
            : seaCorners.max { $0.weight < $1.weight }.map { [ForecastGrid.Neighbor(index: $0.index, weight: 1)] } ?? []

        return (start..<times.count).map { i in
            // Gust and rain at time t describe the period ending at t, so this hour's values are at i + 1.
            let end = i + 1
            return HourForecast(
                start: times[i],
                windSpeed: blend(neighbors) { wind[$0].speed[i] },
                windGust: end < times.count ? blend(neighbors) { wind[$0].gust[end] } : nil,
                windDirection: blendDirection(neighbors, { wind[$0].direction[i] }, { wind[$0].speed[i] }),
                rain: end < times.count ? blend(neighbors) { wind[$0].rain[end] } : nil,
                waveHeight: blend(waveCorners) { waves[$0].height[i] },
                waveDirection: blendDirection(waveCorners, { waves[$0].direction[i] }, { waves[$0].height[i] }),
                wavePeriod: blend(waveCorners) { waves[$0].period[i] },
                temperature: temperature.flatMap { series in blend(neighbors) { series[$0][i] } })
        }
    }

    private func blend(_ corners: [ForecastGrid.Neighbor], _ value: (Int) -> Double?) -> Double? {
        guard !corners.isEmpty else { return nil }
        var sum = 0.0
        for corner in corners where corner.weight > 0 {
            guard let v = value(corner.index) else { return nil }
            sum += v * corner.weight
        }
        return sum
    }

    private func blendDirection(_ corners: [ForecastGrid.Neighbor], _ direction: (Int) -> Double?,
                                _ strength: (Int) -> Double?) -> Double? {
        guard !corners.isEmpty else { return nil }
        var values: [(direction: Double, weight: Double)] = []
        for corner in corners where corner.weight > 0 {
            guard let s = strength(corner.index) else { return nil }
            if s == 0 { continue } // A calm has no direction.
            guard let d = direction(corner.index) else { return nil }
            values.append((d, corner.weight * max(s, 0.01)))
        }
        return Angle.mean(values)
    }
}
