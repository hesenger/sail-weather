import Foundation
import Network
import Observation
import os
import SailCore

/// Holds what the screens show. Every value comes from the local database; the network only feeds the database.
@MainActor @Observable
final class AppModel {
    static let intervalChoices = [30, 60, 120, 180]

    private(set) var position: StoredPosition?
    private(set) var isOnline = true
    private(set) var now = Date()
    /// Hours at the place on screen, from the current one. Prepared here so that drawing never computes.
    private(set) var hours: [HourForecast] = []
    /// The measurement behind the rain of the current hour. Nil when that is the forecast.
    private(set) var gauge: Gauge?
    /// The place found by name, while it is the chosen point.
    private(set) var chosenPlace: Place?

    var syncIntervalMinutes: Int {
        didSet {
            UserDefaults.standard.set(syncIntervalMinutes, forKey: "syncIntervalMinutes")
            scheduleNextSync()
        }
    }
    var syncInterval: TimeInterval { Double(syncIntervalMinutes) * 60 }

    let location: LocationSource
    /// Saved apart, so looking at another place never drops the forecast of the boat.
    private let boat: SavedPlace
    private let chosen: SavedPlace
    private let places: PlaceFinder?
    @ObservationIgnored private let monitor = NWPathMonitor()
    @ObservationIgnored private var nextSync: Task<Void, Never>?
    @ObservationIgnored private var ticker: Task<Void, Never>?
    @ObservationIgnored private var isActive = false
    @ObservationIgnored private let forcedOffline: Bool

    init(options: LaunchOptions) {
        let started = ContinuousClock.now
        boat = SavedPlace(database: Self.openDatabase(options, name: options.databaseName), provider: options.provider)
        chosen = SavedPlace(database: Self.openDatabase(options, name: "chosen-" + options.databaseName), provider: options.provider)
        places = Bundle.main.url(forResource: "MapData", withExtension: nil)
            .flatMap { try? PlaceFinder(path: $0.appending(path: "basemap.mbtiles").path) }
        location = LocationSource(fake: options.fakePosition, isDenied: options.deniesPosition)
        forcedOffline = options.isOffline
        isOnline = !options.isOffline
        let savedInterval = UserDefaults.standard.integer(forKey: "syncIntervalMinutes")
        syncIntervalMinutes = Self.intervalChoices.contains(savedInterval) ? savedInterval : 30
        position = boat.database.lastPositionNow()
        boat.coordinate = position?.coordinate
        chosen.coordinate = chosen.database.lastPositionNow()?.coordinate
        chosenPlace = chosen.coordinate.flatMap { try? places?.place(at: $0) }

        // Both calls deliver the saved data before returning.
        for place in [boat, chosen] { place.observe { [weak self] in self?.savedDataChanged() } }
        location.onUpdate = { [weak self] in self?.receive($0) }
        if !forcedOffline { watchNetwork() }
        let elapsed = ContinuousClock.now - started
        Logger(subsystem: "io.simplestcode.sailweather", category: "performance")
            .notice("Saved data ready in \(elapsed.formatted(.units(allowed: [.milliseconds], fractionalPart: .show(length: 1))), privacy: .public)")
    }

    private static func openDatabase(_ options: LaunchOptions, name: String) -> AppDatabase {
        do {
            let folder = URL.applicationSupportDirectory.appending(path: "Database", directoryHint: .isDirectory)
            let path = folder.appending(path: name).path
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

    /// The point the forecast is for: the one chosen on the map, or the boat.
    /// Without either there is none, and nothing is downloaded.
    var place: Coordinate? { chosenPoint ?? position?.coordinate }
    var chosenPoint: Coordinate? { chosen.coordinate }
    /// Nautical miles from the boat to the chosen point.
    var chosenDistance: Double? {
        guard let chosenPoint, let position else { return nil }
        return position.coordinate.distance(to: chosenPoint)
    }

    /// Near the boat, the forecast already saved for it is used, with or without internet.
    private var needsOwnForecast: Bool { chosenPoint.map { boat.forecast?.grid.contains($0) != true } ?? false }
    private var shown: SavedPlace { needsOwnForecast ? chosen : boat }
    private var inUse: [SavedPlace] { needsOwnForecast ? [boat, chosen] : [boat] }

    var forecast: AreaForecast? { shown.forecast }
    var syncState: SyncState { shown.syncState }
    var isSyncing: Bool { shown.isSyncing }
    var isOutsideArea: Bool {
        guard let forecast, let place else { return false }
        return !forecast.grid.contains(place)
    }

    func findPlaces(_ text: String) async -> [Place] {
        (try? await places?.search(text, near: position?.coordinate)) ?? []
    }

    func choose(_ place: Place) { choose(place.coordinate, place) }

    func choose(_ point: Coordinate, _ place: Place? = nil) {
        chosen.coordinate = point
        chosenPlace = place
        refreshDerived()
        Task { try? await chosen.database.savePosition(StoredPosition(coordinate: point, recordedAt: Date())) }
        // Starts before the next frame, so the result of a previous point is never shown for this one.
        if needsOwnForecast { Task.immediate { await sync([chosen], .userInitiated) } }
    }

    func returnToBoat() {
        guard chosenPoint != nil else { return }
        chosen.coordinate = nil
        chosenPlace = nil
        refreshDerived()
        Task { try? await chosen.database.clearPosition() }
    }

    // MARK: - Sync

    var status: SyncStatus {
        SyncStatus(state: syncState, forecast: forecast, isSyncing: isSyncing, isOnline: isOnline,
                   interval: syncInterval, now: now)
    }

    var nextSyncAt: Date? { syncState.lastAttemptAt == nil ? nil : nextSync(of: shown) }

    private func nextSync(of place: SavedPlace) -> Date {
        SyncSchedule.nextSync(after: place.syncState, interval: syncInterval)
    }

    func syncNow() { Task { await sync(inUse, .userInitiated) } }

    func syncInBackground() async { await sync(inUse, .automatic) }

    private func sync(_ places: [SavedPlace], _ policy: NetworkPolicy) async {
        let tasks = places.map { place in Task.immediate { await place.sync(policy) } }
        for task in tasks { await task.value }
        now = Date()
        scheduleNextSync()
    }

    func becomeActive() {
        now = Date()
        guard !isActive else { return }
        isActive = true
        location.start()
        refreshDerived()
        // Coming back to the app always checks, except right after a sync.
        let due = inUse.filter { place in place.syncState.lastSuccessAt.map { now.timeIntervalSince($0) >= 60 } ?? true }
        if !due.isEmpty, isOnline { Task { await sync(due, .automatic) } } else { scheduleNextSync() }
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(20))
                guard !Task.isCancelled, let self else { return }
                self.now = Date()
                self.refreshDerived()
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
        guard let date = inUse.filter({ $0.coordinate != nil }).map(nextSync(of:)).min() else { return }
        nextSync = Task { [weak self] in
            try? await Task.sleep(for: .seconds(max(5, date.timeIntervalSinceNow)))
            guard !Task.isCancelled else { return }
            // Runs in its own task: scheduling the next one cancels this one.
            Task {
                guard let self else { return }
                await self.sync(self.inUse.filter { self.nextSync(of: $0) <= Date() }, .automatic)
            }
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
        if online, isActive { Task { await sync(inUse, .automatic) } } else { nextSync?.cancel() }
    }

    // MARK: - Incoming values

    private func savedDataChanged() {
        refreshDerived()
        // The boat moved away and its forecast no longer covers the chosen point.
        if isActive, needsOwnForecast, let chosenPoint, chosen.forecast?.grid.contains(chosenPoint) != true,
           isOnline, !chosen.isSyncing, chosen.syncState.consecutiveFailures == 0 {
            Task { await sync([chosen], .automatic) }
        }
    }

    private func receive(_ position: StoredPosition) {
        let previous = self.position
        self.position = position
        boat.coordinate = position.coordinate
        refreshDerived()
        let moved = previous.map { $0.coordinate.distance(to: position.coordinate) } ?? .infinity
        let age = previous.map { position.recordedAt.timeIntervalSince($0.recordedAt) } ?? .infinity
        if moved > 0.05 || age > 60 { Task { try? await boat.database.savePosition(position) } }
        let isFar = boat.forecast.map { $0.grid.center.distance(to: position.coordinate) >= ForecastGrid.recenterDistance } ?? true
        if isFar, isOnline, !boat.isSyncing, boat.syncState.consecutiveFailures == 0 {
            Task { await sync([boat], .automatic) }
        }
    }

    private func refreshDerived() {
        var hours = place.flatMap { forecast?.hours(at: $0, from: now) } ?? []
        // What was measured takes the place of what was expected, only in the current hour.
        let gauge = hours.isEmpty ? nil : place.flatMap { MeasuredRain.near($0, in: shown.gauges, now: now) }
        if let gauge { hours[0].rain = gauge.rain }
        if gauge != self.gauge { self.gauge = gauge }
        if hours != self.hours { self.hours = hours }
    }
}
