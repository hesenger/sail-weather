import Foundation
import Testing
@testable import SailCore

struct ForecastTests {
    let now = date("2026-12-26T17:20:00Z") // 14:20 in São Paulo

    @Test func hoursStartAtTheCurrentHour() async throws {
        let hours = try await makeForecast(now: now).hours(at: ilhaGrande, from: now)
        #expect(hours.first?.start == date("2026-12-26T17:00:00Z"))
        #expect(hours.count == 66) // The run started 7 hours ago and has 73 times.
    }

    /// The files give rain for the hour that ends at each time.
    @Test func rainBelongsToTheHourItFallsIn() async throws {
        let hours = try await makeForecast(now: now).hours(at: ilhaGrande, from: now)
        // The fake has rain in the values stamped 17:00 to 19:00 local, so it falls from 16:00 to 19:00.
        let wet = hours.prefix(12).filter { ($0.rain ?? 0) > 0 }.map(\.start)
        #expect(wet == [date("2026-12-26T19:00:00Z"), date("2026-12-26T20:00:00Z"), date("2026-12-26T21:00:00Z")])
        #expect(hours.last?.rain == nil)
        #expect(hours.last?.windSpeed != nil)
    }

    @Test func landHasNoWavesInsteadOfZero() async throws {
        let forecast = try await makeForecast(now: now)
        let inland = Coordinate(latitude: -22.5, longitude: -44.25)
        #expect(forecast.hours(at: inland, from: now).first?.waveHeight == nil)
        #expect(forecast.hours(at: inland, from: now).first?.windSpeed != nil)
        #expect(forecast.hours(at: ilhaGrande, from: now).first?.waveHeight != nil)
    }

    @Test func coastUsesTheNearestSeaPointWithoutBlendingLand() async throws {
        let forecast = try await makeForecast(now: now)
        // Between a sea row and a land row.
        let coast = Coordinate(latitude: -22.96, longitude: -44.25)
        let hour = try #require(forecast.hours(at: coast, from: now).first)
        let sea = try #require(forecast.waves[11 * 21 + 10].height[7])
        #expect(hour.waveHeight == sea)
    }

    @Test func nothingOutsideTheAreaOrAfterTheEnd() async throws {
        let forecast = try await makeForecast(now: now)
        #expect(forecast.hours(at: Coordinate(latitude: -25, longitude: -44), from: now).isEmpty)
        #expect(forecast.hours(at: ilhaGrande, from: now.addingTimeInterval(80 * 3600)).isEmpty)
    }

    @Test func refusesIncompleteForecasts() async throws {
        let provider = FakeWeatherProvider(.ok, now: { now }), grid = ForecastGrid(center: ilhaGrande)
        let run = try await provider.latestRun(policy: .automatic)
        let id = TileID(south: -24, west: -46)
        var good: [TileID: ForecastTile] = [:]
        for id in AreaForecast.tiles(for: grid) { good[id] = try await provider.tile(id, of: run, policy: .automatic) }
        func build(_ change: (inout [TileID: ForecastTile]) -> Void, at time: Date? = nil) throws {
            var tiles = good
            change(&tiles)
            _ = try AreaForecast(grid: grid, run: run, tiles: tiles, downloadedAt: time ?? now)
        }
        let point = 9 * 20 + 17 // 23.1 S, 44.3 W
        #expect(throws: Never.self) { try build { _ in } }
        #expect(throws: SyncFailure.invalidData) { try build { $0[id] = nil } }
        #expect(throws: SyncFailure.invalidData) { try build { $0[id]!.wind[point].speed[20] = nil } }
        #expect(throws: SyncFailure.invalidData) { try build { $0[id]!.wind[point].gust[1] = nil } }
        #expect(throws: SyncFailure.invalidData) { try build { $0[id]!.wind[point].direction[20] = nil } }
        #expect(throws: SyncFailure.invalidData) { try build { $0[id]!.wind[point].speed[20] = 999 } }
        #expect(throws: SyncFailure.invalidData) { try build { $0[id]!.wind[point].rain.removeLast() } }
        #expect(throws: SyncFailure.invalidData) { try build({ _ in }, at: now.addingTimeInterval(80 * 3600)) }
    }

    /// Tiles far inland or offshore are not published. Their points have no data, and the rest still works.
    @Test func unpublishedTilesStayWithoutData() async throws {
        let provider = FakeWeatherProvider(.ok, now: { now }), grid = ForecastGrid(center: ilhaGrande)
        var run = try await provider.latestRun(policy: .automatic)
        let sea = TileID(south: -26, west: -46)
        run.tiles.remove(sea)
        var tiles: [TileID: ForecastTile] = [:]
        for id in AreaForecast.tiles(for: grid) where id != sea { tiles[id] = try await provider.tile(id, of: run, policy: .automatic) }
        let forecast = try AreaForecast(grid: grid, run: run, tiles: tiles, downloadedAt: now)
        #expect(forecast.hours(at: ilhaGrande, from: now).first?.windSpeed != nil)
        #expect(forecast.hours(at: Coordinate(latitude: -24.05, longitude: -44.25), from: now).first?.windSpeed == nil)
    }

    @Test func calmHasNoDirectionAndDoesNotTurnTheWindNorth() async throws {
        var forecast = try await makeForecast(now: now)
        let corners = forecast.grid.neighbors(of: ilhaGrande)!.map(\.index)
        forecast.wind[corners[2]].speed[7] = 0
        forecast.wind[corners[2]].direction[7] = nil
        #expect(forecast.hours(at: ilhaGrande, from: now)[0].windDirection.map { $0.rounded() } == 130)
        for i in corners { forecast.wind[i].speed[7] = 0; forecast.wind[i].direction[7] = nil }
        #expect(forecast.hours(at: ilhaGrande, from: now)[0].windDirection == nil)
        #expect(forecast.hours(at: ilhaGrande, from: now)[0].windSpeed == 0)
    }

    @Test func outlookDescribesTheDay() async throws {
        let morning = date("2026-12-26T11:00:00Z") // 08:00 in São Paulo
        let outlook = Outlook(hours: try await makeForecast(now: morning).hours(at: ilhaGrande, from: morning))
        guard case .increases(let peak, let time) = outlook.wind else { Issue.record("expected an increase"); return }
        #expect(peak > 14)
        #expect(time == date("2026-12-26T17:00:00Z"))
        #expect(outlook.turn == .init(to: .southeast, at: date("2026-12-26T14:00:00Z")))
        #expect(outlook.rain == .starts(at: date("2026-12-26T19:00:00Z")))
    }

    @Test func outlookSaysNothingWithoutData() {
        let start = now
        let hours = (0..<24).map { HourForecast(start: start.addingTimeInterval(Double($0) * 3600)) }
        let outlook = Outlook(hours: hours)
        #expect(outlook.wind == nil && outlook.turn == nil && outlook.rain == nil)
        #expect(Outlook(hours: []).rain == nil)
    }

    @Test func outlookTurnCrossingNorthIsNotATurn() {
        let hours = [350.0, 10, 15, 20].enumerated().map { i, direction in
            HourForecast(start: now.addingTimeInterval(Double(i) * 3600), windSpeed: 12, windDirection: direction, rain: 1)
        }
        let outlook = Outlook(hours: hours)
        #expect(outlook.turn == nil)
        #expect(outlook.wind == .steady)
        #expect(outlook.rain == .now(until: nil))
    }
}
