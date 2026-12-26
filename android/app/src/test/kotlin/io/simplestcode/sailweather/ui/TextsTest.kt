package io.simplestcode.sailweather.ui

import android.content.res.Configuration
import io.simplestcode.sailweather.core.Outlook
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

    private fun texts(tag: String, region: String, is24Hour: Boolean): Texts {
        val context = RuntimeEnvironment.getApplication()
        val configuration = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return Texts(context.createConfigurationContext(configuration).resources, region, is24Hour, ZoneId.of("America/Sao_Paulo"))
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

    @Test fun sentencesInTheThreeLanguages() {
        val outlook = Outlook(wind = Outlook.Wind.Increases(20.2, now), rain = Outlook.Rain.None, rainHours = 24)
        assertEquals(listOf("Sobe para 20 nós às 14h", "Sem chuva por 24 h"), texts("pt-BR", "BR", true).sentences(outlook))
        assertEquals(listOf("Sube a 20 nudos a las 14h", "Sin lluvia por 24 h"), texts("es", "ES", true).sentences(outlook))
        assertEquals(listOf("Up to 20 kn at 14h", "No rain for 24 h"), texts("en", "GB", true).sentences(outlook))
        assertEquals(emptyList<String>(), texts("en", "US", false).sentences(Outlook()))
    }

    @Test fun windColorsFollowTheNumberOnScreen() {
        assertNull(WindLevel.of(null))
        assertEquals(WindLevel.LIGHT, WindLevel.of(10.4))
        assertEquals(WindLevel.MODERATE, WindLevel.of(10.5))
        assertEquals(WindLevel.MODERATE, WindLevel.of(16.4))
        assertEquals(WindLevel.STRONG, WindLevel.of(16.5))
    }
}
