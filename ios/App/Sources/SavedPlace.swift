import Observation
import SailCore

/// A place with its own saved forecast and sync state: the boat, or a point chosen on the map.
@MainActor @Observable
final class SavedPlace {
    var coordinate: Coordinate?
    private(set) var forecast: AreaForecast?
    private(set) var syncState = SyncState()
    private(set) var gauges: [Gauge] = []
    private(set) var isSyncing = false

    @ObservationIgnored let database: AppDatabase
    @ObservationIgnored private let engine: SyncEngine
    @ObservationIgnored private var observations: [AppDatabase.Observation] = []

    init(database: AppDatabase, provider: any WeatherProvider) {
        self.database = database
        engine = SyncEngine(database: database, provider: provider)
    }

    /// Delivers the saved data before returning.
    func observe(_ onChange: @escaping @MainActor () -> Void) {
        observations = [
            database.observeForecast { [weak self] in self?.forecast = $0; onChange() },
            database.observeSyncState { [weak self] in self?.syncState = $0; onChange() },
            database.observeGauges { [weak self] in self?.gauges = $0; onChange() },
        ]
    }

    func sync(_ policy: NetworkPolicy) async {
        guard !isSyncing else { return }
        isSyncing = true
        defer { isSyncing = false }
        // The place may change during a download, which was then for the previous one.
        while let center = coordinate {
            guard await engine.sync(around: center, policy: policy) != .cancelled,
                  let coordinate, coordinate.distance(to: center) >= ForecastGrid.recenterDistance else { return }
        }
    }
}
