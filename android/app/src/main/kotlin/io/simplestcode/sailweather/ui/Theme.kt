package io.simplestcode.sailweather.ui

import android.content.res.AssetManager
import android.content.res.Configuration
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.simplestcode.sailweather.Language
import io.simplestcode.sailweather.Settings
import io.simplestcode.sailweather.TemperatureUnit
import java.time.ZoneId
import java.util.Locale

/** Two sets of colors: strong contrast on white for direct sun, soft text on black for the night. The same as on iOS. */
@Immutable
data class Palette(
    val isDark: Boolean,
    val panel: Color, val tile: Color, val text: Color, val label: Color, val line: Color, val action: Color,
    val warning: Color, val error: Color,
    private val windLight: Color, private val windModerate: Color, private val windStrong: Color,
    private val rainLight: Color, private val rainModerate: Color, private val rainHeavy: Color,
) {
    data class Field(val fill: Color, val text: Color)

    /** Background and number color of a wind or gust value, from its own strength. */
    fun wind(knots: Double?): Field = when (WindLevel.of(knots)) {
        WindLevel.LIGHT -> Field(windLight, Color.White)
        WindLevel.MODERATE -> Field(windModerate, Color.Black)
        WindLevel.STRONG -> Field(windStrong, Color.White)
        null -> Field(tile, text)
    }

    /** Background and number color of the rain in an hour. Null when there is no rain to point out. */
    fun rain(millimeters: Double?): Field? = when (RainLevel.of(millimeters)) {
        RainLevel.LIGHT -> Field(rainLight, if (isDark) Color.White else Color.Black)
        RainLevel.MODERATE -> Field(rainModerate, Color.Black)
        RainLevel.HEAVY -> Field(rainHeavy, Color.White)
        null -> null
    }

    companion object {
        val Light = Palette(
            isDark = false,
            panel = Color(0xFFFFFFFF), tile = Color(0xFFEAEFF3), text = Color(0xFF000000), label = Color(0xFF33373A),
            line = Color(0xFF7A8288), action = Color(0xFF0033A0), warning = Color(0xFF7A3300), error = Color(0xFF960018),
            windLight = Color(0xFF0033A0), windModerate = Color(0xFFFFC800), windStrong = Color(0xFFC8102E),
            rainLight = Color(0xFFC4F0F7), rainModerate = Color(0xFF6FD3E8), rainHeavy = Color(0xFF6A1FA0),
        )
        val Dark = Palette(
            isDark = true,
            panel = Color(0xFF000000), tile = Color(0xFF1B2025), text = Color(0xFFECEAE2), label = Color(0xFFB9BDB8),
            line = Color(0xFF4A5157), action = Color(0xFF82BBFF), warning = Color(0xFFFFB459), error = Color(0xFFFF8A80),
            windLight = Color(0xFF1B46B0), windModerate = Color(0xFFD1A000), windStrong = Color(0xFFB3142B),
            rainLight = Color(0xFF17606E), rainModerate = Color(0xFF2BA8C0), rainHeavy = Color(0xFF7E3DB8),
        )
    }
}

enum class WindLevel {
    LIGHT, MODERATE, STRONG;

    companion object {
        /** Uses the rounded value, so the color always matches the number on screen. */
        fun of(knots: Double?): WindLevel? {
            val rounded = Math.round(knots ?: return null)
            return if (rounded < 11) LIGHT else if (rounded < 17) MODERATE else STRONG
        }
    }
}

/** Millimetres in an hour, with the usual limits of the weather services. */
enum class RainLevel {
    LIGHT, MODERATE, HEAVY;

    companion object {
        /** Uses the rounded value, so the color always matches the number on screen. */
        fun of(millimeters: Double?): RainLevel? {
            val tenths = Math.round((millimeters ?: return null) * 10)
            return if (tenths < 2) null else if (tenths < 25) LIGHT else if (tenths < 100) MODERATE else HEAVY
        }
    }
}

val LocalPalette = staticCompositionLocalOf { Palette.Light }
val LocalTexts = staticCompositionLocalOf<Texts> { error("No texts") }

/** The Archivo typeface. Sizes follow the text size chosen in the system. */
object Archivo {
    private val families = HashMap<Pair<Int, Int>, FontFamily>()

    @Composable
    fun style(size: TextUnit, weight: Int = 600, width: Int = 100): TextStyle {
        val assets = LocalContext.current.assets
        return remember(size, weight, width) {
            TextStyle(
                fontFamily = family(assets, weight, width),
                fontWeight = FontWeight(weight),
                fontSize = size,
                fontFeatureSettings = "tnum",
                lineHeight = 1.18.em,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            )
        }
    }

    private fun family(assets: AssetManager, weight: Int, width: Int) = families.getOrPut(weight to width) {
        val settings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width.toFloat()))
        FontFamily(Font("fonts/Archivo.ttf", assets, FontWeight(weight), variationSettings = settings))
    }

    val label: TextStyle @Composable get() = style(17.sp)
    val title: TextStyle @Composable get() = style(22.sp, 700)
    val button: TextStyle @Composable get() = style(20.sp, 700)
    val value: TextStyle @Composable get() = style(28.sp, 800, 88)
    val cell: TextStyle @Composable get() = style(32.sp, 800, 78)
}

/** A size that grows with the text size chosen in the system. */
val Dp.scaled: Dp @Composable get() = this * textScale

val textScale: Float @Composable get() = with(LocalDensity.current) { 17.sp.toDp() / 17.dp }

/** Text so large that words side by side would be cut. */
val isLargeText: Boolean @Composable get() = textScale > 1.5f

@Composable
fun SailTheme(settings: Settings, isDark: Boolean, content: @Composable () -> Unit) {
    val palette = if (isDark) Palette.Dark else Palette.Light
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    val colors = remember(isDark) {
        base.copy(
            primary = palette.action, onPrimary = palette.panel, background = palette.panel, surface = palette.panel,
            surfaceContainer = palette.panel, onBackground = palette.text, onSurface = palette.text, onSurfaceVariant = palette.label, outline = palette.line,
        )
    }
    CompositionLocalProvider(LocalPalette provides palette, LocalTexts provides rememberTexts(settings.language, settings.temperatureUnit)) {
        MaterialTheme(colorScheme = colors) {
            CompositionLocalProvider(LocalContentColor provides palette.text, content = content)
        }
    }
}

/** Every text on screen comes from here, so a new language is seen at once, without a restart. */
@Composable
private fun rememberTexts(language: Language, temperatureUnit: TemperatureUnit): Texts {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val zone = ZoneId.systemDefault()
    return remember(language, configuration, is24Hour, zone, temperatureUnit) {
        // From Android 13 the system already gives the resources in the chosen language.
        val localized = if (Build.VERSION.SDK_INT >= 33 || language == Language.AUTOMATIC) context
        else context.createConfigurationContext(Configuration(configuration).apply { setLocale(Locale.forLanguageTag(language.tag)) })
        val region = (0 until configuration.locales.size()).map { configuration.locales[it].country }.firstOrNull { it.isNotEmpty() }
        Texts(localized.resources, region.orEmpty(), is24Hour, zone, temperatureUnit)
    }
}
