package io.simplestcode.sailweather.core

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GaugeTest {
    private val clock = TestClock(date("2026-12-27T22:23:00Z"))
    private val angra = Coordinate(-23.0, -44.3)
    private val database = AppDatabase(RuntimeEnvironment.getApplication(), null)
    private val provider = FakeWeatherProvider(FakeWeatherProvider.Scenario.OK) { clock.now }
    private val engine = SyncEngine(database, provider) { clock.now }

    @After fun close() = database.close()

    private fun gauge(milesSouth: Double, rain: Double, minutesAgo: Long = 10) =
        Gauge(Coordinate(angra.latitude - milesSouth / 60, angra.longitude), rain, clock.now.minusSeconds(minutesAgo * 60))

    private fun near(vararg gauges: Gauge) = MeasuredRain.near(gauges.toList(), angra, clock.now)

    @Test fun theClosestGaugeDecidesAlone() {
        val wet = gauge(1.0, 7.5)
        assertEquals(wet, near(gauge(4.0, 31.9), wet))
        assertNull(near(gauge(1.0, 0.0), gauge(4.0, 31.9)))
    }

    @Test fun farOldAndDryGaugesLeaveTheForecast() {
        assertNull(near())
        assertNull(near(gauge(5.1, 7.5)))
        assertNull(near(gauge(1.0, 0.1)))
        assertNull(near(gauge(1.0, 7.5, minutesAgo = 61)))
        assertEquals(7.5, near(gauge(4.9, 7.5, minutesAgo = 59))!!.rain, 0.0)
    }

    @Test fun readsThePublishedFile() {
        val gauges = TileParser.gauges("""{"source":"x","gauges":[[-23.001,-44.224,31.7,1798409400]]}""".toByteArray())
        assertEquals(listOf(Gauge(Coordinate(-23.001, -44.224), 31.7, date("2026-12-27T22:10:00Z"))), gauges)
        assertInvalid { TileParser.gauges("""{"gauges":[[-23.0,-44.2,-1,1798409400]]}""".toByteArray()) }
        assertInvalid { TileParser.gauges("""{"gauges":[[-23.0]]}""".toByteArray()) }
        assertInvalid { TileParser.gauges("<html>".toByteArray()) }
    }

    @Test fun syncKeepsTheGaugesAround() = runBlocking {
        val around = gauge(1.0, 7.5)
        provider.measured = listOf(around, gauge(70.0, 3.0))
        engine.sync(angra, NetworkPolicy.AUTOMATIC)
        assertEquals(listOf(around), database.readGauges())
        assertEquals(listOf(around), database.gauges.value)
        // They change without a new run too.
        val later = around.copy(rain = 2.0)
        provider.measured = listOf(later)
        assertEquals(SyncOutcome.AlreadyUpToDate, engine.sync(angra, NetworkPolicy.AUTOMATIC))
        assertEquals(listOf(later), database.readGauges())
    }

    @Test fun eachCoastHasItsFile() {
        val places = listOf(angra, Coordinate(37.8, -122.5), Coordinate(29.3, -94.7), Coordinate(41.4, -71.3), Coordinate(43.3, 5.3))
        assertEquals(listOf(RainSource.BRAZIL, RainSource.US_WEST, RainSource.US_CENTRAL, RainSource.US_EAST, null), places.map(RainSource::of))
    }
}
