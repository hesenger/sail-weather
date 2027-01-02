import Foundation
import Testing
@testable import SailCore

/// The fixtures are a real index and a real tile (-24-046, Angra dos Reis) of the run of 2026-12-25 18:00 UTC.
/// The expected values were read from the same file by a separate Python decoder.
struct ProviderTests {
    let angra = TileID(south: -24, west: -46)

    private func run() throws -> PublishedRun { try TileParser.run(from: fixture("index.json")) }

    @Test func readsTheIndex() throws {
        let run = try run()
        #expect(run.initializedAt == date("2026-12-25T18:00:00Z"))
        #expect(run.hours == 73)
        #expect(run.tiles.count == 417)
        #expect(run.tiles.contains(angra))
        #expect(run.times.last == date("2026-12-28T18:00:00Z"))
    }

    @Test func readsARealTile() throws {
        let tile = try TileParser.tile(from: fixture("tile.bin"), id: angra, run: run())
        #expect(tile.wind.count == 400)
        let i = 19 * 20 + 1 // 22.1 S, 45.9 W
        let wind = tile.wind[i]
        #expect(abs(wind.speed[0]! - 4.6368) < 0.001)
        #expect(abs(wind.direction[0]! - 33.0239) < 0.001)
        #expect(wind.gust[0] == nil && wind.rain[0] == nil)
        #expect(abs(wind.gust[1]! - 5.4 * 3600 / 1852) < 0.001)
        #expect(wind.rain[1] == 0.2)
        #expect(abs(wind.direction[30]! - 315) < 0.001)
        #expect(tile.waves[i].height.allSatisfy { $0 == nil })
        // The south-west corner is open sea.
        #expect(tile.waves[0].height.allSatisfy { $0 != nil })
    }

    /// The same tile in the run of 2027-01-02 06:00 UTC.
    @Test func readsARealTemperature() throws {
        let run = PublishedRun(initializedAt: date("2027-01-02T06:00:00Z"), hours: 73, tiles: [angra])
        let values = try TileParser.temperature(from: fixture("air.bin"), id: angra, run: run)
        #expect(values.count == 400)
        let point = values[19 * 20 + 1] // 22.1 S, 45.9 W
        #expect(point[0] == 20 && point[9] == 28 && point[72] == 18.5)
        // Each file is only read as what it is.
        #expect(throws: SyncFailure.invalidData) { try TileParser.tile(from: fixture("air.bin"), id: angra, run: run) }
        #expect(throws: SyncFailure.invalidData) { try TileParser.temperature(from: fixture("tile.bin"), id: angra, run: self.run()) }
    }

    @Test func refusesAnythingElse() throws {
        let run = try run(), file = try fixture("tile.bin")
        #expect(throws: SyncFailure.invalidData) { try TileParser.tile(from: file.prefix(2000), id: angra, run: run) }
        #expect(throws: SyncFailure.invalidData) { try TileParser.tile(from: Data("<html>".utf8), id: angra, run: run) }
        #expect(throws: SyncFailure.invalidData) { try TileParser.tile(from: file, id: TileID(south: -26, west: -46), run: run) }
        var other = run
        other.initializedAt += 6 * 3600
        #expect(throws: SyncFailure.invalidData) { try TileParser.tile(from: file, id: angra, run: other) }
        #expect(throws: SyncFailure.invalidData) { try TileParser.run(from: Data("<html>".utf8)) }
    }

    @Test(arguments: [("-24-046", -24, -46), ("+38+002", 38, 2), ("+00-050", 0, -50), ("+24-126", 24, -126)])
    func tileNames(name: String, south: Int, west: Int) {
        #expect(TileID(name: name) == TileID(south: south, west: west))
        #expect(TileID(south: south, west: west).name == name)
    }

    @Test func pointsFallInTheRightTile() {
        #expect(TileID(latitudeTenths: -231, longitudeTenths: -443) == angra)
        #expect(TileID(latitudeTenths: -240, longitudeTenths: -460) == angra)
        #expect(TileID(latitudeTenths: -241, longitudeTenths: -461) == TileID(south: -26, west: -48))
        #expect(TileID(latitudeTenths: 395, longitudeTenths: 26) == TileID(south: 38, west: 2))
    }

    @Test func asksForTheRightFile() throws {
        #expect(TileProvider.path(TileID(south: 38, west: 2), try run()) == "runs/20261225T1800Z/+38+002.bin")
        #expect(TileProvider.path(TileID(south: 38, west: 2), try run(), suffix: "-air") == "runs/20261225T1800Z/+38+002-air.bin")
        #expect(URL(string: "runs/a/+38+002.bin", relativeTo: TileProvider.base)?.absoluteString
            == "https://sailweather-data.simplestcode.io/v1/runs/a/+38+002.bin")
    }

    @Test func mapsNetworkErrors() {
        #expect(TileProvider.failure(for: URLError(.notConnectedToInternet)) as? SyncFailure == .offline)
        #expect(TileProvider.failure(for: URLError(.networkConnectionLost)) as? SyncFailure == .offline)
        #expect(TileProvider.failure(for: URLError(.timedOut)) as? SyncFailure == .timeout)
        #expect(TileProvider.failure(for: URLError(.cancelled)) is CancellationError)
    }

    /// Reads the real server. Runs only when asked for: LIVE=1 swift test
    @Test(.enabled(if: ProcessInfo.processInfo.environment["LIVE"] != nil),
          arguments: [("Angra", -23.05, -44.32), ("Miami", 25.7, -80.1), ("Mallorca", 39.5, 2.6)])
    func readsTheServer(name: String, latitude: Double, longitude: Double) async throws {
        let database = try AppDatabase(), place = Coordinate(latitude: latitude, longitude: longitude)
        let engine = SyncEngine(database: database, provider: TileProvider())
        #expect(await engine.sync(around: place, policy: .automatic) == .downloaded)
        #expect(await engine.sync(around: place, policy: .automatic) == .alreadyUpToDate)
        let hour = try #require(try await database.forecast()?.hours(at: place, from: Date()).first)
        #expect(hour.windSpeed != nil && hour.windGust != nil && hour.rain != nil && hour.waveHeight != nil && hour.temperature != nil)
        print("LIVE", name, hour)
    }
}
