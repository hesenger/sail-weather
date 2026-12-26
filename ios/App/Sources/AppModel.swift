import Foundation
import Network
import Observation
import os
import SailCore

/// Holds what the screens show. Every value comes from the local database; the network only feeds the database.
@MainActor @Observable
final class AppModel {
    static let intervalChoices = [30, 60, 120, 180]

    private(set) var forecast: AreaForecast?
    private(set) var syncState = SyncState()
    private(set) var position: StoredPosition?
    private(set) var isSyncing = false
    private(set) var isOnline = true
    private(set) var now = Date()
    /// Hours at the boat, from the current one. Prepared here so that drawing never computes.
    private(set) var hours: [HourForecast] = []
    private(set) var outlook = Outlook(hours: [])

    var syncIntervalMinutes: Int {
        didSet {
            UserDefaults.standard.set(syncIntervalMinutes, forKey: "syncIntervalMinutes")
            scheduleNextSync()
        }
    }
    var syncInterval: TimeInterval { Double(syncIntervalMinutes) * 60 }

    let location: LocationSource
    @ObservationIgnored private let database: AppDatabase
    @ObservationIgnored private let engine: SyncEngine
    @ObservationIgnored private let monitor = NWPathMonitor()
    @ObservationIgnored private var observations: [AppDatabase.Observation] = []
    @ObservationIgnored private var nextSync: Task<Void, Never>?
    @ObservationIgnored private var ticker: Task<Void, Never>?
    @ObservationIgnored private var isActive = false
    @ObservationIgnored private let forcedOffline: Bool

    init(options: LaunchOptions) {
        let started = ContinuousClock.now
        database = Self.openDatabase(options)
        engine = SyncEngine(database: database, provider: options.provider)
        location = LocationSource(fake: options.fakePosition, isDenied: options.deniesPosition)
        forcedOffline = options.isOffline
        isOnline = !options.isOffline
        let savedInterval = UserDefaults.standard.integer(forKey: "syncIntervalMinutes")
        syncIntervalMinutes = Self.intervalChoices.contains(savedInterval) ? savedInterval : 60
        position = database.lastPositionNow()

        // Both calls deliver the saved data before returning.
        observations = [
            database.observeForecast { [weak self] in self?.receive($0) },
            database.observeSyncState { [weak self] in self?.receive($0) },
        ]
        location.onUpdate = { [weak self] in self?.receive($0) }
        if !forcedOffline { watchNetwork() }
        let elapsed = ContinuousClock.now - started
        Logger(subsystem: "io.simplestcode.sailweather", category: "performance")
            .notice("Saved data ready in \(elapsed.formatted(.units(allowed: [.milliseconds], fractionalPart: .show(length: 1))), privacy: .public)")
    }

    private static func openDatabase(_ options: LaunchOptions) -> AppDatabase {
        do {
            let folder = URL.applicationSupportDirectory.appending(path: "Database", directoryHint: .isDirectory)
            let path = folder.appending(path: options.databaseName).path
            #if DEBUG
            if options.resetsDatabase, options.databaseName != "sail.sqlite" {
                for suffix in ["", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
            }
            #endif
            try FileManager.default.createDirectory(
                at: folder, withIntermediateDirectories: true,
                attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication])
            return try AppDatabase(path: path)
        } catch {
            fatalError("Cannot open the database: \(error)")
        }
    }

    // MARK: - Where

    /// The point the forecast is for. Before the first GPS fix there is none, and nothing is downloaded.
    var place: Coordinate? { position?.coordinate }
    var isOutsideArea: Bool {
        guard let forecast, let place else { return false }
        return !forecast.grid.contains(place)
    }

    // MARK: - Sync

    var status: SyncStatus {
        SyncStatus(state: syncState, forecast: forecast, isSyncing: isSyncing, isOnline: isOnline,
                   interval: syncInterval, now: now)
    }

    var nextSyncAt: Date? {
        syncState.lastAttemptAt == nil ? nil : SyncSchedule.nextSync(after: syncState, interval: syncInterval)
    }

    func syncNow() { Task { await sync(.userInitiated) } }

    func syncInBackground() async { await sync(.automatic) }

    private func sync(_ policy: NetworkPolicy) async {
        guard let center = place else { return }
        isSyncing = true
        let outcome = await engine.sync(around: center, policy: policy)
        isSyncing = false
        now = Date()
        // The first GPS fix often arrives during the first download, which was for another place.
        let succeeded = outcome == .downloaded || outcome == .alreadyUpToDate
        if succeeded, let place, place.distance(to: center) >= ForecastGrid.recenterDistance {
            await sync(policy)
        } else {
            scheduleNextSync()
        }
    }

    func becomeActive() {
        now = Date()
        guard !isActive else { return }
        isActive = true
        location.start()
        refreshDerived()
        // Coming back to the app always checks, except right after a sync.
        let recent = syncState.lastSuccessAt.map { now.timeIntervalSince($0) < 60 } ?? false
        if !recent, isOnline { Task { await sync(.automatic) } } else { scheduleNextSync() }
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(20))
                guard !Task.isCancelled, let self else { return }
                let previousHour = Int(self.now.timeIntervalSince1970 / 3600)
                self.now = Date()
                if Int(self.now.timeIntervalSince1970 / 3600) != previousHour { self.refreshDerived() }
            }
        }
    }

    func enterBackground() {
        isActive = false
        location.stop()
        ticker?.cancel()
        nextSync?.cancel()
    }

    private func scheduleNextSync() {
        nextSync?.cancel()
        guard isActive, isOnline else { return }
        let date = SyncSchedule.nextSync(after: syncState, interval: syncInterval)
        nextSync = Task { [weak self] in
            try? await Task.sleep(for: .seconds(max(5, date.timeIntervalSinceNow)))
            guard !Task.isCancelled else { return }
            // Runs in its own task: scheduling the next one cancels this one.
            Task { await self?.sync(.automatic) }
        }
    }

    private func watchNetwork() {
        monitor.pathUpdateHandler = { [weak self] path in
            let online = path.status == .satisfied
            Task { @MainActor in self?.networkChanged(online) }
        }
        monitor.start(queue: DispatchQueue(label: "network-monitor"))
    }

    private func networkChanged(_ online: Bool) {
        guard online != isOnline else { return }
        isOnline = online
        if online, isActive { Task { await sync(.automatic) } } else { nextSync?.cancel() }
    }

    // MARK: - Incoming values

    private func receive(_ forecast: AreaForecast?) {
        self.forecast = forecast
        refreshDerived()
    }

    private func receive(_ state: SyncState) { syncState = state }

    private func receive(_ position: StoredPosition) {
        let previous = self.position
        self.position = position
        refreshDerived()
        let moved = previous.map { $0.coordinate.distance(to: position.coordinate) } ?? .infinity
        let age = previous.map { position.recordedAt.timeIntervalSince($0.recordedAt) } ?? .infinity
        if moved > 0.05 || age > 60 { Task { try? await database.savePosition(position) } }
        let isFar = forecast.map { $0.grid.center.distance(to: position.coordinate) >= ForecastGrid.recenterDistance } ?? true
        if isFar, isOnline, !isSyncing, syncState.consecutiveFailures == 0 {
            Task { await sync(.automatic) }
        }
    }

    private func refreshDerived() {
        let hours = place.flatMap { forecast?.hours(at: $0, from: now) } ?? []
        guard hours != self.hours else { return }
        self.hours = hours
        outlook = Outlook(hours: hours)
    }
}
