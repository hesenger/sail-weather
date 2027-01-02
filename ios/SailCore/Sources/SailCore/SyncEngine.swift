import Foundation

public enum SyncOutcome: Equatable, Sendable {
    case downloaded
    case alreadyUpToDate
    case failed(SyncFailure)
    case cancelled
}

/// Brings the saved forecast up to date. Never runs twice at the same time.
public actor SyncEngine {
    private let database: AppDatabase
    private let provider: any WeatherProvider
    private let now: @Sendable () -> Date
    private var running: Task<SyncOutcome, Never>?

    public init(database: AppDatabase, provider: any WeatherProvider, now: @escaping @Sendable () -> Date = { Date() }) {
        self.database = database
        self.provider = provider
        self.now = now
    }

    /// Callers that arrive while a sync is running share its result.
    public func sync(around center: Coordinate, policy: NetworkPolicy) async -> SyncOutcome {
        if let running { return await running.value }
        let task = Task { await perform(center, policy) }
        running = task
        let outcome = await task.value
        running = nil
        return outcome
    }

    public func cancel() { running?.cancel() }

    private func perform(_ center: Coordinate, _ policy: NetworkPolicy) async -> SyncOutcome {
        do {
            let downloaded = try await update(center, policy)
            try await updateGauges(center, policy)
            try await database.recordSync(at: now(), failure: nil)
            return downloaded ? .downloaded : .alreadyUpToDate
        } catch {
            if error is CancellationError || Task.isCancelled { return .cancelled }
            let failure = error as? SyncFailure ?? .storage
            try? await database.recordSync(at: now(), failure: failure)
            return .failed(failure)
        }
    }

    private func update(_ center: Coordinate, _ policy: NetworkPolicy) async throws -> Bool {
        let saved = try await database.forecast()
        let run = try await provider.latestRun(policy: policy)
        if var saved, saved.grid.center.distance(to: center) < ForecastGrid.recenterDistance, saved.run >= run.initializedAt {
            // Saved by an older version of the app, or the temperature failed the last time.
            if saved.temperature == nil, saved.run == run.initializedAt, let temperature = try await temperature(saved.grid, run, policy) {
                saved.temperature = temperature
                try Task.checkCancellation()
                try await database.replaceForecast(with: saved)
            }
            return false
        }

        let grid = ForecastGrid(center: center)
        guard run.tiles.contains(TileID(latitudeTenths: grid.latitudeTenths, longitudeTenths: grid.longitudeTenths))
        else { throw SyncFailure.outsideCoverage }
        let provider = provider
        async let temperature = temperature(grid, run, policy)
        let tiles = try await withThrowingTaskGroup(of: (TileID, ForecastTile).self) { group in
            for id in AreaForecast.tiles(for: grid) where run.tiles.contains(id) {
                group.addTask { (id, try await provider.tile(id, of: run, policy: policy)) }
            }
            return try await group.reduce(into: [:]) { $0[$1.0] = $1.1 }
        }
        var forecast = try AreaForecast(grid: grid, run: run, tiles: tiles, downloadedAt: now())
        forecast.temperature = try await temperature
        try Task.checkCancellation()
        try await database.replaceForecast(with: forecast)
        return true
    }

    /// An extra: nil when it cannot be read, and the next sync tries again.
    private func temperature(_ grid: ForecastGrid, _ run: PublishedRun, _ policy: NetworkPolicy) async throws -> [[Double?]]? {
        let provider = provider
        do {
            let tiles = try await withThrowingTaskGroup(of: (TileID, [[Double?]]).self) { group in
                for id in AreaForecast.tiles(for: grid) where run.tiles.contains(id) {
                    group.addTask { (id, try await provider.temperature(id, of: run, policy: policy)) }
                }
                return try await group.reduce(into: [:]) { $0[$1.0] = $1.1 }
            }
            return try AreaForecast.temperature(grid: grid, run: run, tiles: tiles)
        } catch is SyncFailure { return nil }
    }

    /// An extra: without it the forecast is still complete, and the saved values stop being used by their age.
    private func updateGauges(_ center: Coordinate, _ policy: NetworkPolicy) async throws {
        guard let source = RainSource(for: center) else { return }
        do {
            let gauges = try await provider.gauges(source, policy: policy)
            try Task.checkCancellation()
            try await database.replaceGauges(with: gauges.filter { $0.coordinate.distance(to: center) <= MeasuredRain.keptReach })
        } catch is SyncFailure {}
    }
}

/// When to try again, and how to describe the state of the data.
public enum SyncSchedule {
    static let retryMinutes: [Double] = [1, 2, 5, 15, 30]

    public static func nextSync(after state: SyncState, interval: TimeInterval) -> Date {
        if state.consecutiveFailures > 0, let attempt = state.lastAttemptAt {
            let step = min(state.consecutiveFailures, retryMinutes.count) - 1
            return attempt.addingTimeInterval(min(retryMinutes[step] * 60, interval))
        }
        return state.lastSuccessAt?.addingTimeInterval(interval) ?? .distantPast
    }
}

public enum SyncStatus: Equatable, Sendable {
    case syncing, upToDate, outdated, offline, failed, never

    public static let staleRunAge: TimeInterval = 18 * 3600

    public init(state: SyncState, forecast: AreaForecast?, isSyncing: Bool, isOnline: Bool,
                interval: TimeInterval, now: Date) {
        if isSyncing {
            self = .syncing
        } else if !isOnline || state.lastFailure == .offline {
            self = .offline
        } else if state.lastFailure != nil {
            self = .failed
        } else if let success = state.lastSuccessAt, let forecast {
            // Grace of half an interval, so the label does not flicker while the next sync is due.
            let late = now.timeIntervalSince(success) > interval * 1.5
            self = late || forecast.isStale(at: now) ? .outdated : .upToDate
        } else {
            self = .never
        }
    }
}

extension AreaForecast {
    public func isStale(at now: Date) -> Bool { now.timeIntervalSince(run) > SyncStatus.staleRunAge }
}
