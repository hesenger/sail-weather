package io.simplestcode.sailweather.core

import java.time.Instant

/** What changes in the next hours, ready to be put into words by the interface. */
data class Outlook(
    val wind: Wind? = null,
    val turn: Turn? = null,
    val rain: Rain? = null,
    /** Hours of forecast behind the rain sentence. */
    val rainHours: Int = 0,
) {
    sealed interface Wind {
        data class Increases(val to: Double, val at: Instant) : Wind
        data class Decreases(val to: Double, val at: Instant) : Wind
        data object Steady : Wind
    }

    sealed interface Rain {
        data class Now(val until: Instant?) : Rain
        data class Starts(val at: Instant) : Rain
        data object None : Rain
    }

    data class Turn(val to: CompassPoint, val at: Instant)

    companion object {
        private const val WIND_HOURS = 12
        private const val RAIN_WINDOW = 24
        private const val WIND_STEP = 4.0
        private const val TURN_ANGLE = 45.0
        private const val MINIMUM_TURN_SPEED = 5.0
        const val RAIN_THRESHOLD = 0.2

        fun of(hours: List<HourForecast>): Outlook {
            val near = hours.take(WIND_HOURS + 1)
            val wet = hours.take(RAIN_WINDOW).takeWhile { it.rain != null }
            return Outlook(windIn(near), turnIn(near), rainIn(wet), wet.size)
        }

        private fun windIn(near: List<HourForecast>): Wind? {
            val now = near.firstOrNull()?.windSpeed ?: return null
            if (near.size < 2 || near.any { it.windSpeed == null }) return null
            val peak = near.maxBy { it.windSpeed!! }
            val low = near.minBy { it.windSpeed!! }
            return when {
                // A rise matters more than a fall, so it wins when both happen.
                peak.windSpeed!! - now >= WIND_STEP -> Wind.Increases(peak.windSpeed, peak.start)
                now - low.windSpeed!! >= WIND_STEP -> Wind.Decreases(low.windSpeed, low.start)
                else -> Wind.Steady
            }
        }

        private fun turnIn(near: List<HourForecast>): Turn? {
            val direction = near.firstOrNull()?.windDirection ?: return null
            fun turned(hour: HourForecast): Boolean {
                val d = hour.windDirection ?: return false
                val s = hour.windSpeed ?: return false
                return s >= MINIMUM_TURN_SPEED && Angle.difference(d, direction) >= TURN_ANGLE
            }
            // Two hours in a row, so a single odd value does not become news.
            val i = (1 until near.size - 1).firstOrNull { turned(near[it]) && turned(near[it + 1]) } ?: return null
            return Turn(CompassPoint.of(near[i].windDirection!!), near[i].start)
        }

        private fun rainIn(wet: List<HourForecast>): Rain? {
            val first = wet.firstOrNull() ?: return null
            if (first.rain!! >= RAIN_THRESHOLD) return Rain.Now(wet.firstOrNull { it.rain!! < RAIN_THRESHOLD }?.start)
            return wet.firstOrNull { it.rain!! >= RAIN_THRESHOLD }?.let { Rain.Starts(it.start) } ?: Rain.None
        }
    }
}
