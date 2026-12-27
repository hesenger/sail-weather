package io.simplestcode.sailweather.core

import java.time.Duration
import java.time.Instant

/** Rain measured by a gauge on land. Times are of the last value it sent. */
data class Gauge(
    val coordinate: Coordinate,
    /** Millimetres in the last hour. */
    val rain: Double,
    val measuredAt: Instant,
)

object MeasuredRain {
    /** Nautical miles. Showers are small, so a gauge farther away tells little about this place. */
    const val REACH = 5.0

    /** Gauges kept on the device, so that a boat that moves still has them. */
    const val KEPT_REACH = 60.0
    private val validity: Duration = Duration.ofMinutes(60)

    /** From this amount on, an hour is shown as wet. */
    const val THRESHOLD = 0.2

    /** The gauges are in Brazil. */
    fun covers(place: Coordinate) = place.latitude in -34.0..6.0 && place.longitude in -54.0..-32.0

    /**
     * The closest gauge, when it measured rain in the last hour. The closest one decides alone: rain at a farther one
     * is not rain here. A dry gauge says nothing, because it may rain between two of them, so the forecast stays.
     */
    fun near(gauges: List<Gauge>, place: Coordinate, now: Instant): Gauge? {
        val closest = gauges.minByOrNull { it.coordinate.distanceTo(place) } ?: return null
        val isValid = closest.rain >= THRESHOLD && closest.coordinate.distanceTo(place) <= REACH &&
            Duration.between(closest.measuredAt, now) <= validity
        return closest.takeIf { isValid }
    }
}
