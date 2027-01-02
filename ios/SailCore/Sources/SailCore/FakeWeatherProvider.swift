#if DEBUG
import Foundation

/// Deterministic weather for tests, simulator runs and screenshots. Never compiled into a release build.
public actor FakeWeatherProvider: WeatherProvider {
    public enum Scenario: String, Sendable, CaseIterable {
        case ok, offline, slow, dropMidway, invalid, stale
    }

    public private(set) var scenario: Scenario
    public private(set) var downloads = 0
    private let now: @Sendable () -> Date
    private var run: Date

    public init(_ scenario: Scenario, now: @escaping @Sendable () -> Date = { Date() }) {
        self.scenario = scenario
        self.now = now
        run = Date(epoch: now().addingTimeInterval(-7 * 3600).epoch / 3600 * 3600)
    }

    public func set(_ scenario: Scenario) { self.scenario = scenario }
    /// Empty unless a test asks for rain.
    private var measured: [Gauge] = []
    public func measure(_ gauges: [Gauge]) { measured = gauges }
    public func publishNewRun() { run += 6 * 3600 }

    public func latestRun(policy: NetworkPolicy) async throws -> PublishedRun {
        if scenario == .offline { throw SyncFailure.offline }
        if scenario == .slow { try await Task.sleep(for: .seconds(4)) }
        let tiles = stride(from: -30, to: 0, by: 2).flatMap { south in
            stride(from: -52, to: -34, by: 2).map { TileID(south: south, west: $0) }
        }
        return PublishedRun(initializedAt: scenario == .stale ? run.addingTimeInterval(-24 * 3600) : run, hours: 73, tiles: Set(tiles))
    }

    /// The server may not have the temperature.
    private var hasTemperature = true
    public func setTemperature(_ isPublished: Bool) { hasTemperature = isPublished }

    public func temperature(_ id: TileID, of run: PublishedRun, policy: NetworkPolicy) async throws -> [[Double?]] {
        guard hasTemperature else { throw SyncFailure.server }
        // Coolest before sunrise, warmest in the afternoon.
        let day = run.times.map { 25.5 + 3.5 * sin((Double(($0.epoch / 3600 + 21) % 24) - 9) / 12 * .pi) }
        return Array(repeating: day, count: TileID.side * TileID.side)
    }

    public func gauges(_ source: RainSource, policy: NetworkPolicy) async throws -> [Gauge] {
        if scenario == .offline { throw SyncFailure.offline }
        return measured
    }

    public func tile(_ id: TileID, of run: PublishedRun, policy: NetworkPolicy) async throws -> ForecastTile {
        if scenario == .slow { try await Task.sleep(for: .seconds(4)) }
        downloads += 1
        if scenario == .dropMidway, downloads.isMultiple(of: 2) { throw SyncFailure.offline }
        // Sea breeze: light at night, strongest mid-afternoon, stronger offshore.
        let hours = run.times.map { Double(($0.epoch / 3600 + 21) % 24) }
        var tile = ForecastTile(wind: [], waves: [])
        for i in 0..<TileID.side * TileID.side {
            let latitude = Double(id.south * 10 + i / TileID.side) / 10
            let offshore = max(0, -23.0 - latitude), atSea = latitude < -22.95
            let speed = hours.map { 7 + offshore * 6 + 8 * max(0, sin(($0 - 8) / 12 * .pi)) }
            func afterFirst(_ values: [Double]) -> [Double?] { [nil] + values.dropFirst().map(Optional.some) }
            func wave(_ value: Double) -> [Double?] { hours.map { _ in atSea ? value : nil } }
            tile.wind.append(WindSeries(speed: speed, gust: afterFirst(speed.map { $0 * 1.4 + 2 }),
                                        direction: hours.map { $0 >= 11 && $0 < 20 ? 130 : 50 },
                                        rain: afterFirst(hours.map { $0 >= 17 && $0 < 20 ? 1.6 : 0 })))
            tile.waves.append(WaveSeries(height: wave(0.4 + offshore * 1.5), direction: wave(150), period: wave(8)))
        }
        if scenario == .invalid { for i in tile.wind.indices { tile.wind[i].speed[10] = nil } }
        return tile
    }
}
#endif
