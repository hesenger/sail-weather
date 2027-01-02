package io.simplestcode.sailweather.core

import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The fixtures are a real index and a real tile (-24-046, Angra dos Reis) of the run of 2026-12-25 18:00 UTC.
 * The expected values were read from the same file by a separate Python decoder.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProviderTest {
    private val angra = TileId(-24, -46)
    private val run = TileParser.run(fixture("index.json"))

    @Test fun readsTheIndex() {
        assertEquals(date("2026-12-25T18:00:00Z"), run.initializedAt)
        assertEquals(73, run.hours)
        assertEquals(417, run.tiles.size)
        assertTrue(angra in run.tiles)
        assertEquals(date("2026-12-28T18:00:00Z"), run.times.last())
    }

    @Test fun readsARealTile() {
        val tile = TileParser.tile(fixture("tile.bin"), angra, run)
        assertEquals(400, tile.wind.size)
        val i = 19 * 20 + 1 // 22.1 S, 45.9 W
        val wind = tile.wind[i]
        assertEquals(4.6368, wind.speed[0]!!, 0.001)
        assertEquals(33.0239, wind.direction[0]!!, 0.001)
        assertNull(wind.gust[0])
        assertNull(wind.rain[0])
        assertEquals(5.4 * 3600 / 1852, wind.gust[1]!!, 0.001)
        assertEquals(0.2, wind.rain[1]!!, 0.0)
        assertEquals(315.0, wind.direction[30]!!, 0.001)
        assertEquals(Series.missing(73), tile.waves[i].height)
        // The south-west corner is open sea.
        assertTrue((0 until 73).all { tile.waves[0].height[it] != null })
    }

    /** The same tile in the run of 2027-01-02 06:00 UTC. */
    @Test fun readsARealTemperature() {
        val later = PublishedRun(date("2027-01-02T06:00:00Z"), 73, setOf(angra))
        val values = TileParser.temperature(fixture("air.bin"), angra, later)
        assertEquals(400, values.size)
        val point = values[19 * 20 + 1] // 22.1 S, 45.9 W
        assertEquals(listOf(20.0, 28.0, 18.5), listOf(point[0], point[9], point[72]))
        // Each file is only read as what it is.
        assertInvalid { TileParser.tile(fixture("air.bin"), angra, later) }
        assertInvalid { TileParser.temperature(fixture("tile.bin"), angra, run) }
    }

    @Test fun refusesAnythingElse() {
        val file = fixture("tile.bin")
        assertInvalid { TileParser.tile(file.copyOf(2000), angra, run) }
        assertInvalid { TileParser.tile("<html>".toByteArray(), angra, run) }
        assertInvalid { TileParser.tile(file, TileId(-26, -46), run) }
        assertInvalid { TileParser.tile(file, angra, run.copy(initializedAt = run.initializedAt.plus(Duration.ofHours(6)))) }
        // Damaged in the middle, with the right size at the end.
        assertInvalid { TileParser.tile(file.copyOf().also { it.fill(0x55, 5000, 6000) }, angra, run) }
        assertInvalid { TileParser.run("<html>".toByteArray()) }
        assertInvalid { TileParser.run("""{"run":"yesterday","hours":73,"tiles":["-24-046"]}""".toByteArray()) }
        assertInvalid { TileParser.run("""{"run":"2026-12-25T18:00:00Z","hours":73,"tiles":["nowhere"]}""".toByteArray()) }
    }

    @Test fun tileNames() {
        val names = mapOf("-24-046" to TileId(-24, -46), "+38+002" to TileId(38, 2), "+00-050" to TileId(0, -50), "+24-126" to TileId(24, -126))
        for ((name, id) in names) {
            assertEquals(id, TileId.parse(name))
            assertEquals(name, id.name)
        }
    }

    @Test fun pointsFallInTheRightTile() {
        assertEquals(angra, TileId.holding(-231, -443))
        assertEquals(angra, TileId.holding(-240, -460))
        assertEquals(TileId(-26, -48), TileId.holding(-241, -461))
        assertEquals(TileId(38, 2), TileId.holding(395, 26))
    }

    @Test fun asksForTheRightFile() {
        val path = TileProvider.path(TileId(38, 2), run)
        assertEquals("runs/20261225T1800Z/+38+002.bin", path)
        assertEquals("runs/20261225T1800Z/+38+002-air.bin", TileProvider.path(TileId(38, 2), run, "-air"))
        assertEquals("https://sailweather-data.simplestcode.io/v1/runs/20261225T1800Z/+38+002.bin", TileProvider.url(path).toString())
    }

    @Test fun mapsNetworkErrors() {
        assertEquals(SyncFailure.OFFLINE, TileProvider.failureFor(UnknownHostException()))
        assertEquals(SyncFailure.OFFLINE, TileProvider.failureFor(ConnectException()))
        assertEquals(SyncFailure.OFFLINE, TileProvider.failureFor(SocketException()))
        assertEquals(SyncFailure.TIMEOUT, TileProvider.failureFor(SocketTimeoutException()))
        assertEquals(SyncFailure.SERVER, TileProvider.failureFor(SSLHandshakeException("")))
    }

    @Test fun dataSaverStopsOnlyAutomaticDownloads() {
        val provider = TileProvider { true }
        assertRefused(SyncFailure.LOW_DATA_MODE) { runBlocking { provider.latestRun(NetworkPolicy.AUTOMATIC) } }
    }

    /** Reads the real server. Runs only when asked for: LIVE=1 ./gradlew test */
    @Test fun readsTheServer() = runBlocking {
        assumeTrue("Set LIVE=1 to read the real server", System.getProperty("live") != null)
        for ((name, place) in listOf("Angra" to Coordinate(-23.05, -44.32), "Miami" to Coordinate(25.7, -80.1), "Mallorca" to Coordinate(39.5, 2.6))) {
            val database = AppDatabase(RuntimeEnvironment.getApplication(), null)
            val engine = SyncEngine(database, TileProvider())
            assertEquals(SyncOutcome.Downloaded, engine.sync(place, NetworkPolicy.AUTOMATIC))
            assertEquals(SyncOutcome.AlreadyUpToDate, engine.sync(place, NetworkPolicy.AUTOMATIC))
            val hour = database.readForecast()!!.hours(place, Instant.now()).first()
            assertNotNull(hour.windSpeed)
            assertNotNull(hour.windGust)
            assertNotNull(hour.rain)
            assertNotNull(hour.waveHeight)
            assertNotNull(hour.temperature)
            println("LIVE $name $hour")
            database.close()
        }
    }
}
