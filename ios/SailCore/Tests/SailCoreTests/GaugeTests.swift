import Foundation
import Testing
@testable import SailCore

struct GaugeTests {
    let clock = TestClock(date("2026-12-27T22:23:00Z"))
    let angra = Coordinate(latitude: -23, longitude: -44.3)

    private func gauge(_ milesSouth: Double, _ rain: Double, minutesAgo: Double = 10) -> Gauge {
        Gauge(coordinate: Coordinate(latitude: angra.latitude - milesSouth / 60, longitude: angra.longitude), rain: rain,
              measuredAt: clock.now.addingTimeInterval(-minutesAgo * 60))
    }

    private func near(_ gauges: Gauge...) -> Gauge? { MeasuredRain.near(angra, in: gauges, now: clock.now) }

    @Test func theClosestGaugeDecidesAlone() {
        let wet = gauge(1, 7.5)
        #expect(near(gauge(4, 31.9), wet) == wet)
        #expect(near(gauge(1, 0), gauge(4, 31.9)) == nil)
    }

    @Test func farOldAndDryGaugesLeaveTheForecast() {
        #expect(near() == nil)
        #expect(near(gauge(5.1, 7.5)) == nil)
        #expect(near(gauge(1, 0.1)) == nil)
        #expect(near(gauge(1, 7.5, minutesAgo: 61)) == nil)
        #expect(near(gauge(4.9, 7.5, minutesAgo: 59))?.rain == 7.5)
    }

    @Test func eachCoastHasItsFile() {
        let places = [(-23, -44.3), (37.8, -122.5), (29.3, -94.7), (41.4, -71.3), (43.3, 5.3)]
        #expect(places.map { RainSource(for: Coordinate(latitude: $0.0, longitude: $0.1)) } == [.brazil, .usWest, .usCentral, .usEast, nil])
    }

    @Test func readsThePublishedFile() throws {
        let gauges = try TileParser.gauges(from: Data(#"{"source":"x","gauges":[[-23.001,-44.224,31.7,1798409400]]}"#.utf8))
        #expect(gauges == [Gauge(coordinate: Coordinate(latitude: -23.001, longitude: -44.224), rain: 31.7, measuredAt: date("2026-12-27T22:10:00Z"))])
        for text in [#"{"gauges":[[-23.0,-44.2,-1,1798409400]]}"#, #"{"gauges":[[-23.0]]}"#, "<html>"] {
            #expect(throws: SyncFailure.invalidData) { try TileParser.gauges(from: Data(text.utf8)) }
        }
    }

    @Test func syncKeepsTheGaugesAround() async throws {
        let clock = clock, database = try AppDatabase()
        let provider = FakeWeatherProvider(.ok, now: { clock.now })
        let engine = SyncEngine(database: database, provider: provider, now: { clock.now })
        let around = gauge(1, 7.5)
        await provider.measure([around, gauge(70, 3)])
        #expect(await engine.sync(around: angra, policy: .automatic) == .downloaded)
        #expect(try await database.gauges() == [around])
        // They change without a new run too.
        let later = gauge(1, 2)
        await provider.measure([later])
        #expect(await engine.sync(around: angra, policy: .automatic) == .alreadyUpToDate)
        #expect(try await database.gauges() == [later])
    }
}
