package io.simplestcode.sailweather.core

import java.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncTest {
    private val database = AppDatabase(RuntimeEnvironment.getApplication(), null)
    private val clock = TestClock(date("2026-12-26T15:30:00Z"))
    private val provider = FakeWeatherProvider(FakeWeatherProvider.Scenario.OK) { clock.now }
    private val engine = SyncEngine(database, provider) { clock.now }

    @After fun close() = database.close()

    private suspend fun sync(at: Coordinate = ilhaGrande) = engine.sync(at, NetworkPolicy.AUTOMATIC)

    @Test fun forecastSurvivesTheDatabase() = runBlocking {
        val forecast = makeForecast(clock.now)
        database.replaceForecast(forecast)
        assertEquals(forecast, database.readForecast())
        assertEquals(forecast, database.forecast.value)
    }

    @Test fun downloadsOnceAndThenOnlyChecks() = runBlocking {
        assertEquals(SyncOutcome.Downloaded, sync())
        assertEquals(4, provider.downloads)
        val first = database.readForecast()
        clock.advance(hours = 1)
        assertEquals(SyncOutcome.AlreadyUpToDate, sync())
        assertEquals(4, provider.downloads)
        assertEquals(first, database.readForecast())
        // Confirming that there is nothing new counts as a successful sync.
        assertEquals(clock.now, database.readSyncState().lastSuccessAt)
    }

    @Test fun downloadsWhenANewRunIsOut() = runBlocking {
        assertEquals(SyncOutcome.Downloaded, sync())
        provider.publishNewRun()
        assertEquals(SyncOutcome.Downloaded, sync())
    }

    @Test fun downloadsAgainAfterMovingFarFromTheCentre() = runBlocking {
        assertEquals(SyncOutcome.Downloaded, sync())
        assertEquals(SyncOutcome.AlreadyUpToDate, sync(Coordinate(-23.3, -44.25)))
        val far = Coordinate(-23.4, -44.25)
        assertEquals(SyncOutcome.Downloaded, sync(far))
        assertEquals(ForecastGrid(far), database.readForecast()?.grid)
    }

    @Test fun failureKeepsTheSavedForecast() = runBlocking {
        val failures = listOf(
            FakeWeatherProvider.Scenario.OFFLINE to SyncFailure.OFFLINE,
            FakeWeatherProvider.Scenario.DROP_MIDWAY to SyncFailure.OFFLINE,
            FakeWeatherProvider.Scenario.INVALID to SyncFailure.INVALID_DATA,
        )
        assertEquals(SyncOutcome.Downloaded, sync())
        for ((scenario, failure) in failures) {
            val saved = database.readForecast()
            val success = database.readSyncState().lastSuccessAt
            clock.advance(hours = 2)
            provider.publishNewRun()
            provider.scenario = scenario
            assertEquals(SyncOutcome.Failed(failure), sync())
            assertEquals(saved, database.readForecast())
            val state = database.readSyncState()
            assertEquals(SyncState(success, clock.now, failure, 1), state)
            assertEquals(state, database.syncState.value)
            // The fake runs come every 6 hours, so the clock follows them.
            clock.advance(hours = 4)
            provider.scenario = FakeWeatherProvider.Scenario.OK
            assertEquals(SyncOutcome.Downloaded, sync())
            assertEquals(0, database.readSyncState().consecutiveFailures)
        }
    }

    @Test fun placeWithoutPublishedForecastIsExplained() = runBlocking {
        assertEquals(SyncOutcome.Downloaded, sync())
        val saved = database.readForecast()
        assertEquals(SyncOutcome.Failed(SyncFailure.OUTSIDE_COVERAGE), sync(Coordinate(10.0, 100.0)))
        assertEquals(saved, database.readForecast())
    }

    /** A server that stopped publishing must not be downloaded from again and again. */
    @Test fun sameRunIsNotDownloadedTwice() = runBlocking {
        assertEquals(SyncOutcome.Downloaded, sync())
        clock.advance(hours = 60)
        assertEquals(SyncOutcome.AlreadyUpToDate, sync())
    }

    @Test fun simultaneousSyncsShareOneDownload() = runBlocking {
        val outcomes = List(3) { async(Dispatchers.Default) { sync() } }.awaitAll()
        assertTrue(SyncOutcome.Downloaded in outcomes)
        assertTrue(outcomes.all { it == SyncOutcome.Downloaded || it == SyncOutcome.AlreadyUpToDate })
        assertEquals(4, provider.downloads)
    }

    @Test fun retriesWaitLongerEachTime() {
        val hour = Duration.ofHours(1)
        assertTrue(SyncSchedule.nextSync(SyncState(), hour) < clock.now)
        val state = SyncState(lastSuccessAt = clock.now, lastAttemptAt = clock.now)
        assertEquals(clock.now.plus(hour), SyncSchedule.nextSync(state, hour))
        val waits = (1..7).map { Duration.between(clock.now, SyncSchedule.nextSync(state.copy(consecutiveFailures = it), hour)).toMinutes() }
        assertEquals(listOf<Long>(1, 2, 5, 15, 30, 30, 30), waits)
    }

    @Test fun statusTellsOldDataApart() = runBlocking {
        val forecast = makeForecast(clock.now)
        fun status(state: SyncState, forecast: AreaForecast? = null, syncing: Boolean = false, online: Boolean = true, after: Long = 0) =
            SyncStatus.of(state, forecast, syncing, online, Duration.ofHours(1), clock.now.plus(Duration.ofHours(after)))
        assertEquals(SyncStatus.NEVER, status(SyncState()))
        val synced = SyncState(lastSuccessAt = clock.now)
        assertEquals(SyncStatus.UP_TO_DATE, status(synced, forecast))
        assertEquals(SyncStatus.SYNCING, status(synced, forecast, syncing = true))
        assertEquals(SyncStatus.OFFLINE, status(synced, forecast, online = false))
        assertEquals(SyncStatus.OUTDATED, status(synced, forecast, after = 2))
        // Just synced, but the run itself is old.
        val later = SyncState(lastSuccessAt = clock.now.plus(Duration.ofHours(12)))
        assertEquals(SyncStatus.OUTDATED, status(later, forecast, after = 12))
        assertEquals(SyncStatus.FAILED, status(later.copy(lastFailure = SyncFailure.INVALID_DATA), forecast))
    }

    @Test fun positionIsSaved() = runBlocking {
        assertNull(database.readPosition())
        val position = StoredPosition(ilhaGrande, clock.now)
        database.savePosition(position)
        assertEquals(position, database.readPosition())
        database.clearPosition()
        assertNull(database.readPosition())
    }

    @Test fun savedDataIsThereWhenTheDatabaseOpens() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val forecast = makeForecast(clock.now)
        val position = StoredPosition(ilhaGrande, clock.now)
        AppDatabase(context, "test.sqlite").run {
            replaceForecast(forecast)
            savePosition(position)
            recordSync(clock.now, null)
            close()
        }
        lateinit var reopened: AppDatabase
        val elapsed = measureTime { reopened = AppDatabase(context, "test.sqlite") }
        println("MEASURE open and read the saved area on the computer: $elapsed")
        assertEquals(forecast, reopened.forecast.value)
        assertEquals(position, reopened.lastPosition)
        assertEquals(clock.now, reopened.syncState.value.lastSuccessAt)
        reopened.close()
        // Only catches a disaster.
        assertTrue(elapsed < 1000.milliseconds)
    }
}
