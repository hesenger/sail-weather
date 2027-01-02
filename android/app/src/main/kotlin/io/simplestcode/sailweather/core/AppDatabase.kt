package io.simplestcode.sailweather.core

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class StoredPosition(val coordinate: Coordinate, val recordedAt: Instant)

data class SyncState(
    /** Last time everything was checked and is up to date, even when there was no new run to download. */
    val lastSuccessAt: Instant? = null,
    val lastAttemptAt: Instant? = null,
    val lastFailure: SyncFailure? = null,
    val consecutiveFailures: Int = 0,
)

/**
 * The only source of data for the interface. Times are stored as UTC epoch seconds.
 * The saved data is read when the database opens, so the first screen already has it. A null [name] keeps it in memory.
 */
class AppDatabase(context: Context, name: String?) {
    private val helper = Helper(context, name)

    /** Keeps the order of the writes and of the values delivered after them. */
    private val writing = Mutex()

    private val savedForecast = MutableStateFlow(fetchForecast(helper.readableDatabase))
    private val savedSyncState = MutableStateFlow(fetchSyncState(helper.readableDatabase))
    private val savedGauges = MutableStateFlow(fetchGauges(helper.readableDatabase))

    /** The saved forecast, and every later one after it is stored. */
    val forecast: StateFlow<AreaForecast?> = savedForecast.asStateFlow()
    val syncState: StateFlow<SyncState> = savedSyncState.asStateFlow()
    val gauges: StateFlow<List<Gauge>> = savedGauges.asStateFlow()

    /** Read once at launch, before the first frame. */
    val lastPosition: StoredPosition? = fetchPosition(helper.readableDatabase)

    fun close() = helper.close()

    // region Forecast

    /** Stores the new forecast and drops the old one in a single transaction. */
    suspend fun replaceForecast(forecast: AreaForecast) {
        // Exactly what a later read gives back.
        val stored = forecast.copy(downloadedAt = Instant.ofEpochSecond(forecast.downloadedAt.epochSecond))
        write({ savedForecast.value = stored }) { db ->
            val id = forecast.id.toString()
            db.execSQL("DELETE FROM forecast_area")
            db.execSQL(
                "INSERT INTO forecast_area VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>(
                    id, forecast.grid.center.latitude, forecast.grid.center.longitude, forecast.grid.side,
                    forecast.times.size, forecast.run.epochSecond, forecast.downloadedAt.epochSecond,
                ),
            )
            db.compileStatement("INSERT INTO forecast_point VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)").use { point ->
                forecast.wind.zip(forecast.waves).forEachIndexed { position, (wind, waves) ->
                    point.bindString(1, id)
                    point.bindLong(2, position.toLong())
                    listOf(wind.speed, wind.gust, wind.direction, wind.rain, waves.height, waves.direction, waves.period)
                        .forEachIndexed { i, series -> point.bindBlob(3 + i, pack(series)) }
                    val temperature = forecast.temperature?.get(position)
                    if (temperature == null) point.bindNull(10) else point.bindBlob(10, pack(temperature))
                    point.executeInsert()
                }
            }
        }
    }

    suspend fun readForecast(): AreaForecast? = read(::fetchForecast)

    private fun fetchForecast(db: SQLiteDatabase): AreaForecast? {
        val area = db.rawQuery("SELECT id, center_latitude, center_longitude, side, hours, run_at, downloaded_at FROM forecast_area LIMIT 1", null)
            .use { row ->
                if (!row.moveToFirst()) return null
                val run = Instant.ofEpochSecond(row.getLong(5))
                AreaForecast(
                    id = UUID.fromString(row.getString(0)),
                    grid = ForecastGrid(Coordinate(row.getDouble(1), row.getDouble(2)), row.getInt(3)),
                    run = run, downloadedAt = Instant.ofEpochSecond(row.getLong(6)),
                    times = hourlyTimes(run, row.getInt(4)), wind = emptyList(), waves = emptyList(),
                )
            }
        val points = area.grid.side * area.grid.side
        val wind = ArrayList<WindSeries>(points)
        val waves = ArrayList<WaveSeries>(points)
        val temperature = ArrayList<Series>(points)
        db.rawQuery(
            """
            SELECT wind_speed, wind_gust, wind_direction, rain, wave_height, wave_direction, wave_period, temperature
            FROM forecast_point WHERE area_id = ? ORDER BY position
            """, arrayOf(area.id.toString()),
        ).use { row ->
            while (row.moveToNext()) {
                fun series(column: Int) = unpack(row.getBlob(column))
                wind += WindSeries(series(0), series(1), series(2), series(3))
                waves += WaveSeries(series(4), series(5), series(6))
                if (!row.isNull(7)) temperature += series(7)
            }
        }
        return area.copy(wind = wind, waves = waves, temperature = temperature.takeIf { it.size == wind.size })
    }

    // endregion
    // region Measured rain

    suspend fun replaceGauges(gauges: List<Gauge>) = write({ savedGauges.value = it }) { db ->
        db.execSQL("DELETE FROM gauge")
        db.compileStatement("INSERT INTO gauge VALUES (?, ?, ?, ?)").use { row ->
            for (gauge in gauges) {
                row.bindDouble(1, gauge.coordinate.latitude)
                row.bindDouble(2, gauge.coordinate.longitude)
                row.bindDouble(3, gauge.rain)
                row.bindLong(4, gauge.measuredAt.epochSecond)
                row.executeInsert()
            }
        }
        fetchGauges(db)
    }

    suspend fun readGauges(): List<Gauge> = read(::fetchGauges)

    private fun fetchGauges(db: SQLiteDatabase): List<Gauge> =
        db.rawQuery("SELECT latitude, longitude, rain, measured_at FROM gauge ORDER BY rowid", null).use { row ->
            buildList {
                while (row.moveToNext()) {
                    add(Gauge(Coordinate(row.getDouble(0), row.getDouble(1)), row.getDouble(2), Instant.ofEpochSecond(row.getLong(3))))
                }
            }
        }

    // endregion
    // region Sync state

    suspend fun readSyncState(): SyncState = read(::fetchSyncState)

    private fun fetchSyncState(db: SQLiteDatabase): SyncState =
        db.rawQuery("SELECT last_success_at, last_attempt_at, last_failure, consecutive_failures FROM sync_state", null).use { row ->
            if (!row.moveToFirst()) return SyncState()
            SyncState(
                lastSuccessAt = row.instantOrNull(0),
                lastAttemptAt = row.instantOrNull(1),
                lastFailure = row.getString(2)?.let { name -> SyncFailure.entries.firstOrNull { it.name == name } },
                consecutiveFailures = row.getInt(3),
            )
        }

    suspend fun recordSync(at: Instant, failure: SyncFailure?) {
        write({ savedSyncState.value = it }) { db ->
            if (failure != null) {
                db.execSQL(
                    "UPDATE sync_state SET last_attempt_at = ?, last_failure = ?, consecutive_failures = consecutive_failures + 1",
                    arrayOf<Any>(at.epochSecond, failure.name),
                )
            } else {
                db.execSQL(
                    "UPDATE sync_state SET last_attempt_at = ?, last_success_at = ?, last_failure = NULL, consecutive_failures = 0",
                    arrayOf<Any>(at.epochSecond, at.epochSecond),
                )
            }
            fetchSyncState(db)
        }
    }

    // endregion
    // region Position

    suspend fun readPosition(): StoredPosition? = read(::fetchPosition)

    private fun fetchPosition(db: SQLiteDatabase): StoredPosition? =
        db.rawQuery("SELECT latitude, longitude, recorded_at FROM last_position", null).use { row ->
            if (!row.moveToFirst()) return null
            StoredPosition(Coordinate(row.getDouble(0), row.getDouble(1)), Instant.ofEpochSecond(row.getLong(2)))
        }

    suspend fun savePosition(position: StoredPosition) = write { db ->
        db.execSQL(
            "INSERT OR REPLACE INTO last_position VALUES (1, ?, ?, ?)",
            arrayOf<Any>(position.coordinate.latitude, position.coordinate.longitude, position.recordedAt.epochSecond),
        )
    }

    suspend fun clearPosition() = write { db -> db.execSQL("DELETE FROM last_position") }

    // endregion

    private suspend fun <T> read(block: (SQLiteDatabase) -> T): T = withContext(Dispatchers.IO) { block(helper.readableDatabase) }

    /** [onSaved] runs after the transaction, still in the order of the writes. */
    private suspend fun <T> write(onSaved: (T) -> Unit = {}, block: (SQLiteDatabase) -> T) = withContext(Dispatchers.IO) {
        writing.withLock {
            val db = helper.writableDatabase
            db.beginTransaction()
            val result = try {
                block(db).also { db.setTransactionSuccessful() }
            } finally {
                db.endTransaction()
            }
            onSaved(result)
        }
    }

    private class Helper(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, 3) {
        init { setWriteAheadLoggingEnabled(name != null) }

        override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

        override fun onCreate(db: SQLiteDatabase) {
            // Hours are packed per point: opening the app reads a few hundred rows instead of tens of thousands.
            listOf(
                """
                CREATE TABLE forecast_area (
                    id TEXT PRIMARY KEY NOT NULL,
                    center_latitude REAL NOT NULL,
                    center_longitude REAL NOT NULL,
                    side INTEGER NOT NULL,
                    hours INTEGER NOT NULL,
                    run_at INTEGER NOT NULL,
                    downloaded_at INTEGER NOT NULL
                )
                """,
                """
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
                )
                """,
                """
                CREATE TABLE sync_state (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    last_success_at INTEGER,
                    last_attempt_at INTEGER,
                    last_failure TEXT,
                    consecutive_failures INTEGER NOT NULL DEFAULT 0
                )
                """,
                "INSERT INTO sync_state (id) VALUES (1)",
                """
                CREATE TABLE last_position (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    latitude REAL NOT NULL,
                    longitude REAL NOT NULL,
                    recorded_at INTEGER NOT NULL
                )
                """,
            ).forEach { db.execSQL(it.trimIndent()) }
            createGauges(db)
            addTemperature(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createGauges(db)
            if (oldVersion < 3) addTemperature(db)
        }

        /** Null until the temperature is downloaded. */
        private fun addTemperature(db: SQLiteDatabase) = db.execSQL("ALTER TABLE forecast_point ADD COLUMN temperature BLOB")

        private fun createGauges(db: SQLiteDatabase) = db.execSQL(
            "CREATE TABLE gauge (latitude REAL NOT NULL, longitude REAL NOT NULL, rain REAL NOT NULL, measured_at INTEGER NOT NULL)",
        )
    }
}

private fun Cursor.instantOrNull(column: Int): Instant? = if (isNull(column)) null else Instant.ofEpochSecond(getLong(column))

/** Values as 64-bit numbers in a row. A missing value is stored as "not a number". */
private fun pack(series: Series): ByteArray =
    ByteBuffer.allocate(series.size * 8).order(ByteOrder.LITTLE_ENDIAN).apply { asDoubleBuffer().put(series.toArray()) }.array()

private fun unpack(bytes: ByteArray): Series =
    Series(DoubleArray(bytes.size / 8).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().get(it) })
