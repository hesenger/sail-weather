package io.simplestcode.sailweather.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Halves go away from zero, also for negative numbers, so both sides of the equator round alike. */
internal fun roundHalfAway(value: Double): Long {
    val size = floor(abs(value) + 0.5).toLong()
    return if (value < 0) -size else size
}

data class Coordinate(val latitude: Double, val longitude: Double) {
    /** Great-circle distance in nautical miles. */
    fun distanceTo(other: Coordinate): Double {
        val lat1 = latitude * PI / 180
        val lat2 = other.latitude * PI / 180
        val dLat = lat2 - lat1
        val dLon = (other.longitude - longitude) * PI / 180
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * 3440.065 * asin(min(1.0, sqrt(a)))
    }

    /** Degrees and decimal minutes, for example `23° 06.000' S  044° 15.000' W`. */
    val degreesAndMinutes: String
        get() = format(latitude, 2, "N", "S") + "  " + format(longitude, 3, "E", "W")

    private fun format(value: Double, digits: Int, positive: String, negative: String): String {
        // Work in thousandths of a minute so rounding never shows 60.000'.
        val total = roundHalfAway(abs(value) * 60_000)
        fun pad(number: Long, width: Int) = number.toString().padStart(width, '0')
        val minutes = pad(total % 60_000 / 1000, 2) + "." + pad(total % 1000, 3)
        return "${pad(total / 60_000, digits)}° $minutes' ${if (value < 0) negative else positive}"
    }
}

object Angle {
    /** Smallest difference between two directions, 0 to 180. */
    fun difference(a: Double, b: Double): Double {
        val d = abs(a - b) % 360
        return if (d > 180) 360 - d else d
    }

    /** Weighted mean of directions in degrees. Null when they cancel out. */
    fun mean(values: List<Weighted>): Double? {
        var x = 0.0
        var y = 0.0
        for ((direction, weight) in values) {
            x += cos(direction * PI / 180) * weight
            y += sin(direction * PI / 180) * weight
        }
        if (hypot(x, y) <= 1e-6) return null
        val degrees = atan2(y, x) * 180 / PI
        return if (degrees < 0) degrees + 360 else degrees
    }

    data class Weighted(val direction: Double, val weight: Double)
}

/** Eight-point compass, named by where the wind or wave comes from. */
enum class CompassPoint {
    NORTH, NORTHEAST, EAST, SOUTHEAST, SOUTH, SOUTHWEST, WEST, NORTHWEST;

    companion object {
        fun of(degrees: Double): CompassPoint {
            val normalized = (degrees % 360 + 360) % 360
            return entries[(roundHalfAway(normalized / 45) % 8).toInt()]
        }
    }
}
