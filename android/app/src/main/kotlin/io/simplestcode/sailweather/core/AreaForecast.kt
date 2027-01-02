package io.simplestcode.sailweather.core

import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.max

/** A complete, validated forecast for the area around the boat. It is stored and replaced as a whole. */
data class AreaForecast(
    val id: UUID,
    val grid: ForecastGrid,
    /** When the weather model started this run. */
    val run: Instant,
    val downloadedAt: Instant,
    val times: List<Instant>,
    /** One series per grid point, in grid order. */
    val wind: List<WindSeries>,
    val waves: List<WaveSeries>,
    /** Degrees Celsius. Null until it is downloaded: it comes in files of its own, and the rest does not wait for it. */
    val temperature: List<Series>? = null,
) {
    fun isStale(now: Instant): Boolean = Duration.between(run, now) > SyncStatus.STALE_RUN_AGE

    /** Hours from the one that contains [now] onwards. Empty outside the area or after the forecast ends. */
    fun hours(at: Coordinate, now: Instant): List<HourForecast> {
        val neighbors = grid.neighborsOf(at) ?: return emptyList()
        val first = times.firstOrNull() ?: return emptyList()
        val start = max(0L, Math.floorDiv(Duration.between(first, now).toMillis(), 3_600_000L))
        if (start >= times.size) return emptyList()

        // Waves: blend only when all four corners are at sea, otherwise use the nearest corner that is.
        val seaCorners = neighbors.filter { corner -> waves[corner.index].height.let { h -> (0 until h.size).any { h[it] != null } } }
        val waveCorners = if (seaCorners.size == neighbors.size) neighbors
        else seaCorners.maxByOrNull { it.weight }?.let { listOf(it.copy(weight = 1.0)) }.orEmpty()

        return (start.toInt() until times.size).map { i ->
            // Gust and rain at time t describe the period ending at t, so this hour's values are at i + 1.
            val end = i + 1
            HourForecast(
                start = times[i],
                windSpeed = blend(neighbors) { wind[it].speed[i] },
                windGust = if (end < times.size) blend(neighbors) { wind[it].gust[end] } else null,
                windDirection = blendDirection(neighbors, { wind[it].direction[i] }, { wind[it].speed[i] }),
                rain = if (end < times.size) blend(neighbors) { wind[it].rain[end] } else null,
                waveHeight = blend(waveCorners) { waves[it].height[i] },
                waveDirection = blendDirection(waveCorners, { waves[it].direction[i] }, { waves[it].height[i] }),
                wavePeriod = blend(waveCorners) { waves[it].period[i] },
                temperature = temperature?.let { series -> blend(neighbors) { series[it][i] } },
            )
        }
    }

    private inline fun blend(corners: List<ForecastGrid.Neighbor>, value: (Int) -> Double?): Double? {
        if (corners.isEmpty()) return null
        var sum = 0.0
        for ((index, weight) in corners) {
            if (weight <= 0) continue
            sum += (value(index) ?: return null) * weight
        }
        return sum
    }

    private inline fun blendDirection(
        corners: List<ForecastGrid.Neighbor>, direction: (Int) -> Double?, strength: (Int) -> Double?,
    ): Double? {
        if (corners.isEmpty()) return null
        val values = mutableListOf<Angle.Weighted>()
        for ((index, weight) in corners) {
            if (weight <= 0) continue
            val s = strength(index) ?: return null
            if (s == 0.0) continue // A calm has no direction.
            values += Angle.Weighted(direction(index) ?: return null, weight * max(s, 0.01))
        }
        return Angle.mean(values)
    }

    companion object {
        /** The tiles that hold the points of a grid. */
        fun tilesFor(grid: ForecastGrid): Set<TileId> {
            val last = grid.side - 1
            // Tiles are larger than the grid step, and a grid never spans three of them.
            return listOf(0 to 0, 0 to last, last to 0, last to last).mapTo(mutableSetOf()) { (row, column) ->
                TileId.holding(grid.latitudeTenths(row), grid.longitudeTenths(column))
            }
        }

        /**
         * Cuts the area out of its tiles. Points in tiles that are not published stay without data.
         * Refuses the forecast unless every published point has a complete and plausible one.
         */
        fun build(grid: ForecastGrid, run: PublishedRun, tiles: Map<TileId, ForecastTile>, downloadedAt: Instant): AreaForecast {
            val times = run.times
            val hours = times.size
            valid(hours >= 48 && run.initializedAt <= downloadedAt && times[hours - 1] > downloadedAt)
            val none = Series.missing(hours)
            val wind = ArrayList<WindSeries>(grid.side * grid.side)
            val waves = ArrayList<WaveSeries>(grid.side * grid.side)
            for (row in 0 until grid.side) {
                for (column in 0 until grid.side) {
                    val latitude = grid.latitudeTenths(row)
                    val longitude = grid.longitudeTenths(column)
                    val id = TileId.holding(latitude, longitude)
                    val tile = tiles[id]
                    if (tile == null) {
                        valid(id !in run.tiles)
                        wind += WindSeries(none, none, none, none)
                        waves += WaveSeries(none, none, none)
                        continue
                    }
                    val i = (latitude - id.south * 10) * TileId.SIDE + longitude - id.west * 10
                    check(tile.wind[i], hours)
                    check(tile.waves[i], hours)
                    wind += tile.wind[i]
                    waves += tile.waves[i]
                }
            }
            return AreaForecast(UUID.randomUUID(), grid, run.initializedAt, downloadedAt, times, wind, waves)
        }

        /** The temperature at each point of the grid, cut out of its tiles with the same rules. */
        fun temperatureFor(grid: ForecastGrid, run: PublishedRun, tiles: Map<TileId, List<Series>>): List<Series> =
            List(grid.side * grid.side) {
                val latitude = grid.latitudeTenths(it / grid.side)
                val longitude = grid.longitudeTenths(it % grid.side)
                val id = TileId.holding(latitude, longitude)
                val tile = tiles[id]
                if (tile == null) {
                    valid(id !in run.tiles)
                    Series.missing(run.hours)
                } else {
                    tile[(latitude - id.south * 10) * TileId.SIDE + longitude - id.west * 10].also { values ->
                        valid(values.size == run.hours && (0 until run.hours).all { hour -> values[hour].let { v -> v != null && v in -60.0..60.0 } })
                    }
                }
            }

        private fun check(wind: WindSeries, hours: Int) {
            check(wind.speed, hours, 200.0, required = true)
            check(wind.gust, hours, 250.0, required = true, exceptFirst = true)
            check(wind.rain, hours, 500.0, required = true, exceptFirst = true)
            check(wind.direction, hours, 360.0, required = false)
            valid((0 until hours).all { wind.direction[it] != null || wind.speed[it] == 0.0 })
        }

        /** Points on land have no waves, so wave values may be missing. */
        private fun check(waves: WaveSeries, hours: Int) {
            check(waves.height, hours, 40.0, required = false)
            check(waves.direction, hours, 360.0, required = false)
            check(waves.period, hours, 60.0, required = false)
        }

        private fun check(values: Series, hours: Int, limit: Double, required: Boolean, exceptFirst: Boolean = false) {
            valid(values.size == hours)
            for (i in 0 until hours) {
                val value = values[i]
                valid(if (value == null) !required || exceptFirst && i == 0 else value in 0.0..limit)
            }
        }
    }
}

internal fun valid(condition: Boolean) {
    if (!condition) throw SyncException(SyncFailure.INVALID_DATA)
}

/** One hour on screen. [start] 14:00 means the hour from 14:00 to 15:00. */
data class HourForecast(
    val start: Instant,
    val windSpeed: Double? = null,
    val windGust: Double? = null,
    val windDirection: Double? = null,
    val rain: Double? = null,
    val waveHeight: Double? = null,
    val waveDirection: Double? = null,
    val wavePeriod: Double? = null,
    /** Degrees Celsius. */
    val temperature: Double? = null,
)
