package io.simplestcode.sailweather

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.text.util.LocalePreferences

/** Chosen in the app, because reading in the sun or at night should not depend on the system setting. */
enum class Appearance(val key: String, @param:StringRes val title: Int) {
    AUTOMATIC("automatic", R.string.appearance_automatic),
    LIGHT("light", R.string.appearance_light),
    DARK("dark", R.string.appearance_dark),
}

enum class TemperatureUnit(val key: String, val symbol: String) {
    CELSIUS("celsius", "°C"), FAHRENHEIT("fahrenheit", "°F");

    fun value(celsius: Double): Double = if (this == CELSIUS) celsius else celsius * 9 / 5 + 32

    companion object {
        /** The one the device uses, until another is chosen in the app. */
        val ofDevice: TemperatureUnit
            get() = if (LocalePreferences.getTemperatureUnit() == LocalePreferences.TemperatureUnit.FAHRENHEIT) FAHRENHEIT else CELSIUS
    }
}

/** The language of the interface: the one of the device, or one chosen in the app. */
enum class Language(
    val tag: String,
    /** Each language is named in itself, so it can be found from any other. */
    val ownName: String?,
) {
    AUTOMATIC("", null), PORTUGUESE("pt-BR", "Português"), ENGLISH("en", "English"), SPANISH("es", "Español"),
}

/** Choices of the user, kept on the device. */
class Settings(context: Context) {
    private val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** From Android 13 the system keeps the language of each app, so its own settings screen always agrees with this one. */
    private val localeManager = if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java) else null

    private val appearanceState = mutableStateOf(saved.getString(APPEARANCE, null).let { key -> Appearance.entries.firstOrNull { it.key == key } } ?: Appearance.AUTOMATIC)
    var appearance: Appearance
        get() = appearanceState.value
        set(value) {
            appearanceState.value = value
            saved.edit { putString(APPEARANCE, value.key) }
        }

    private val temperatureUnitState = mutableStateOf(saved.getString(TEMPERATURE_UNIT, null).let { key -> TemperatureUnit.entries.firstOrNull { it.key == key } } ?: TemperatureUnit.ofDevice)
    var temperatureUnit: TemperatureUnit
        get() = temperatureUnitState.value
        set(value) {
            temperatureUnitState.value = value
            saved.edit { putString(TEMPERATURE_UNIT, value.key) }
        }

    private val knowsLongPressState = mutableStateOf(saved.getBoolean(KNOWS_LONG_PRESS, false))
    var knowsLongPress: Boolean
        get() = knowsLongPressState.value
        set(value) {
            knowsLongPressState.value = value
            saved.edit { putBoolean(KNOWS_LONG_PRESS, value) }
        }

    private val syncIntervalState = mutableStateOf(saved.getInt(SYNC_INTERVAL, 30).takeIf { it in INTERVAL_CHOICES } ?: 30)
    var syncIntervalMinutes: Int
        get() = syncIntervalState.value
        set(value) {
            syncIntervalState.value = value
            saved.edit { putInt(SYNC_INTERVAL, value) }
        }

    /** The system shows its question only while it has not been answered, so the app asks by itself only once. */
    var askedForPosition: Boolean
        get() = saved.getBoolean(ASKED_FOR_POSITION, false)
        set(value) = saved.edit { putBoolean(ASKED_FOR_POSITION, value) }

    var language by mutableStateOf(savedLanguage())
        private set

    fun chooseLanguage(choice: Language) {
        if (choice == language) return
        language = choice
        if (Build.VERSION.SDK_INT >= 33 && localeManager != null) {
            localeManager.applicationLocales = LocaleList.forLanguageTags(choice.tag)
        } else {
            saved.edit { putString(LANGUAGE, choice.tag) }
        }
    }

    /** The language may have been changed in the settings of the system. */
    fun refreshLanguage() { language = savedLanguage() }

    private fun savedLanguage(): Language {
        val tag = if (Build.VERSION.SDK_INT >= 33 && localeManager != null) {
            localeManager.applicationLocales.takeUnless { it.isEmpty }?.get(0)?.language
        } else {
            saved.getString(LANGUAGE, null)
        }
        return if (tag.isNullOrEmpty()) Language.AUTOMATIC else Language.entries.firstOrNull { it.tag.take(2) == tag.take(2) } ?: Language.AUTOMATIC
    }

    companion object {
        val INTERVAL_CHOICES = listOf(30, 60, 120, 180)
        private const val APPEARANCE = "appearance"
        private const val TEMPERATURE_UNIT = "temperatureUnit"
        private const val KNOWS_LONG_PRESS = "knowsLongPress"
        private const val SYNC_INTERVAL = "syncIntervalMinutes"
        private const val ASKED_FOR_POSITION = "askedForPosition"
        private const val LANGUAGE = "language"
    }
}
