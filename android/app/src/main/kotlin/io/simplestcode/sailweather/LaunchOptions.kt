package io.simplestcode.sailweather

import io.simplestcode.sailweather.core.Coordinate
import io.simplestcode.sailweather.core.WeatherProvider

/** What tests and emulator runs may change. The release build has only the defaults: see launchOptions in each source set. */
data class LaunchOptions(
    val databaseName: String = "sail.sqlite",
    val resetsDatabase: Boolean = false,
    val fakePosition: Coordinate? = null,
    val deniesPosition: Boolean = false,
    /** Null for the real server. */
    val provider: WeatherProvider? = null,
    val isOffline: Boolean = false,
    val appearance: Appearance? = null,
    val language: Language? = null,
    val temperatureUnit: TemperatureUnit? = null,
)
