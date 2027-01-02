package io.simplestcode.sailweather.core

import java.time.Instant
import kotlin.math.abs

/** Hourly values at one point. A missing value is null, never zero. Inside, it is kept as "not a number". */
class Series(private val values: DoubleArray) {
    val size: Int get() = values.size

    operator fun get(hour: Int): Double? = values[hour].takeUnless { it.isNaN() }

    /** For storage: the numbers as they are kept. */
    fun toArray(): DoubleArray = values.copyOf()

    override fun equals(other: Any?) = other is Series && values.contentEquals(other.values)
    override fun hashCode() = values.contentHashCode()
    override fun toString() = values.contentToString()

    companion object {
        fun missing(size: Int) = Series(DoubleArray(size) { Double.NaN })
        fun of(size: Int, value: (Int) -> Double?) = Series(DoubleArray(size) { value(it) ?: Double.NaN })
    }
}

/** Gust and rain describe the hour that ends at the given time, so the first time of a run has none. */
data class WindSeries(
    /** Knots. */
    val speed: Series,
    val gust: Series,
    /** Where the wind comes from. Missing in a complete calm. */
    val direction: Series,
    /** Millimetres. */
    val rain: Series,
)

data class WaveSeries(val height: Series, val direction: Series, val period: Series)

/** What the server has: one model run, cut into tiles. */
data class PublishedRun(val initializedAt: Instant, val hours: Int, val tiles: Set<TileId>) {
    val times: List<Instant> get() = hourlyTimes(initializedAt, hours)
}

internal fun hourlyTimes(start: Instant, hours: Int): List<Instant> = List(hours) { start.plusSeconds(it * 3600L) }

/** A tile of 2 x 2 degrees, named by its south-west corner. */
data class TileId(val south: Int, val west: Int) {
    /** For example `-24-046` or `+38+002`. */
    val name: String get() = pad(south, 2) + pad(west, 3)

    private fun pad(value: Int, width: Int) = (if (value < 0) "-" else "+") + abs(value).toString().padStart(width, '0')

    companion object {
        const val DEGREES = 2

        /** Points per side, one every 0.1 degree. */
        const val SIDE = 20

        /** The tile that holds a point given in tenths of a degree. */
        fun holding(latitudeTenths: Int, longitudeTenths: Int) = TileId(
            Math.floorDiv(latitudeTenths, SIDE) * DEGREES, Math.floorDiv(longitudeTenths, SIDE) * DEGREES,
        )

        fun parse(name: String): TileId? {
            if (name.length != 7) return null
            return TileId(name.take(3).toIntOrNull() ?: return null, name.takeLast(4).toIntOrNull() ?: return null)
        }
    }
}

/** The points of a tile, row by row from its south-west corner. */
data class ForecastTile(val wind: List<WindSeries>, val waves: List<WaveSeries>)

enum class NetworkPolicy {
    /** Respects Data Saver. */
    AUTOMATIC,

    /** Asked for by the user, so it may use the network with Data Saver on. */
    USER_INITIATED,
}

interface WeatherProvider {
    suspend fun latestRun(policy: NetworkPolicy): PublishedRun
    suspend fun tile(id: TileId, run: PublishedRun, policy: NetworkPolicy): ForecastTile

    /** Degrees Celsius at each point of a tile, hour by hour. */
    suspend fun temperature(id: TileId, run: PublishedRun, policy: NetworkPolicy): List<Series>

    /** Rain measured now along a whole coast. */
    suspend fun gauges(source: RainSource, policy: NetworkPolicy): List<Gauge>
}

enum class SyncFailure {
    OFFLINE, LOW_DATA_MODE, TIMEOUT, RATE_LIMITED, SERVER, INVALID_DATA, STORAGE,

    /** The published forecast does not include this place. */
    OUTSIDE_COVERAGE,
}

class SyncException(val failure: SyncFailure, cause: Throwable? = null) : Exception(failure.name, cause)
