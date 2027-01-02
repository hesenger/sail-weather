package io.simplestcode.sailweather.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import io.simplestcode.sailweather.AppModel
import io.simplestcode.sailweather.LocationSource
import io.simplestcode.sailweather.R
import io.simplestcode.sailweather.core.CompassPoint
import io.simplestcode.sailweather.core.HourForecast
import io.simplestcode.sailweather.core.SyncFailure

/** The weather at the boat or at the chosen point: now and hour by hour. */
@Composable
fun NowPanel(model: AppModel, showDetails: () -> Unit, allowPosition: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        val hour = model.hours.firstOrNull()
        if (hour != null) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    WindFields(hour)
                    Summary(hour) { SyncBadge(model, showDetails) }
                }
                StaleWarning(model)
                HourTable(model.hours)
            }
        } else if (model.place == null) {
            NoPosition(model, showDetails, allowPosition)
        } else {
            EmptyForecast(model, showDetails)
        }
    }
}

/** Only shown when the numbers above need care. */
@Composable
private fun StaleWarning(model: AppModel) {
    val forecast = model.forecast ?: return
    if (!forecast.isStale(model.now)) return
    val texts = LocalTexts.current
    val color = LocalPalette.current.warning
    Row(Modifier.padding(horizontal = 16.dp).testTag("warnings"), Arrangement.spacedBy(8.dp)) {
        SailIcon(R.drawable.ic_warning_fill, size = 20.dp.scaled, tint = color)
        Text(texts[R.string.forecast_stale, texts.age(forecast.run, model.now)], style = Archivo.label, color = color)
    }
}

val CHOSEN_HEADER_HEIGHT = 56.dp

/** Stays above the numbers of another place while they scroll, so they are never taken for the ones at the boat. */
@Composable
fun ChosenPlaceHeader(model: AppModel, close: () -> Unit) {
    if (model.chosenPoint == null) return
    val palette = LocalPalette.current
    val texts = LocalTexts.current
    val distance = model.chosenDistance
    Row(Modifier.height(CHOSEN_HEADER_HEIGHT).padding(start = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        SailIcon(R.drawable.ic_map_pin_fill, size = 26.dp, tint = palette.action)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}.testTag("chosen-place")) {
            FitText(model.chosenPlace?.name(texts.language) ?: texts[R.string.chosen_title], Archivo.style(19.sp, 700))
            val detail = if (distance != null) texts[R.string.chosen_distance, texts.miles(distance)] else model.chosenPoint?.degreesAndMinutes.orEmpty()
            FitText(detail, Archivo.label, color = palette.label)
        }
        val label = texts[if (model.position == null) R.string.action_close else R.string.map_recenter]
        Box(
            Modifier.width(56.dp).fillMaxHeight().clickable(role = Role.Button, onClick = close)
                .semantics { contentDescription = label }.testTag("leave-chosen"),
            Alignment.Center,
        ) { SailIcon(R.drawable.ic_x_bold, size = 22.dp, tint = palette.action) }
    }
}

/** Before the first position there is no place to show the weather of. */
@Composable
private fun NoPosition(model: AppModel, showDetails: () -> Unit, allowPosition: () -> Unit) {
    val texts = LocalTexts.current
    val problem = model.location.problem
    MessageColumn(
        title = texts[if (problem != null) R.string.no_position_denied_title else R.string.no_position_waiting_title],
        titleTag = "no-position", model, showDetails,
    ) {
        val message = when (problem) {
            LocationSource.Problem.NOT_ALLOWED -> R.string.no_position_denied_message
            LocationSource.Problem.SWITCHED_OFF -> R.string.location_off
            null -> R.string.no_position_waiting_message
        }
        Text(texts[message], style = Archivo.label, color = LocalPalette.current.label)
        Text(texts[R.string.map_hint], style = Archivo.label)
        if (problem != null) BigButton(texts[R.string.no_position_settings], "open-settings", onClick = allowPosition)
    }
}

@Composable
private fun EmptyForecast(model: AppModel, showDetails: () -> Unit) {
    val texts = LocalTexts.current
    val (title, message) = when {
        model.isSyncing -> R.string.empty_loading_title to R.string.empty_loading_message
        model.syncState.lastFailure == SyncFailure.OUTSIDE_COVERAGE -> R.string.empty_uncovered_title to R.string.failure_outside_coverage
        model.forecast == null -> R.string.empty_title to R.string.empty_message
        model.isOutsideArea -> R.string.empty_outside_title to R.string.empty_outside_message
        else -> R.string.empty_ended_title to R.string.empty_ended_message
    }
    MessageColumn(texts[title], titleTag = "empty-title", model, showDetails) {
        Text(texts[message], style = Archivo.label, color = LocalPalette.current.label)
        BigButton(
            texts[if (model.isSyncing) R.string.sync_status_syncing else R.string.sync_now], "sync-now-empty",
            enabled = !model.isSyncing, onClick = model::syncNow,
        )
    }
}

@Composable
private fun MessageColumn(title: String, titleTag: String, model: AppModel, showDetails: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f).semantics { heading() }.testTag(titleTag), style = Archivo.title)
            SyncBadge(model, showDetails)
        }
        content()
    }
}

@Composable
fun BigButton(text: String, tag: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Button(
        onClick, modifier.fillMaxWidth().heightIn(min = 60.dp).testTag(tag), enabled, shape = RoundedCornerShape(30.dp),
        // The panel color contrasts with the action color, day and night.
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.action, contentColor = palette.panel,
            disabledContainerColor = palette.tile, disabledContentColor = palette.label,
        ),
    ) { Text(text, style = Archivo.button) }
}

/** Wind and gust now, readable from afar. Each field has the color of its own strength. */
@Composable
private fun WindFields(hour: HourForecast) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        WindField(R.string.now_wind, hour.windSpeed, hour.windDirection, isWind = true)
        WindField(R.string.now_gust, hour.windGust, hour.windDirection, isWind = false)
    }
}

@Composable
private fun RowScope.WindField(@StringRes title: Int, knots: Double?, direction: Double?, isWind: Boolean) {
    val texts = LocalTexts.current
    val color = LocalPalette.current.wind(knots)
    Column(Modifier.weight(1f).background(color.fill).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)) {
        FitText(texts[title], Archivo.label, color = color.text, minimumScale = 0.7f)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            // The height is fixed, so a number that shrinks to fit the width never moves the rest.
            HeroNumber(texts.whole(knots), color.text, Modifier.weight(1f).height(min(82.dp.scaled, 92.dp)), if (isWind) "wind-now" else "gust-now")
            // Kept invisible beside the gust, so both numbers have the same room and size.
            Column(
                if (isWind) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
                Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
            ) {
                WindNeedle(direction, min(38.dp.scaled, 50.dp), color.text)
                val name = direction?.let { texts.name(CompassPoint.of(it)) } ?: texts[R.string.value_missing]
                Text(
                    direction?.let { texts.shortName(CompassPoint.of(it)) } ?: Texts.MISSING,
                    Modifier.clearAndSetSemantics { contentDescription = name }, style = Archivo.label, color = color.text,
                )
            }
        }
    }
}

/** As large as the width allows. Capped, as it is already readable from afar. */
@Composable
private fun HeroNumber(text: String, color: Color, modifier: Modifier, tag: String) {
    BoxWithConstraints(modifier, Alignment.CenterStart) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val full = Archivo.style(with(density) { min(102.dp.scaled, 113.dp).toSp() }, 800, 72)
        val room = constraints.maxWidth
        val scale = remember(text, full, room) {
            val width = measurer.measure(text, full, maxLines = 1, softWrap = false).size.width
            (room.toFloat() / width).coerceIn(0.4f, 1f)
        }
        Text(
            text, Modifier.wrapContentHeight(unbounded = true).testTag(tag), color = color, maxLines = 1, softWrap = false,
            style = full.copy(fontSize = full.fontSize * scale),
        )
    }
}

/** Rain, waves, temperature and the state of the sync, side by side. The rain has the color of its strength, as the wind does. */
@Composable
private fun Summary(hour: HourForecast, badge: @Composable () -> Unit) {
    val texts = LocalTexts.current
    @Composable
    fun amounts(modifier: Modifier) {
        Amount(R.string.now_rain, texts.decimal(hour.rain), texts[R.string.unit_millimeters], modifier, LocalPalette.current.rain(hour.rain))
        Amount(R.string.now_waves, texts.decimal(hour.waveHeight), texts[R.string.unit_meters], modifier)
        Amount(R.string.now_temperature, texts.temperature(hour.temperature), texts.temperatureUnit.symbol, modifier.testTag("temperature-now"))
    }
    Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        amounts(Modifier.weight(1f).fillMaxHeight())
        Box((if (isLargeText) Modifier.weight(1f) else Modifier).padding(horizontal = 12.dp)) { badge() }
    }
}

@Composable
private fun Amount(@StringRes title: Int, value: String, unit: String, modifier: Modifier, field: Palette.Field? = null) {
    val texts = LocalTexts.current
    val palette = LocalPalette.current
    val color = field?.text ?: palette.text
    Column(
        modifier.background(field?.fill ?: Color.Transparent).semantics(mergeDescendants = true) {}.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
    ) {
        FitText(texts[title], Archivo.label, color = field?.text ?: palette.label)
        val amount = buildAnnotatedString {
            append(value)
            withStyle(SpanStyle(fontSize = 0.68.em, fontWeight = Archivo.label.fontWeight)) {
                append("\u00A0" + if (value == Texts.MISSING) texts[R.string.value_missing] else unit)
            }
        }
        FitText(amount, Archivo.value, color = color)
    }
}

/** Points where the wind blows to, like the arrows on a weather map. */
@Composable
private fun WindNeedle(degrees: Double?, size: Dp, tint: Color) {
    if (degrees != null) SailIcon(R.drawable.ic_wind_needle, Modifier.rotate(degrees.toFloat() + 180), size, tint)
    else Text(Texts.MISSING, style = Archivo.label, color = tint)
}

private val GAP = 3.dp

/** Hour by hour. The labels stay in place while the hours scroll. */
@Composable
private fun HourTable(hours: List<HourForecast>) {
    val texts = LocalTexts.current
    val row = 34.dp.scaled
    val windRow = 46.dp.scaled
    Row(Modifier.height(row * 6 + windRow * 2 + GAP * 7)) {
        // Each hour is read with these words, so they are not read alone.
        Column(Modifier.width(IntrinsicSize.Max).padding(start = 16.dp, end = 8.dp).clearAndSetSemantics {}, Arrangement.spacedBy(GAP)) {
            @Composable
            fun label(text: String?, height: Dp) = Box(Modifier.height(height), Alignment.CenterStart) {
                if (text != null) Text(text, style = Archivo.label, color = LocalPalette.current.label, maxLines = 1, softWrap = false)
            }
            label(null, row)
            label(texts[R.string.table_wind], windRow)
            label(texts[R.string.table_gust], windRow)
            label(texts[R.string.table_direction], row)
            label(texts[R.string.table_rain], row)
            label(texts[R.string.table_waves], row)
            label(texts[R.string.table_period], row)
            label(texts[R.string.table_temperature, texts.temperatureUnit.symbol], row)
        }
        LazyRow(Modifier.weight(1f).testTag("hour-table"), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            itemsIndexed(hours, key = { _, hour -> hour.start.epochSecond }) { i, hour -> HourCell(hour, isNow = i == 0, row, windRow) }
        }
    }
}

@Composable
private fun HourCell(hour: HourForecast, isNow: Boolean, row: Dp, windRow: Dp) {
    val texts = LocalTexts.current
    val palette = LocalPalette.current
    val startsDay = texts.startsDay(hour.start)
    val column = 56.dp.scaled
    val title = when {
        isNow -> texts[R.string.table_now]
        startsDay -> texts.weekday(hour.start)
        else -> texts.hour(hour.start)
    }
    val rain = palette.rain(hour.rain)
    Box(Modifier.clearAndSetSemantics { contentDescription = texts.spoken(title, hour) }) {
        if (startsDay && !isNow) Box(Modifier.offset(x = (-2).dp).width(1.dp).fillMaxHeight().background(palette.line))
        Column(Modifier.width(column), Arrangement.spacedBy(GAP), Alignment.CenterHorizontally) {
            @Composable
            fun text(value: String, weight: Int, color: Color) = Box(Modifier.height(row), Alignment.Center) {
                FitText(value, Archivo.style(17.sp, weight), color = color)
            }
            @Composable
            fun wind(knots: Double?) {
                val color = palette.wind(knots)
                Box(Modifier.width(column).height(windRow).background(color.fill), Alignment.Center) {
                    FitText(texts.whole(knots), Archivo.cell, color = color.text)
                }
            }
            text(title, if (isNow || startsDay) 800 else 600, palette.text)
            wind(hour.windSpeed)
            wind(hour.windGust)
            Box(Modifier.height(row), Alignment.Center) { WindNeedle(hour.windDirection, 24.dp.scaled, palette.text) }
            Box(if (rain == null) Modifier else Modifier.width(column).background(rain.fill), Alignment.Center) {
                text(texts.decimal(hour.rain), if (rain == null) 500 else 800, rain?.text ?: palette.label)
            }
            text(texts.decimal(hour.waveHeight), 600, palette.text)
            text(texts.whole(hour.wavePeriod), 600, palette.label)
            text(texts.temperature(hour.temperature), 600, palette.text)
        }
    }
}

/** One hour in words, as the table is read by column. */
private fun Texts.spoken(title: String, hour: HourForecast): String {
    fun value(@StringRes label: Int, value: String) = "${this[label]} ${if (value == Texts.MISSING) this[R.string.value_missing] else value}"
    return listOf(
        title, value(R.string.table_wind, whole(hour.windSpeed)), value(R.string.table_gust, whole(hour.windGust)),
        value(R.string.table_direction, hour.windDirection?.let { name(CompassPoint.of(it)) } ?: Texts.MISSING),
        value(R.string.table_rain, decimal(hour.rain)), value(R.string.table_waves, decimal(hour.waveHeight)),
        value(R.string.table_period, whole(hour.wavePeriod)),
        "${this[R.string.table_temperature, temperatureUnit.symbol]} ${if (hour.temperature == null) this[R.string.value_missing] else temperature(hour.temperature)}",
    ).joinToString(". ")
}
