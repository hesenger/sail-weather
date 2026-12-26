package io.simplestcode.sailweather.ui

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.annotation.StringRes
import io.simplestcode.sailweather.R
import io.simplestcode.sailweather.core.CompassPoint
import io.simplestcode.sailweather.core.Outlook
import io.simplestcode.sailweather.core.SyncFailure
import io.simplestcode.sailweather.core.SyncStatus
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Words, numbers and times as shown on screen, in the language of the interface and the time zone of the device.
 * Missing values become a dash.
 */
class Texts(private val resources: Resources, region: String, private val is24Hour: Boolean, private val zone: ZoneId) {
    /** The map has names in the languages of the interface only. */
    val language: String = resources.getString(R.string.language_code)

    /** The policy in the language on screen. English has no prefix. */
    val privacyPolicy: String = "https://simplestcode.io" + (if (language == "en") "" else "/$language") + "/sail-weather/privacy/"

    /** Words follow the language of the interface; the region is the one of the device. */
    private val locale: Locale = Locale.Builder().setLanguage(language).setRegion(region).build()
    private val oneDecimal = number(1)
    private val noDecimal = number(0)
    private val hourOfDay = formatter("ha")
    private val time = formatter(if (is24Hour) "Hm" else "hma")
    private val dayAndTime = formatter(if (is24Hour) "dMMMHm" else "dMMMhma")
    private val weekday = DateTimeFormatter.ofPattern("EEE", locale)

    private fun number(decimals: Int) = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
    }

    private fun formatter(skeleton: String) = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

    operator fun get(@StringRes id: Int): String = resources.getString(id)
    operator fun get(@StringRes id: Int, vararg values: Any): String = resources.getString(id, *values)

    private fun local(date: Instant): ZonedDateTime = date.atZone(zone)

    /** `14h`, or `2 PM` where the clock has 12 hours. */
    fun hour(date: Instant): String = if (is24Hour) "${local(date).hour}h" else hourOfDay.format(local(date))

    fun startsDay(date: Instant): Boolean = local(date).hour == 0

    fun weekday(date: Instant): String = weekday.format(local(date))

    fun dateTime(date: Instant?, now: Instant): String {
        if (date == null) return MISSING
        val local = local(date)
        return if (local.toLocalDate() == local(now).toLocalDate()) this[R.string.time_today, time.format(local)] else dayAndTime.format(local)
    }

    /** Whole knots or seconds. */
    fun whole(value: Double?): String = if (value == null) MISSING else Math.round(value).toString()

    fun decimal(value: Double?): String = if (value == null) MISSING else oneDecimal.format(value)

    /** Nautical miles, with a decimal only where it matters. */
    fun miles(value: Double): String = if (value < 9.95) decimal(value) else noDecimal.format(value)

    /** Short age: `now`, `12 min`, `3 h`, `2 d`. */
    fun age(date: Instant, now: Instant): String {
        val minutes = Duration.between(date, now).toMinutes()
        return when {
            minutes < 1 -> this[R.string.age_now]
            minutes < 60 -> this[R.string.age_minutes, minutes]
            minutes < 48 * 60 -> this[R.string.age_hours, minutes / 60]
            else -> this[R.string.age_days, minutes / 1440]
        }
    }

    fun shortName(point: CompassPoint): String = this[when (point) {
        CompassPoint.NORTH -> R.string.compass_short_north
        CompassPoint.NORTHEAST -> R.string.compass_short_northeast
        CompassPoint.EAST -> R.string.compass_short_east
        CompassPoint.SOUTHEAST -> R.string.compass_short_southeast
        CompassPoint.SOUTH -> R.string.compass_short_south
        CompassPoint.SOUTHWEST -> R.string.compass_short_southwest
        CompassPoint.WEST -> R.string.compass_short_west
        CompassPoint.NORTHWEST -> R.string.compass_short_northwest
    }]

    fun name(point: CompassPoint): String = this[when (point) {
        CompassPoint.NORTH -> R.string.compass_north
        CompassPoint.NORTHEAST -> R.string.compass_northeast
        CompassPoint.EAST -> R.string.compass_east
        CompassPoint.SOUTHEAST -> R.string.compass_southeast
        CompassPoint.SOUTH -> R.string.compass_south
        CompassPoint.SOUTHWEST -> R.string.compass_southwest
        CompassPoint.WEST -> R.string.compass_west
        CompassPoint.NORTHWEST -> R.string.compass_northwest
    }]

    fun name(status: SyncStatus): String = this[when (status) {
        SyncStatus.SYNCING -> R.string.sync_status_syncing
        SyncStatus.UP_TO_DATE -> R.string.sync_status_up_to_date
        SyncStatus.OUTDATED -> R.string.sync_status_outdated
        SyncStatus.OFFLINE -> R.string.sync_status_offline
        SyncStatus.FAILED -> R.string.sync_status_failed
        SyncStatus.NEVER -> R.string.sync_status_never
    }]

    fun message(failure: SyncFailure): String = this[when (failure) {
        SyncFailure.OFFLINE -> R.string.failure_offline
        SyncFailure.LOW_DATA_MODE -> R.string.failure_low_data_mode
        SyncFailure.TIMEOUT -> R.string.failure_timeout
        SyncFailure.RATE_LIMITED -> R.string.failure_rate_limited
        SyncFailure.SERVER -> R.string.failure_server
        SyncFailure.INVALID_DATA -> R.string.failure_invalid_data
        SyncFailure.STORAGE -> R.string.failure_storage
        SyncFailure.OUTSIDE_COVERAGE -> R.string.failure_outside_coverage
    }]

    /** One short line for each thing that matters. Everything is less than 24 h ahead, so the hour alone says when. */
    fun sentences(outlook: Outlook): List<String> = listOfNotNull(
        when (val wind = outlook.wind) {
            is Outlook.Wind.Increases -> this[R.string.outlook_wind_increases, whole(wind.to), hour(wind.at)]
            is Outlook.Wind.Decreases ->
                if (wind.to < 1.5) this[R.string.outlook_wind_calms, hour(wind.at)]
                else this[R.string.outlook_wind_decreases, whole(wind.to), hour(wind.at)]
            Outlook.Wind.Steady -> this[R.string.outlook_wind_steady]
            null -> null
        },
        outlook.turn?.let { this[R.string.outlook_wind_turns, name(it.to), hour(it.at)] },
        when (val rain = outlook.rain) {
            is Outlook.Rain.Now -> rain.until?.let { this[R.string.outlook_rain_until, hour(it)] } ?: this[R.string.outlook_rain_now]
            is Outlook.Rain.Starts -> this[R.string.outlook_rain_starts, hour(rain.at)]
            Outlook.Rain.None -> this[R.string.outlook_rain_none, outlook.rainHours]
            null -> null
        },
    )

    companion object {
        const val MISSING = "–"
    }
}
