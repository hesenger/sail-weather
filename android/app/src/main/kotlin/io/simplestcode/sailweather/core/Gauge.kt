package io.simplestcode.sailweather.core

import java.time.Duration
import java.time.Instant

/** Rain measured at a place, by a gauge or by weather radars. */
data class Gauge(
    val coordinate: Coordinate,
    /** Millimetres in the last hour. */
    val rain: Double,
    val measuredAt: Instant,
)

/** The published files of measured rain. Each one has a whole coast. */
enum class RainSource(val file: String, val isRadar: Boolean) {
    BRAZIL("rain.json", false),
    US_WEST("rain-us-west.json", true),
    US_CENTRAL("rain-us-central.json", true),
    US_EAST("rain-us-east.json", true);

    companion object {
        /** Null where nothing is measured, so nothing is downloaded. */
        fun of(place: Coordinate): RainSource? = when {
            place.latitude in -34.0..6.0 && place.longitude in -54.0..-32.0 -> BRAZIL
            place.latitude !in 24.0..50.0 || place.longitude !in -126.0..-66.0 -> null
            place.longitude < -107 -> US_WEST
            place.longitude < -82 -> US_CENTRAL
            else -> US_EAST
        }
    }
}

object MeasuredRain {
    /** Nautical miles. Showers are small, so a gauge farther away tells little about this place. */
    const val REACH = 5.0

    /** Gauges kept on the device, so that a boat that moves still has them. */
    const val KEPT_REACH = 60.0
    private val validity: Duration = Duration.ofMinutes(60)

    /** Less than one tick of the gauge is not rain. */
    const val THRESHOLD = 0.2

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
