package io.simplestcode.sailweather.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.simplestcode.sailweather.AppModel
import io.simplestcode.sailweather.Appearance
import io.simplestcode.sailweather.Language
import io.simplestcode.sailweather.LocationSource
import io.simplestcode.sailweather.R
import io.simplestcode.sailweather.Settings
import io.simplestcode.sailweather.TemperatureUnit
import io.simplestcode.sailweather.core.Coordinate
import io.simplestcode.sailweather.core.RainSource
import io.simplestcode.sailweather.core.SyncStatus
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Two ages beside the rain and the waves: the last complete sync and the forecast run. Opens the details. */
@Composable
fun SyncBadge(model: AppModel, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val texts = LocalTexts.current
    val status = model.status
    val forecast = model.forecast
    val description = listOfNotNull(
        if (status == SyncStatus.UP_TO_DATE) null else texts.name(status),
        model.syncState.lastSuccessAt?.let {
            if (Duration.between(it, model.now).seconds < 60) texts[R.string.sync_updated_now] else texts[R.string.sync_updated, texts.age(it, model.now)]
        },
        forecast?.let { texts[R.string.forecast_computed, texts.age(it.run, model.now)] },
    ).joinToString(". ")

    Column(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).testTag("sync-badge")
            .semantics { contentDescription = description }.widthIn(min = 60.dp).heightIn(min = 48.dp),
        Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        @Composable
        fun pair(icon: Int, date: Instant?, color: Color) = Row(
            Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            SailIcon(icon, size = 20.dp.scaled, tint = color)
            FitText(date?.let { texts.age(it, model.now) } ?: Texts.MISSING, Archivo.label, color = color)
        }
        val (icon, color) = when (status) {
            SyncStatus.SYNCING -> R.drawable.ic_arrows_clockwise_bold to palette.action
            SyncStatus.UP_TO_DATE, SyncStatus.NEVER -> R.drawable.ic_arrows_clockwise_bold to palette.text
            SyncStatus.OFFLINE -> R.drawable.ic_cloud_slash_fill to palette.warning
            SyncStatus.OUTDATED -> R.drawable.ic_warning_fill to palette.warning
            SyncStatus.FAILED -> R.drawable.ic_warning_fill to palette.error
        }
        pair(icon, model.syncState.lastSuccessAt, color)
        if (forecast != null) {
            val isStale = forecast.isStale(model.now)
            pair(if (isStale) R.drawable.ic_warning_fill else R.drawable.ic_clock_bold, forecast.run, if (isStale) palette.warning else palette.text)
        }
    }
}

/** The license of everything that is not ours and goes inside the app. */
private val LICENSES = listOf(
    "MapLibre Native" to "License-MapLibre-Android", "AndroidX, Kotlin, OkHttp (Apache 2.0)" to "License-Apache",
    "Open-Meteo, ECMWF (CC BY 4.0)" to "License-Forecast-CC-BY", "OpenStreetMap (ODbL)" to "License-OpenStreetMap-ODbL",
    "Protomaps" to "License-Protomaps", "Archivo" to "License-Archivo", "Noto Sans" to "License-NotoSans", "Phosphor Icons" to "License-Phosphor",
)
private const val LICENSE_LIST = "list"

/** Settings and details over the map: the whole window on a phone, a sheet in the middle of a larger one. */
@Composable
fun DetailsOverlay(isVisible: Boolean, model: AppModel, settings: Settings, close: () -> Unit) {
    val palette = LocalPalette.current
    val texts = LocalTexts.current
    /** Null for the details, or the list of licenses, or the file of one. */
    var license by rememberSaveable { mutableStateOf<String?>(null) }
    fun back() { license = if (license == null || license == LICENSE_LIST) null else LICENSE_LIST }
    fun leave() { license = null; close() }

    AnimatedVisibility(isVisible, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(remember { MutableInteractionSource() }, null, onClick = ::leave).clearAndSetSemantics {})
    }
    AnimatedVisibility(isVisible, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
        BackHandler { if (license == null) leave() else back() }
        BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
            val isSheet = maxWidth >= 700.dp && maxHeight >= 500.dp
            val bars = if (isSheet) PaddingValues() else WindowInsets.safeDrawing.asPaddingValues()
            val background = if (palette.isDark) palette.panel else palette.tile
            val frame = if (isSheet) Modifier.padding(vertical = 40.dp).width(620.dp).shadow(16.dp, RoundedCornerShape(28.dp)) else Modifier
            Column(
                // Touches stop here. A clickable would join everything inside in one element for TalkBack.
                frame.fillMaxSize().background(background).pointerInput(Unit) { detectTapGestures {} }.padding(bars),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val name = LICENSES.firstOrNull { it.second == license }?.first
                TitleBar(
                    name ?: texts[if (license == null) R.string.details_title else R.string.details_licenses],
                    back = if (license == null) null else ::back, close = ::leave,
                )
                Box(Modifier.widthIn(max = 720.dp).weight(1f)) {
                    when (val file = license) {
                        null -> Details(model, settings) { license = LICENSE_LIST }
                        LICENSE_LIST -> LicenseList { license = it }
                        else -> LicenseText(file)
                    }
                }
            }
        }
    }
}

@Composable
private fun TitleBar(title: String, back: (() -> Unit)?, close: () -> Unit) {
    val texts = LocalTexts.current
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) {
            val label = texts[R.string.action_back]
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(28.dp)).clickable(role = Role.Button, onClick = back)
                    .semantics { contentDescription = label }.testTag("back"),
                Alignment.Center,
            ) { SailIcon(R.drawable.ic_caret_left_bold, size = 24.dp, tint = LocalPalette.current.action) }
        }
        Text(
            title, Modifier.weight(1f).padding(start = if (back == null) 16.dp else 0.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        TextButton(close, Modifier.heightIn(min = 48.dp).testTag("close-details")) {
            Text(texts[R.string.action_close], fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Details(model: AppModel, settings: Settings, showLicenses: () -> Unit) {
    val texts = LocalTexts.current
    val palette = LocalPalette.current
    val context = LocalContext.current
    fun time(date: Instant?) = texts.dateTime(date, model.now)

    Column(Modifier.verticalScroll(rememberScrollState()).testTag("details").padding(16.dp), Arrangement.spacedBy(20.dp)) {
        Section(null) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(enabled = !model.isSyncing, role = Role.Button, onClick = model::syncNow).testTag("sync-now"),
                Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) {
                val color = if (model.isSyncing) palette.label else palette.action
                SailIcon(R.drawable.ic_arrows_clockwise_bold, size = 22.dp, tint = color)
                Text(texts[if (model.isSyncing) R.string.sync_status_syncing else R.string.sync_now], fontSize = 20.sp, fontWeight = FontWeight.Bold, color = color)
            }
        }
        Section(R.string.details_sync) {
            Line(R.string.details_status, texts.name(model.status))
            Line(R.string.details_last_success, time(model.syncState.lastSuccessAt))
            Line(R.string.details_last_attempt, time(model.syncState.lastAttemptAt))
            Line(R.string.details_next, time(model.nextSyncAt))
            model.syncState.lastFailure?.let { Line(R.string.details_error, texts.message(it), Modifier.testTag("sync-error")) }
            Choice(
                R.string.details_interval, "interval", Settings.INTERVAL_CHOICES, model.syncIntervalMinutes,
                name = { texts[R.string.details_minutes, it] }, choose = { model.syncIntervalMinutes = it },
            )
        }
        model.forecast?.let { forecast ->
            Section(R.string.details_forecast) {
                Line(R.string.details_model, "ECMWF IFS + WAM, 9 km")
                Line(R.string.details_run_time, time(forecast.run))
                Line(R.string.details_run_age, texts.age(forecast.run, model.now))
                Line(R.string.details_downloaded, time(forecast.downloadedAt))
                val gauge = model.gauge
                val place = model.place
                Line(
                    R.string.details_rain_now,
                    if (gauge == null || place == null) texts[R.string.details_rain_forecast]
                    else if (RainSource.of(gauge.coordinate)?.isRadar == true) texts[R.string.details_rain_radar, time(gauge.measuredAt)]
                    else texts[R.string.details_rain_measured, texts.miles(gauge.coordinate.distanceTo(place)), time(gauge.measuredAt)],
                    Modifier.testTag("rain-source"),
                )
            }
        }
        Section(R.string.details_place) {
            Line(R.string.details_coordinates, model.position?.coordinate?.text ?: Texts.MISSING)
            // A boat that stays still gets no new position, so the time is not a problem by itself.
            Line(R.string.details_position_time, time(model.position?.recordedAt))
            model.chosenPoint?.let { Line(R.string.chosen_title, it.text) }
            Paragraph(texts[R.string.map_hint])
            Paragraph(texts[R.string.waves_warning])
        }
        Section(R.string.details_display) {
            AppearanceChoice(settings)
            Choice(
                R.string.details_temperature, "temperature-unit", TemperatureUnit.entries, settings.temperatureUnit,
                name = { it.symbol }, choose = { settings.temperatureUnit = it },
            )
            Choice(
                R.string.details_language, "language", Language.entries, settings.language,
                name = { it.ownName ?: texts[R.string.language_automatic] }, choose = settings::chooseLanguage,
            )
        }
        model.location.problem?.let { problem ->
            Section(null) {
                Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    SailIcon(R.drawable.ic_gps_slash_fill, size = 24.dp)
                    Text(texts[if (problem == LocationSource.Problem.NOT_ALLOWED) R.string.location_denied else R.string.location_off])
                }
            }
        }
        Section(R.string.details_credits) {
            Paragraph(texts[R.string.details_credits_text])
            LinkLine(texts[R.string.details_licenses], "licenses", showLicenses)
            LinkLine(texts[R.string.details_source_code], "source-code") { context.browse("https://github.com/hesenger/sail-weather") }
        }
        Section(R.string.details_privacy) {
            Paragraph(texts[R.string.details_privacy_text])
            LinkLine(texts[R.string.details_privacy_link], "privacy-policy") { context.browse(texts.privacyPolicy) }
        }
    }
}

private fun Context.browse(address: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
    } catch (_: ActivityNotFoundException) {
        // A device without a browser stays where it is.
    }
}

@Composable
private fun Section(title: Int?, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Column {
        if (title != null) {
            Text(
                LocalTexts.current[title], Modifier.padding(start = 16.dp, bottom = 6.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall, color = palette.label,
            )
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (palette.isDark) palette.tile else palette.panel), content = content)
    }
}

/** A thin line above every row of a section, except the first one. */
@Composable
private fun Modifier.separated(): Modifier {
    val color = LocalPalette.current.line.copy(alpha = 0.3f)
    var isFirst by remember { mutableStateOf(true) }
    return onPlaced { isFirst = it.positionInParent().y <= 0 }.drawBehind {
        val margin = 16.dp.toPx()
        if (!isFirst) drawLine(color, Offset(margin, 0f), Offset(size.width - margin, 0f), 1.dp.toPx())
    }
}

/** Latitude and longitude stay whole when the text needs two lines. */
internal val Coordinate.text get() = degreesAndMinutes.replace("  ", "\n").replace(' ', '\u00A0').replace("\n", "  ")

@Composable
private fun Line(title: Int, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier.separated().fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Text(LocalTexts.current[title])
        Text(value, Modifier.weight(1f), color = LocalPalette.current.label, textAlign = TextAlign.End)
    }
}

@Composable
private fun Paragraph(text: String) {
    Text(text, Modifier.separated().fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
}

@Composable
private fun LinkLine(text: String, tag: String, onClick: () -> Unit) {
    val color = LocalPalette.current.action
    Row(
        Modifier.separated().fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).testTag(tag).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), color = color)
        SailIcon(R.drawable.ic_caret_right_bold, size = 16.dp, tint = color)
    }
}

/** A line that opens a list of choices. */
@Composable
private fun <T> Choice(title: Int, tag: String, choices: List<T>, selected: T, name: (T) -> String, choose: (T) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val color = LocalPalette.current.action
    Row(
        Modifier.separated().fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.DropdownList) { isOpen = true }.testTag(tag).padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Text(LocalTexts.current[title], Modifier.weight(1f))
        Box {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name(selected), color = color)
                SailIcon(R.drawable.ic_caret_down_bold, size = 14.dp, tint = color)
            }
            DropdownMenu(isOpen, { isOpen = false }) {
                for (choice in choices) {
                    DropdownMenuItem(
                        { Text(name(choice), fontWeight = if (choice == selected) FontWeight.Bold else null) },
                        { isOpen = false; choose(choice) }, Modifier.testTag("$tag-${name(choice)}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppearanceChoice(settings: Settings) {
    val palette = LocalPalette.current
    val texts = LocalTexts.current
    Row(
        Modifier.padding(12.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (palette.isDark) palette.panel else palette.tile).padding(3.dp).selectableGroup(),
    ) {
        for (choice in Appearance.entries) {
            val isSelected = choice == settings.appearance
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(21.dp)).background(if (isSelected) palette.action else Color.Transparent)
                    .selectable(isSelected, role = Role.RadioButton) { settings.appearance = choice }.testTag("appearance-${choice.key}"),
                Alignment.Center,
            ) {
                FitText(
                    texts[choice.title], MaterialTheme.typography.bodyLarge.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (isSelected) palette.panel else palette.text,
                )
            }
        }
    }
}

@Composable
private fun LicenseList(open: (String) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Section(null) {
            for ((name, file) in LICENSES) {
                LinkLine(name, file) { open(file) }
                        }
        }
    }
}

@Composable
private fun LicenseText(file: String) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState(emptyList<String>(), file) {
        value = withContext(Dispatchers.IO) {
            assets.open("licenses/$file.txt").bufferedReader().use { it.readText() }.replace("\r\n", "\n").split("\n\n").filter { it.isNotBlank() }
        }
    }
    SelectionContainer {
        // One text per paragraph: the longest license has thousands of lines.
        LazyColumn(Modifier.fillMaxSize().testTag("license-text"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(paragraphs) { Text(it.trim('\n'), style = MaterialTheme.typography.bodySmall) }
        }
    }
}
