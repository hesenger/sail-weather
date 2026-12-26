package io.simplestcode.sailweather.core

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastTest {
    private val now = date("2026-12-26T17:20:00Z") // 14:20 in São Paulo
    private val forecast = runBlocking { makeForecast(now) }

    @Test fun hoursStartAtTheCurrentHour() {
        val hours = forecast.hours(ilhaGrande, now)
        assertEquals(date("2026-12-26T17:00:00Z"), hours.first().start)
        assertEquals(66, hours.size) // The run started 7 hours ago and has 73 times.
    }

    /** The files give rain for the hour that ends at each time. */
    @Test fun rainBelongsToTheHourItFallsIn() {
        val hours = forecast.hours(ilhaGrande, now)
        // The fake has rain in the values stamped 17:00 to 19:00 local, so it falls from 16:00 to 19:00.
        val wet = hours.take(12).filter { (it.rain ?: 0.0) > 0 }.map { it.start }
        assertEquals(listOf(date("2026-12-26T19:00:00Z"), date("2026-12-26T20:00:00Z"), date("2026-12-26T21:00:00Z")), wet)
        assertNull(hours.last().rain)
        assertNotNull(hours.last().windSpeed)
    }

    @Test fun landHasNoWavesInsteadOfZero() {
        val inland = forecast.hours(Coordinate(-22.5, -44.25), now).first()
        assertNull(inland.waveHeight)
        assertNotNull(inland.windSpeed)
        assertNotNull(forecast.hours(ilhaGrande, now).first().waveHeight)
    }

    @Test fun coastUsesTheNearestSeaPointWithoutBlendingLand() {
        // Between a sea row and a land row.
        val hour = forecast.hours(Coordinate(-22.96, -44.25), now).first()
        assertEquals(forecast.waves[11 * 21 + 10].height[7]!!, hour.waveHeight!!, 0.0)
    }

    @Test fun nothingOutsideTheAreaOrAfterTheEnd() {
        assertTrue(forecast.hours(Coordinate(-25.0, -44.0), now).isEmpty())
        assertTrue(forecast.hours(ilhaGrande, now.plus(Duration.ofHours(80))).isEmpty())
    }

    @Test fun refusesIncompleteForecasts() = runBlocking {
        val provider = FakeWeatherProvider(FakeWeatherProvider.Scenario.OK) { now }
        val grid = ForecastGrid(ilhaGrande)
        val run = provider.latestRun(NetworkPolicy.AUTOMATIC)
        val id = TileId(-24, -46)
        val good = AreaForecast.tilesFor(grid).associateWith { provider.tile(it, run, NetworkPolicy.AUTOMATIC) }
        val point = 9 * 20 + 17 // 23.1 S, 44.3 W
        fun build(at: Instant = now, change: (WindSeries) -> WindSeries = { it }) {
            val tiles = good + (id to good.getValue(id).let { it.copy(wind = it.wind.with(point, change)) })
            AreaForecast.build(grid, run, tiles, at)
        }
        build()
        assertInvalid { AreaForecast.build(grid, run, good - id, now) }
        assertInvalid { build { it.copy(speed = it.speed.with(20, null)) } }
        assertInvalid { build { it.copy(gust = it.gust.with(1, null)) } }
        assertInvalid { build { it.copy(direction = it.direction.with(20, null)) } }
        assertInvalid { build { it.copy(speed = it.speed.with(20, 999.0)) } }
        assertInvalid { build { it.copy(rain = Series.of(72) { 0.0 }) } }
        assertInvalid { build(at = now.plus(Duration.ofHours(80))) }
    }

    /** Tiles far inland or offshore are not published. Their points have no data, and the rest still works. */
    @Test fun unpublishedTilesStayWithoutData() = runBlocking {
        val provider = FakeWeatherProvider(FakeWeatherProvider.Scenario.OK) { now }
        val grid = ForecastGrid(ilhaGrande)
        val sea = TileId(-26, -46)
        val run = provider.latestRun(NetworkPolicy.AUTOMATIC).let { it.copy(tiles = it.tiles - sea) }
        val tiles = (AreaForecast.tilesFor(grid) - sea).associateWith { provider.tile(it, run, NetworkPolicy.AUTOMATIC) }
        val forecast = AreaForecast.build(grid, run, tiles, now)
        assertNotNull(forecast.hours(ilhaGrande, now).first().windSpeed)
        assertNull(forecast.hours(Coordinate(-24.05, -44.25), now).first().windSpeed)
    }

    @Test fun calmHasNoDirectionAndDoesNotTurnTheWindNorth() {
        fun calmAt(points: List<Int>) = forecast.copy(wind = forecast.wind.mapIndexed { i, wind ->
            if (i in points) wind.copy(speed = wind.speed.with(7, 0.0), direction = wind.direction.with(7, null)) else wind
        })
        val corners = forecast.grid.neighborsOf(ilhaGrande)!!.map { it.index }
        assertEquals(130.0, calmAt(listOf(corners[2])).hours(ilhaGrande, now)[0].windDirection!!, 0.5)
        val calm = calmAt(corners).hours(ilhaGrande, now)[0]
        assertNull(calm.windDirection)
        assertEquals(0.0, calm.windSpeed!!, 0.0)
    }

    @Test fun outlookDescribesTheDay() = runBlocking {
        val morning = date("2026-12-26T11:00:00Z") // 08:00 in São Paulo
        val outlook = Outlook.of(makeForecast(morning).hours(ilhaGrande, morning))
        val wind = outlook.wind as Outlook.Wind.Increases
        assertTrue(wind.to > 14)
        assertEquals(date("2026-12-26T17:00:00Z"), wind.at)
        assertEquals(Outlook.Turn(CompassPoint.SOUTHEAST, date("2026-12-26T14:00:00Z")), outlook.turn)
        assertEquals(Outlook.Rain.Starts(date("2026-12-26T19:00:00Z")), outlook.rain)
    }

    @Test fun outlookSaysNothingWithoutData() {
        val outlook = Outlook.of(List(24) { HourForecast(now.plusSeconds(it * 3600L)) })
        assertEquals(Outlook(), outlook)
        assertNull(Outlook.of(emptyList()).rain)
    }

    @Test fun outlookTurnCrossingNorthIsNotATurn() {
        val hours = listOf(350.0, 10.0, 15.0, 20.0).mapIndexed { i, direction ->
            HourForecast(now.plusSeconds(i * 3600L), windSpeed = 12.0, windDirection = direction, rain = 1.0)
        }
        val outlook = Outlook.of(hours)
        assertNull(outlook.turn)
        assertEquals(Outlook.Wind.Steady, outlook.wind)
        assertEquals(Outlook.Rain.Now(null), outlook.rain)
    }
}
