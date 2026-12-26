import Foundation
import os
@testable import SailCore

let ilhaGrande = Coordinate(latitude: -23.1, longitude: -44.25)

func date(_ text: String) -> Date { try! Date(text, strategy: .iso8601) }

func fixture(_ name: String) throws -> Data {
    try Data(contentsOf: Bundle.module.resourceURL!.appending(path: "Fixtures/\(name)"))
}

/// A clock the test moves by hand.
final class TestClock: Sendable {
    private let value: OSAllocatedUnfairLock<Date>
    init(_ start: Date) { value = OSAllocatedUnfairLock(initialState: start) }
    var now: Date { value.withLock { $0 } }
    func advance(hours: Double) { value.withLock { $0 += hours * 3600 } }
}

func makeForecast(center: Coordinate = ilhaGrande, now: Date) async throws -> AreaForecast {
    let provider = FakeWeatherProvider(.ok, now: { now })
    let grid = ForecastGrid(center: center), run = try await provider.latestRun(policy: .automatic)
    var tiles: [TileID: ForecastTile] = [:]
    for id in AreaForecast.tiles(for: grid) { tiles[id] = try await provider.tile(id, of: run, policy: .automatic) }
    return try AreaForecast(grid: grid, run: run, tiles: tiles, downloadedAt: now)
}
