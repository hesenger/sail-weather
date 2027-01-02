import Foundation
import GRDB

public struct StoredPosition: Equatable, Sendable {
    public var coordinate: Coordinate
    public var recordedAt: Date

    public init(coordinate: Coordinate, recordedAt: Date) {
        self.coordinate = coordinate
        self.recordedAt = recordedAt
    }
}

public struct SyncState: Equatable, Sendable {
    /// Last time everything was checked and is up to date, even when there was no new run to download.
    public var lastSuccessAt: Date?
    public var lastAttemptAt: Date?
    public var lastFailure: SyncFailure?
    public var consecutiveFailures = 0

    public init() {}
}

/// The only source of data for the interface. Times are stored as UTC epoch seconds.
public final class AppDatabase: Sendable {
    let writer: any DatabaseWriter

    public init(path: String) throws {
        writer = try DatabasePool(path: path)
        try Self.migrator.migrate(writer)
    }

    /// In-memory database for tests and previews.
    public init() throws {
        writer = try DatabaseQueue()
        try Self.migrator.migrate(writer)
    }

    static var migrator: DatabaseMigrator {
        var migrator = DatabaseMigrator()
        migrator.registerMigration("v1") { db in
            try db.execute(sql: """
                CREATE TABLE forecast_area (
                    id TEXT PRIMARY KEY NOT NULL,
                    center_latitude REAL NOT NULL,
                    center_longitude REAL NOT NULL,
                    side INTEGER NOT NULL,
                    spacing_nm REAL NOT NULL,
                    downloaded_at INTEGER NOT NULL
                );
                CREATE TABLE forecast_run (
                    area_id TEXT NOT NULL REFERENCES forecast_area(id) ON DELETE CASCADE,
                    product TEXT NOT NULL,
                    model TEXT NOT NULL,
                    initialized_at INTEGER NOT NULL,
                    available_at INTEGER NOT NULL,
                    PRIMARY KEY (area_id, product)
                ) WITHOUT ROWID;
                CREATE TABLE forecast_point (
                    area_id TEXT NOT NULL REFERENCES forecast_area(id) ON DELETE CASCADE,
                    position INTEGER NOT NULL,
                    wind_cell_latitude REAL NOT NULL,
                    wind_cell_longitude REAL NOT NULL,
                    wave_cell_latitude REAL NOT NULL,
                    wave_cell_longitude REAL NOT NULL,
                    PRIMARY KEY (area_id, position)
                ) WITHOUT ROWID;
                CREATE TABLE forecast_hour (
                    area_id TEXT NOT NULL REFERENCES forecast_area(id) ON DELETE CASCADE,
                    position INTEGER NOT NULL,
                    time INTEGER NOT NULL,
                    wind_speed REAL,
                    wind_gust REAL,
                    wind_direction REAL,
                    rain REAL,
                    wave_height REAL,
                    wave_direction REAL,
                    wave_period REAL,
                    PRIMARY KEY (area_id, position, time)
                ) WITHOUT ROWID;
                CREATE TABLE sync_state (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    last_success_at INTEGER,
                    last_attempt_at INTEGER,
                    last_failure TEXT,
                    consecutive_failures INTEGER NOT NULL DEFAULT 0
                );
                INSERT INTO sync_state (id) VALUES (1);
                CREATE TABLE last_position (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    latitude REAL NOT NULL,
                    longitude REAL NOT NULL,
                    recorded_at INTEGER NOT NULL
                );
                """)
        }
        // Hours are packed per point: opening the app reads a few hundred rows instead of tens of thousands.
        // The old forecast is dropped, as it is downloaded again.
        migrator.registerMigration("v2") { db in
            try db.execute(sql: """
                DROP TABLE forecast_hour;
                DROP TABLE forecast_point;
                DROP TABLE forecast_run;
                DROP TABLE forecast_area;
                CREATE TABLE forecast_area (
                    id TEXT PRIMARY KEY NOT NULL,
                    center_latitude REAL NOT NULL,
                    center_longitude REAL NOT NULL,
                    side INTEGER NOT NULL,
                    hours INTEGER NOT NULL,
                    run_at INTEGER NOT NULL,
                    downloaded_at INTEGER NOT NULL
                );
                CREATE TABLE forecast_point (
                    area_id TEXT NOT NULL REFERENCES forecast_area(id) ON DELETE CASCADE,
                    position INTEGER NOT NULL,
                    wind_speed BLOB NOT NULL,
                    wind_gust BLOB NOT NULL,
                    wind_direction BLOB NOT NULL,
                    rain BLOB NOT NULL,
                    wave_height BLOB NOT NULL,
                    wave_direction BLOB NOT NULL,
                    wave_period BLOB NOT NULL,
                    PRIMARY KEY (area_id, position)
                );
                """)
        }
        migrator.registerMigration("v3") { db in
            try db.execute(sql: """
                CREATE TABLE gauge (latitude REAL NOT NULL, longitude REAL NOT NULL, rain REAL NOT NULL, measured_at INTEGER NOT NULL)
                """)
        }
        // Null until the temperature is downloaded.
        migrator.registerMigration("v4") { db in
            try db.execute(sql: "ALTER TABLE forecast_point ADD COLUMN temperature BLOB")
        }
        return migrator
    }

    // MARK: - Forecast

    /// Stores the new forecast and drops the old one in a single transaction.
    public func replaceForecast(with forecast: AreaForecast) async throws {
        try await writer.write { db in
            let id = forecast.id.uuidString
            try db.execute(sql: "DELETE FROM forecast_area")
            try db.execute(sql: "INSERT INTO forecast_area VALUES (?, ?, ?, ?, ?, ?, ?)", arguments: [
                id, forecast.grid.center.latitude, forecast.grid.center.longitude, forecast.grid.side,
                forecast.times.count, forecast.run.epoch, forecast.downloadedAt.epoch,
            ])
            let point = try db.makeStatement(sql: "INSERT INTO forecast_point VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
            for (position, (wind, wave)) in zip(forecast.wind, forecast.waves).enumerated() {
                try point.execute(arguments: [
                    id, position, pack(wind.speed), pack(wind.gust), pack(wind.direction), pack(wind.rain),
                    pack(wave.height), pack(wave.direction), pack(wave.period),
                    forecast.temperature.map { pack($0[position]) },
                ])
            }
        }
    }

    public func forecast() async throws -> AreaForecast? {
        try await writer.read(Self.fetchForecast)
    }

    static func fetchForecast(_ db: Database) throws -> AreaForecast? {
        guard let area = try Row.fetchOne(db, sql: "SELECT * FROM forecast_area LIMIT 1") else { return nil }
        let id: String = area["id"]
        guard let uuid = UUID(uuidString: id) else { return nil }
        let run = Date(epoch: area["run_at"]), hours: Int = area["hours"]
        var wind: [WindSeries] = [], waves: [WaveSeries] = [], temperature: [[Double?]] = []
        let rows = try Row.fetchCursor(db, sql: "SELECT * FROM forecast_point WHERE area_id = ? ORDER BY position", arguments: [id])
        while let row = try rows.next() {
            func series(_ column: Int) throws -> [Double?] { try row.withUnsafeData(atIndex: column) { unpack($0 ?? Data()) } }
            wind.append(WindSeries(speed: try series(2), gust: try series(3), direction: try series(4), rain: try series(5)))
            waves.append(WaveSeries(height: try series(6), direction: try series(7), period: try series(8)))
            if let values = try row.withUnsafeData(atIndex: 9, { $0.map(unpack) }) { temperature.append(values) }
        }
        return AreaForecast(
            stored: uuid,
            grid: ForecastGrid(center: Coordinate(latitude: area["center_latitude"], longitude: area["center_longitude"]), side: area["side"]),
            run: run, downloadedAt: Date(epoch: area["downloaded_at"]),
            times: (0..<hours).map { run.addingTimeInterval(Double($0) * 3600) }, wind: wind, waves: waves,
            temperature: temperature.count == wind.count ? temperature : nil)
    }

    // MARK: - Measured rain

    func replaceGauges(with gauges: [Gauge]) async throws {
        try await writer.write { db in
            try db.execute(sql: "DELETE FROM gauge")
            let row = try db.makeStatement(sql: "INSERT INTO gauge VALUES (?, ?, ?, ?)")
            for gauge in gauges {
                try row.execute(arguments: [gauge.coordinate.latitude, gauge.coordinate.longitude, gauge.rain, gauge.measuredAt.epoch])
            }
        }
    }

    func gauges() async throws -> [Gauge] { try await writer.read(Self.fetchGauges) }

    static func fetchGauges(_ db: Database) throws -> [Gauge] {
        try Row.fetchAll(db, sql: "SELECT * FROM gauge ORDER BY rowid").map {
            Gauge(coordinate: Coordinate(latitude: $0["latitude"], longitude: $0["longitude"]), rain: $0["rain"],
                  measuredAt: Date(epoch: $0["measured_at"]))
        }
    }

    // MARK: - Sync state

    public func syncState() async throws -> SyncState { try await writer.read(Self.fetchSyncState) }

    static func fetchSyncState(_ db: Database) throws -> SyncState {
        var state = SyncState()
        if let row = try Row.fetchOne(db, sql: "SELECT * FROM sync_state") {
            state.lastSuccessAt = (row["last_success_at"] as Int64?).map(Date.init(epoch:))
            state.lastAttemptAt = (row["last_attempt_at"] as Int64?).map(Date.init(epoch:))
            state.lastFailure = (row["last_failure"] as String?).flatMap(SyncFailure.init(rawValue:))
            state.consecutiveFailures = row["consecutive_failures"]
        }
        return state
    }

    func recordSync(at date: Date, failure: SyncFailure?) async throws {
        try await writer.write { db in
            if let failure {
                try db.execute(sql: """
                    UPDATE sync_state SET last_attempt_at = ?, last_failure = ?, consecutive_failures = consecutive_failures + 1
                    """, arguments: [date.epoch, failure.rawValue])
            } else {
                try db.execute(sql: """
                    UPDATE sync_state SET last_attempt_at = ?, last_success_at = ?, last_failure = NULL, consecutive_failures = 0
                    """, arguments: [date.epoch, date.epoch])
            }
        }
    }

    // MARK: - Position

    public func lastPosition() async throws -> StoredPosition? { try await writer.read(Self.fetchPosition) }

    static func fetchPosition(_ db: Database) throws -> StoredPosition? {
        try Row.fetchOne(db, sql: "SELECT * FROM last_position").map {
            StoredPosition(coordinate: Coordinate(latitude: $0["latitude"], longitude: $0["longitude"]),
                           recordedAt: Date(epoch: $0["recorded_at"]))
        }
    }

    public func savePosition(_ position: StoredPosition) async throws {
        try await writer.write { db in
            try db.execute(sql: "INSERT OR REPLACE INTO last_position VALUES (1, ?, ?, ?)", arguments: [
                position.coordinate.latitude, position.coordinate.longitude, position.recordedAt.epoch,
            ])
        }
    }

    public func clearPosition() async throws {
        try await writer.write { db in try db.execute(sql: "DELETE FROM last_position") }
    }

    // MARK: - Observation

    public typealias Observation = AnyDatabaseCancellable

    /// Delivers the saved forecast before returning, so the first screen already has data.
    /// Later values are read off the main thread.
    @MainActor
    public func observeForecast(_ onChange: @escaping @MainActor (AreaForecast?) -> Void) -> Observation {
        observe(ValueObservation.trackingConstantRegion(Self.fetchForecast), onChange)
    }

    @MainActor
    public func observeSyncState(_ onChange: @escaping @MainActor (SyncState) -> Void) -> Observation {
        observe(ValueObservation.trackingConstantRegion(Self.fetchSyncState), onChange)
    }

    @MainActor
    public func observeGauges(_ onChange: @escaping @MainActor ([Gauge]) -> Void) -> Observation {
        observe(ValueObservation.trackingConstantRegion(Self.fetchGauges), onChange)
    }

    @MainActor
    private func observe<T: Sendable>(_ observation: ValueObservation<ValueReducers.Fetch<T>>,
                                      _ onChange: @escaping @MainActor (T) -> Void) -> Observation {
        observation.start(in: writer, scheduling: .immediate) { error in
            assertionFailure("Observation failed: \(error)")
        } onChange: { onChange($0) }
    }

    /// Read once at launch, before the first frame.
    public func lastPositionNow() -> StoredPosition? { try? writer.read(Self.fetchPosition) }
}

extension Date {
    init(epoch: Int64) { self.init(timeIntervalSince1970: Double(epoch)) }
    var epoch: Int64 { Int64(timeIntervalSince1970.rounded(.down)) }
}

/// Values as 64-bit numbers in a row. A missing value is stored as "not a number".
private func pack(_ values: [Double?]) -> Data {
    values.map { $0 ?? .nan }.withUnsafeBytes { Data($0) }
}

private func unpack(_ data: Data) -> [Double?] {
    data.withUnsafeBytes { bytes in
        (0..<bytes.count / 8).map {
            let value = bytes.loadUnaligned(fromByteOffset: $0 * 8, as: Double.self)
            return value.isNaN ? nil : value
        }
    }
}
