import Foundation
import Testing
@testable import SailCore

struct SyncTests {
    let database: AppDatabase
    let clock = TestClock(date("2026-12-26T15:30:00Z"))
    let provider: FakeWeatherProvider
    let engine: SyncEngine

    init() throws {
        let clock = clock
        database = try AppDatabase()
        provider = FakeWeatherProvider(.ok, now: { clock.now })
        engine = SyncEngine(database: database, provider: provider, now: { clock.now })
    }

    private func sync(at center: Coordinate = ilhaGrande) async -> SyncOutcome {
        await engine.sync(around: center, policy: .automatic)
    }

    @Test func forecastSurvivesTheDatabase() async throws {
        let forecast = try await makeForecast(now: clock.now)
        try await database.replaceForecast(with: forecast)
        #expect(try await database.forecast() == forecast)
    }

    @Test func downloadsOnceAndThenOnlyChecks() async throws {
        #expect(await sync() == .downloaded)
        #expect(await provider.downloads == 4)
        let first = try await database.forecast()
        clock.advance(hours: 1)
        #expect(await sync() == .alreadyUpToDate)
        #expect(await provider.downloads == 4)
        #expect(try await database.forecast() == first)
        // Confirming that there is nothing new counts as a successful sync.
        #expect(try await database.syncState().lastSuccessAt == clock.now)
    }

    @Test func downloadsWhenANewRunIsOut() async throws {
        #expect(await sync() == .downloaded)
        await provider.publishNewRun()
        #expect(await sync() == .downloaded)
    }

    @Test func downloadsAgainAfterMovingFarFromTheCentre() async throws {
        #expect(await sync() == .downloaded)
        #expect(await sync(at: Coordinate(latitude: -23.3, longitude: -44.25)) == .alreadyUpToDate)
        let far = Coordinate(latitude: -23.4, longitude: -44.25)
        #expect(await sync(at: far) == .downloaded)
        #expect(try await database.forecast()?.grid == ForecastGrid(center: far))
    }

    @Test(arguments: [(FakeWeatherProvider.Scenario.offline, SyncFailure.offline),
                      (.dropMidway, .offline), (.invalid, .invalidData)])
    func failureKeepsTheSavedForecast(scenario: FakeWeatherProvider.Scenario, failure: SyncFailure) async throws {
        #expect(await sync() == .downloaded)
        let saved = try await database.forecast()
        let success = try await database.syncState().lastSuccessAt
        clock.advance(hours: 2)
        await provider.publishNewRun()
        await provider.set(scenario)
        #expect(await sync() == .failed(failure))
        #expect(try await database.forecast() == saved)
        let state = try await database.syncState()
        #expect(state.lastSuccessAt == success)
        #expect(state.lastAttemptAt == clock.now)
        #expect(state.lastFailure == failure)
        await provider.set(.ok)
        #expect(await sync() == .downloaded)
        #expect(try await database.syncState().consecutiveFailures == 0)
    }

    @Test func placeWithoutPublishedForecastIsExplained() async throws {
        #expect(await sync() == .downloaded)
        let saved = try await database.forecast()
        #expect(await sync(at: Coordinate(latitude: 10, longitude: 100)) == .failed(.outsideCoverage))
        #expect(try await database.forecast() == saved)
    }

    @Test func savedPositionCanBeCleared() async throws {
        try await database.savePosition(StoredPosition(coordinate: ilhaGrande, recordedAt: clock.now))
        #expect(try await database.lastPosition()?.coordinate == ilhaGrande)
        try await database.clearPosition()
        #expect(try await database.lastPosition() == nil)
    }

    /// A server that stopped publishing must not be downloaded from again and again.
    @Test func sameRunIsNotDownloadedTwice() async throws {
        #expect(await sync() == .downloaded)
        clock.advance(hours: 60)
        #expect(await sync() == .alreadyUpToDate)
    }

    @Test func simultaneousSyncsShareOneDownload() async throws {
        async let a = sync()
        async let b = sync()
        async let c = sync()
        let outcomes = await [a, b, c]
        #expect(outcomes.contains(.downloaded))
        #expect(outcomes.allSatisfy { $0 == .downloaded || $0 == .alreadyUpToDate })
        #expect(await provider.downloads == 4)
    }

    @Test func retriesWaitLongerEachTime() {
        var state = SyncState()
        #expect(SyncSchedule.nextSync(after: state, interval: 3600) == .distantPast)
        state.lastSuccessAt = clock.now
        #expect(SyncSchedule.nextSync(after: state, interval: 3600) == clock.now.addingTimeInterval(3600))
        state.lastAttemptAt = clock.now
        let waits = (1...7).map { failures in
            state.consecutiveFailures = failures
            return SyncSchedule.nextSync(after: state, interval: 3600).timeIntervalSince(clock.now) / 60
        }
        #expect(waits == [1, 2, 5, 15, 30, 30, 30])
    }

    @Test func statusTellsOldDataApart() async throws {
        let forecast = try await makeForecast(now: clock.now)
        var state = SyncState()
        func status(_ forecast: AreaForecast?, syncing: Bool = false, online: Bool = true, after hours: Double = 0) -> SyncStatus {
            SyncStatus(state: state, forecast: forecast, isSyncing: syncing, isOnline: online, interval: 3600,
                       now: clock.now.addingTimeInterval(hours * 3600))
        }
        #expect(status(nil) == .never)
        state.lastSuccessAt = clock.now
        #expect(status(forecast) == .upToDate)
        #expect(status(forecast, syncing: true) == .syncing)
        #expect(status(forecast, online: false) == .offline)
        #expect(status(forecast, after: 2) == .outdated)
        // Just synced, but the run itself is old.
        state.lastSuccessAt = clock.now.addingTimeInterval(12 * 3600)
        #expect(status(forecast, after: 12) == .outdated)
        state.lastFailure = .invalidData
        #expect(status(forecast) == .failed)
    }

    @Test func positionIsSaved() async throws {
        #expect(try await database.lastPosition() == nil)
        let position = StoredPosition(coordinate: ilhaGrande, recordedAt: clock.now)
        try await database.savePosition(position)
        #expect(try await database.lastPosition() == position)
    }

    @Test func readsTheWholeAreaWithinTheGoal() async throws {
        let path = FileManager.default.temporaryDirectory.appending(path: "sail-\(UUID().uuidString).sqlite").path
        defer { for suffix in ["", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) } }
        let database = try AppDatabase(path: path)
        try await database.replaceForecast(with: makeForecast(now: clock.now))
        _ = try await database.forecast()
        let elapsed = try await ContinuousClock().measure { _ = try await database.forecast() }
        print("MEASURE area read on Mac: \(elapsed)")
        // Debug builds are several times slower than release, so this only catches a disaster.
        #expect(elapsed < .milliseconds(500))
    }

    @Test @MainActor func observationDeliversSavedDataImmediately() async throws {
        #expect(await sync() == .downloaded)
        var received: [AreaForecast?] = []
        let observation = database.observeForecast { received.append($0) }
        #expect(received.count == 1)
        #expect(received.first??.grid == ForecastGrid(center: ilhaGrande))
        observation.cancel()
    }
}
