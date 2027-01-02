package io.simplestcode.sailweather.core

import android.database.sqlite.SQLiteException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

sealed interface SyncOutcome {
    data object Downloaded : SyncOutcome
    data object AlreadyUpToDate : SyncOutcome
    data class Failed(val failure: SyncFailure) : SyncOutcome
}

/** Brings the saved forecast up to date. Never runs twice at the same time. */
class SyncEngine(
    private val database: AppDatabase,
    private val provider: WeatherProvider,
    private val now: () -> Instant = Instant::now,
) {
    /** Its own scope: a caller that goes away does not stop a download halfway. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var running: Deferred<SyncOutcome>? = null

    /** Callers that arrive while a sync is running share its result. */
    suspend fun sync(center: Coordinate, policy: NetworkPolicy): SyncOutcome {
        val task = synchronized(this) {
            running?.takeIf { it.isActive } ?: scope.async { perform(center, policy) }.also { running = it }
        }
        return task.await()
    }

    private suspend fun perform(center: Coordinate, policy: NetworkPolicy): SyncOutcome {
        return try {
            val downloaded = update(center, policy)
            updateGauges(center, policy)
            database.recordSync(now(), null)
            if (downloaded) SyncOutcome.Downloaded else SyncOutcome.AlreadyUpToDate
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val failure = (error as? SyncException)?.failure ?: SyncFailure.STORAGE
            // When even this cannot be saved, the caller still gets the failure.
            try {
                database.recordSync(now(), failure)
            } catch (_: SQLiteException) {
            }
            SyncOutcome.Failed(failure)
        }
    }

    private suspend fun update(center: Coordinate, policy: NetworkPolicy): Boolean {
        val saved = database.readForecast()
        val run = provider.latestRun(policy)
        if (saved != null && saved.grid.center.distanceTo(center) < ForecastGrid.RECENTER_DISTANCE && saved.run >= run.initializedAt) {
            // Saved by an older version of the app, or the temperature failed the last time.
            if (saved.temperature == null && saved.run == run.initializedAt) {
                temperature(saved.grid, run, policy)?.let { database.replaceForecast(saved.copy(temperature = it)) }
            }
            return false
        }

        val grid = ForecastGrid(center)
        if (TileId.holding(grid.latitudeTenths, grid.longitudeTenths) !in run.tiles) throw SyncException(SyncFailure.OUTSIDE_COVERAGE)
        val forecast = coroutineScope {
            val temperature = async { temperature(grid, run, policy) }
            val tiles = AreaForecast.tilesFor(grid).filter { it in run.tiles }.map { id -> async { id to provider.tile(id, run, policy) } }.awaitAll().toMap()
            AreaForecast.build(grid, run, tiles, now()).copy(temperature = temperature.await())
        }
        database.replaceForecast(forecast)
        return true
    }

    /** An extra: null when it cannot be read, and the next sync tries again. */
    private suspend fun temperature(grid: ForecastGrid, run: PublishedRun, policy: NetworkPolicy): List<Series>? = try {
        val tiles = coroutineScope {
            AreaForecast.tilesFor(grid).filter { it in run.tiles }.map { id -> async { id to provider.temperature(id, run, policy) } }.awaitAll().toMap()
        }
        AreaForecast.temperatureFor(grid, run, tiles)
    } catch (_: SyncException) {
        null
    }

    /** An extra: without it the forecast is still complete, and the saved values stop being used by their age. */
    private suspend fun updateGauges(center: Coordinate, policy: NetworkPolicy) {
        val source = RainSource.of(center) ?: return
        try {
            database.replaceGauges(provider.gauges(source, policy).filter { it.coordinate.distanceTo(center) <= MeasuredRain.KEPT_REACH })
        } catch (_: SyncException) {
        }
    }
}

/** When to try again. */
object SyncSchedule {
    private val RETRY_MINUTES = longArrayOf(1, 2, 5, 15, 30)

    fun nextSync(after: SyncState, interval: Duration): Instant {
        if (after.consecutiveFailures > 0 && after.lastAttemptAt != null) {
            val step = minOf(after.consecutiveFailures, RETRY_MINUTES.size) - 1
            return after.lastAttemptAt.plus(minOf(Duration.ofMinutes(RETRY_MINUTES[step]), interval))
        }
        return after.lastSuccessAt?.plus(interval) ?: Instant.EPOCH
    }
}

/** How to describe the state of the data. */
enum class SyncStatus {
    SYNCING, UP_TO_DATE, OUTDATED, OFFLINE, FAILED, NEVER;

    companion object {
        val STALE_RUN_AGE: Duration = Duration.ofHours(18)

        fun of(state: SyncState, forecast: AreaForecast?, isSyncing: Boolean, isOnline: Boolean, interval: Duration, now: Instant): SyncStatus {
            if (isSyncing) return SYNCING
            if (!isOnline || state.lastFailure == SyncFailure.OFFLINE) return OFFLINE
            if (state.lastFailure != null) return FAILED
            if (state.lastSuccessAt == null || forecast == null) return NEVER
            // Grace of half an interval, so the label does not flicker while the next sync is due.
            val late = Duration.between(state.lastSuccessAt, now) > interval.multipliedBy(3).dividedBy(2)
            return if (late || forecast.isStale(now)) OUTDATED else UP_TO_DATE
        }
    }
}
