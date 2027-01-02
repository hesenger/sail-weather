package io.simplestcode.sailweather.ui

import android.content.res.Configuration
import io.simplestcode.sailweather.TemperatureUnit
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextsTest {
    private val now = Instant.parse("2026-12-26T17:20:00Z") // 14:20 in São Paulo

    private fun texts(tag: String, region: String, is24Hour: Boolean, unit: TemperatureUnit = TemperatureUnit.CELSIUS): Texts {
        val context = RuntimeEnvironment.getApplication()
        val configuration = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return Texts(context.createConfigurationContext(configuration).resources, region, is24Hour, ZoneId.of("America/Sao_Paulo"), unit)
    }

    @Test fun missingValuesAreADashAndNeverZero() {
        val texts = texts("en", "US", false)
        assertEquals("–", texts.whole(null))
        assertEquals("–", texts.decimal(null))
        assertEquals("–", texts.dateTime(null, now))
        assertEquals("0.0", texts.decimal(0.0))
    }

    @Test fun numbersFollowTheLanguage() {
        assertEquals("1,5", texts("pt-BR", "BR", true).decimal(1.5))
        assertEquals("1.5", texts("en", "US", false).decimal(1.5))
        assertEquals("9,9", texts("pt-BR", "BR", true).miles(9.94))
        assertEquals("10", texts("pt-BR", "BR", true).miles(9.96))
    }

    @Test fun temperatureIsShownInTheChosenUnit() {
        val celsius = texts("pt-BR", "BR", true)
        val fahrenheit = texts("en", "US", false, TemperatureUnit.FAHRENHEIT)
        assertEquals("27", celsius.temperature(26.6))
        assertEquals("80", fahrenheit.temperature(26.6))
        assertEquals("0", celsius.temperature(-0.4))
        assertEquals("14", fahrenheit.temperature(-10.0))
        assertEquals("–", fahrenheit.temperature(null))
    }

    @Test fun hoursFollowTheClockOfTheDevice() {
        assertEquals("14h", texts("pt-BR", "BR", true).hour(now))
        assertEquals("2 PM", texts("en", "US", false).hour(now).replace('\u202F', ' '))
        assertEquals("hoje, 14:20", texts("pt-BR", "BR", true).dateTime(now, now))
    }

    @Test fun privacyPolicyOpensInTheLanguageOnScreen() {
        assertEquals("https://simplestcode.io/sail-weather/privacy/", texts("en", "US", false).privacyPolicy)
        assertEquals("https://simplestcode.io/pt/sail-weather/privacy/", texts("pt-BR", "BR", true).privacyPolicy)
        assertEquals("https://simplestcode.io/es/sail-weather/privacy/", texts("es", "ES", true).privacyPolicy)
        assertEquals("https://simplestcode.io/sail-weather/privacy/", texts("fr", "FR", true).privacyPolicy)
    }

    @Test fun ages() {
        val texts = texts("en", "US", false)
        val expected = mapOf(30L to "now", 60L to "1 min", 3 * 3600L to "3 h", 47 * 3600L to "47 h", 49 * 3600L to "2 d")
        for ((seconds, age) in expected) assertEquals(age, texts.age(now.minusSeconds(seconds), now))
        // A clock that was set back.
        assertEquals("now", texts.age(now.plusSeconds(600), now))
    }

    @Test fun windColorsFollowTheNumberOnScreen() {
        assertNull(WindLevel.of(null))
        assertEquals(WindLevel.LIGHT, WindLevel.of(10.4))
        assertEquals(WindLevel.MODERATE, WindLevel.of(10.5))
        assertEquals(WindLevel.MODERATE, WindLevel.of(16.4))
        assertEquals(WindLevel.STRONG, WindLevel.of(16.5))
    }

    @Test fun rainColorFollowsTheNumberOnScreen() {
        val levels = listOf(null, 0.0, 0.14, 0.15, 2.44, 2.45, 9.94, 9.95).map(RainLevel::of)
        assertEquals(listOf(null, null, null, RainLevel.LIGHT, RainLevel.LIGHT, RainLevel.MODERATE, RainLevel.MODERATE, RainLevel.HEAVY), levels)
    }
}
