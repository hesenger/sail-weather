package io.simplestcode.sailweather.core

import java.io.File
import java.time.Duration
import java.time.Instant

val ilhaGrande = Coordinate(-23.1, -44.25)

fun date(text: String): Instant = Instant.parse(text)

fun fixture(name: String): ByteArray = File(System.getProperty("fixtures"), name).readBytes()

/** A clock the test moves by hand. */
class TestClock(@Volatile var now: Instant) {
    fun advance(hours: Long) { now = now.plus(Duration.ofHours(hours)) }
}

suspend fun makeForecast(now: Instant, center: Coordinate = ilhaGrande): AreaForecast {
    val provider = FakeWeatherProvider(FakeWeatherProvider.Scenario.OK) { now }
    val grid = ForecastGrid(center)
    val run = provider.latestRun(NetworkPolicy.AUTOMATIC)
    return AreaForecast.build(grid, run, AreaForecast.tilesFor(grid).associateWith { provider.tile(it, run, NetworkPolicy.AUTOMATIC) }, now)
}

fun Series.with(hour: Int, value: Double?) = Series.of(size) { if (it == hour) value else this[it] }

fun <T> List<T>.with(index: Int, change: (T) -> T) = mapIndexed { i, value -> if (i == index) change(value) else value }

fun assertInvalid(block: () -> Unit) = assertRefused(SyncFailure.INVALID_DATA, block)

fun assertRefused(failure: SyncFailure, block: () -> Unit) {
    val error = org.junit.Assert.assertThrows(SyncException::class.java) { block() }
    org.junit.Assert.assertEquals(failure, error.failure)
}
