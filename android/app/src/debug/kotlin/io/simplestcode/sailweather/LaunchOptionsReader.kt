package io.simplestcode.sailweather

import android.content.Intent
import io.simplestcode.sailweather.core.Coordinate
import io.simplestcode.sailweather.core.FakeWeatherProvider

/**
 * Reads the options from the extras of the intent. For example:
 * adb shell am start -n io.simplestcode.sailweather/.MainActivity --es fakeWeather ok --es fakePosition -23.1,-44.25
 */
fun launchOptions(intent: Intent): LaunchOptions {
    val defaults = LaunchOptions()
    val position = intent.getStringExtra("fakePosition")
    val scenario = intent.getStringExtra("fakeWeather")?.let { name -> FakeWeatherProvider.Scenario.entries.firstOrNull { it.option == name } }
    return LaunchOptions(
        databaseName = intent.getStringExtra("databaseName") ?: defaults.databaseName,
        resetsDatabase = intent.getBooleanExtra("resetDatabase", false),
        fakePosition = position?.split(",")?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { Coordinate(it[0], it[1]) },
        deniesPosition = position == "denied",
        provider = scenario?.let { FakeWeatherProvider(it) },
        isOffline = scenario == FakeWeatherProvider.Scenario.OFFLINE,
        appearance = intent.getStringExtra("appearance")?.let { name -> Appearance.entries.firstOrNull { it.key == name } },
        language = intent.getStringExtra("language")?.let { tag -> Language.entries.firstOrNull { it.tag == tag } },
        temperatureUnit = intent.getStringExtra("temperatureUnit")?.let { name -> TemperatureUnit.entries.firstOrNull { it.key == name } },
    )
}
