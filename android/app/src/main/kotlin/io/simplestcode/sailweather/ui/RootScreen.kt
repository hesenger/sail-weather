package io.simplestcode.sailweather.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.simplestcode.sailweather.Appearance
import io.simplestcode.sailweather.AppModel
import io.simplestcode.sailweather.R
import io.simplestcode.sailweather.Settings
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The layout depends only on the size of the window, never on the device. */
enum class LayoutKind {
    WIDE, MEDIUM, COMPACT;

    companion object {
        fun of(width: Dp, height: Dp) = when {
            width >= 900.dp && height >= 500.dp -> WIDE
            width >= 600.dp -> MEDIUM
            else -> COMPACT
        }
    }
}

enum class SheetPosition {
    PEEK, MIDDLE, FULL;

    /** The smallest panel grows with the name of the chosen point, so the numbers stay visible. */
    fun height(total: Dp, extra: Dp): Dp = when (this) {
        PEEK -> min(196.dp + extra, total * 0.5f)
        MIDDLE -> total * 0.56f
        FULL -> total * 0.92f
    }
}

@Composable
fun RootScreen(model: AppModel, settings: Settings, allowPosition: () -> Unit) {
    val palette = LocalPalette.current
    val texts = LocalTexts.current
    var recenterCount by remember { mutableIntStateOf(0) }
    var isPanelOpen by rememberSaveable { mutableStateOf(true) }
    var sheetPosition by rememberSaveable { mutableStateOf(SheetPosition.MIDDLE) }
    var showsDetails by rememberSaveable { mutableStateOf(false) }
    var showsSearch by rememberSaveable { mutableStateOf(false) }

    fun returnToBoat() {
        model.returnToBoat()
        recenterCount += 1
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(palette.panel)) {
        // Without the keyboard, which covers the map but never changes the layout.
        val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
        val left = bars.calculateStartPadding(LayoutDirection.Ltr)
        val right = bars.calculateEndPadding(LayoutDirection.Ltr)
        val top = bars.calculateTopPadding()
        val bottom = bars.calculateBottomPadding()
        val width = maxWidth - left - right
        val height = maxHeight - top - bottom
        val layout = LayoutKind.of(width, height)
        val panelWidth = if (layout == LayoutKind.WIDE) min(460.dp, width * 0.38f) else min(380.dp, width * 0.48f)
        val isSidePanelVisible = layout == LayoutKind.WIDE || (layout == LayoutKind.MEDIUM && isPanelOpen)
        val sheetExtra = if (model.chosenPoint == null) 0.dp else CHOSEN_HEADER_HEIGHT
        val sheetHeight = sheetPosition.height(height, sheetExtra) + bottom

        val mapPadding = with(LocalDensity.current) {
            when {
                layout == LayoutKind.COMPACT -> listOf(0, top.roundToPx(), 0, if (sheetPosition == SheetPosition.FULL) 0 else sheetHeight.roundToPx())
                isSidePanelVisible -> listOf(0, 0, (panelWidth + right).roundToPx(), 0)
                else -> listOf(0, 0, 0, 0)
            }
        }
        val controls: @Composable (PaddingValues) -> Unit = { padding ->
            Controls(
                model, settings, layout, isPanelOpen, Modifier.padding(padding).padding(12.dp),
                togglePanel = { isPanelOpen = !isPanelOpen }, showDetails = { showsDetails = true },
                showSearch = { showsSearch = true }, returnToBoat = ::returnToBoat,
            )
        }
        val panel = @Composable { NowPanel(model, { showsDetails = true }, allowPosition) }
        val header = @Composable { ChosenPlaceHeader(model, ::returnToBoat) }

        // The same map stays on screen in every layout, so resizing keeps its position.
        // Behind the details and the search, nothing is read aloud.
        Box(Modifier.fillMaxSize().then(if (showsDetails || showsSearch) Modifier.clearAndSetSemantics {} else Modifier)) {
            OfflineMap(
                MapContent(
                    model.position?.coordinate, model.chosenPoint, if (model.place == null) null else model.forecast?.grid,
                    palette.isDark, texts.language, mapPadding, recenterCount,
                ),
                texts[R.string.map_title],
                onLongPress = { point ->
                    settings.knowsLongPress = true
                    model.choose(point)
                },
                Modifier.fillMaxSize().testTag("map"),
            )
            if (layout == LayoutKind.COMPACT) {
                controls(PaddingValues(left, top, right, sheetHeight.coerceAtMost(height * 0.6f + bottom)))
                BottomPanel(sheetPosition, { sheetPosition = it }, height, sheetExtra, bottom, Modifier.align(Alignment.BottomCenter), header, panel)
            } else {
                controls(PaddingValues(left, top, right + if (isSidePanelVisible) panelWidth else 0.dp, bottom))
                val slide = tween<androidx.compose.ui.unit.IntOffset>(200)
                AnimatedVisibility(
                    isSidePanelVisible, Modifier.align(Alignment.CenterEnd),
                    enter = slideInHorizontally(slide) { it }, exit = slideOutHorizontally(slide) { it },
                ) {
                    Column(Modifier.width(panelWidth + right).fillMaxHeight().background(palette.panel).padding(top = top, end = right)) {
                        header()
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("panel").padding(bottom = bottom + 16.dp)) { panel() }
                    }
                }
            }
        }
        DetailsOverlay(showsDetails, model, settings, close = { showsDetails = false })
        SearchOverlay(showsSearch, model, close = { showsSearch = false }) { place ->
            showsSearch = false
            model.choose(place)
            // The map goes there, and is not behind the panel.
            recenterCount += 1
            if (sheetPosition == SheetPosition.FULL) sheetPosition = SheetPosition.MIDDLE
        }
    }
}

@Composable
private fun Controls(
    model: AppModel, settings: Settings, layout: LayoutKind, isPanelOpen: Boolean, modifier: Modifier,
    togglePanel: () -> Unit, showDetails: () -> Unit, showSearch: () -> Unit, returnToBoat: () -> Unit,
) {
    val palette = LocalPalette.current
    val texts = LocalTexts.current
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (layout == LayoutKind.MEDIUM) {
            MapButton(
                if (isPanelOpen) R.drawable.ic_sidebar_simple_bold else R.drawable.ic_list_bullets_bold,
                texts[if (isPanelOpen) R.string.panel_hide else R.string.panel_show], "toggle-panel", Modifier.align(Alignment.End), togglePanel,
            )
        }
        Spacer(Modifier.weight(1f))
        if (!settings.knowsLongPress && model.chosenPoint == null && model.hours.isNotEmpty()) {
            val close = texts[R.string.action_close]
            Row(
                Modifier.padding(bottom = 8.dp).shadow(4.dp, RoundedCornerShape(24.dp)).background(palette.panel)
                    .clickable(onClickLabel = close, role = Role.Button) { settings.knowsLongPress = true }
                    .padding(horizontal = 16.dp, vertical = 10.dp).testTag("map-hint"),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Text(texts[R.string.map_hint], Modifier.weight(1f, fill = false), style = Archivo.label)
                SailIcon(R.drawable.ic_x_bold, size = 18.dp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // One tap between sun and night, without opening settings.
            MapButton(
                if (palette.isDark) R.drawable.ic_sun_fill else R.drawable.ic_moon_fill,
                texts[if (palette.isDark) R.string.appearance_to_light else R.string.appearance_to_dark], "toggle-appearance",
            ) { settings.appearance = if (palette.isDark) Appearance.LIGHT else Appearance.DARK }
            MapButton(R.drawable.ic_gear_fill, texts[R.string.settings_open], "open-details", onClick = showDetails)
            Spacer(Modifier.weight(1f))
            MapButton(R.drawable.ic_magnifying_glass_bold, texts[R.string.search_open], "open-search", onClick = showSearch)
            MapButton(R.drawable.ic_crosshair_simple_bold, texts[R.string.map_recenter], "recenter", onClick = returnToBoat)
        }
    }
}

@Composable
private fun MapButton(@DrawableRes icon: Int, label: String, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        modifier.size(60.dp).shadow(4.dp, CircleShape).background(palette.panel).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }.testTag(tag),
        Alignment.Center,
    ) { SailIcon(icon, size = 28.dp, tint = palette.action) }
}

/**
 * Bottom panel dragged between three heights, from anywhere on it. The map behind stays usable.
 * It only scrolls when open to the top and still too small for its content: large text or a small screen.
 */
@Composable
private fun BottomPanel(
    position: SheetPosition, onPosition: (SheetPosition) -> Unit, total: Dp, extra: Dp, bottomInset: Dp, modifier: Modifier,
    header: @Composable () -> Unit, content: @Composable () -> Unit,
) {
    val palette = LocalPalette.current
    val description = LocalTexts.current[R.string.panel_handle]
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    fun pixels(position: SheetPosition) = with(density) { position.height(total, extra).toPx() }
    val target = pixels(position)
    val visible = remember { Animatable(target) }
    LaunchedEffect(target) { visible.animateTo(target, tween(250)) }
    val lowest = with(density) { 120.dp.toPx() }
    val highest = with(density) { total.toPx() } * 0.94f
    val inset = with(density) { bottomInset.toPx() }
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    val scroll = rememberScrollState()
    LaunchedEffect(position) { if (position != SheetPosition.FULL) scroll.scrollTo(0) }
    fun drag(delta: Float) { scope.launch { visible.snapTo((visible.value - delta).coerceIn(lowest, highest)) } }
    suspend fun settle(velocity: Float) {
        // Where the finger would have taken it.
        val end = visible.value - velocity * 0.2f
        val nearest = SheetPosition.entries.minBy { abs(pixels(it) - end) }
        onPosition(nearest)
        visible.animateTo(pixels(nearest), tween(250))
    }
    val full by rememberUpdatedState(pixels(SheetPosition.FULL))
    val currentDrag by rememberUpdatedState(::drag)
    val currentSettle by rememberUpdatedState<suspend (Float) -> Unit> { settle(it) }
    // While the content scrolls: at its beginning, pulling down closes the panel.
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0 || visible.value >= full) return Offset.Zero
                currentDrag(available.y)
                return Offset(0f, available.y)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
                currentDrag(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (visible.value >= full) return Velocity.Zero
                currentSettle(available.y)
                return available
            }
        }
    }
    Column(
        // Read while placing, so a drag does not compose the panel again.
        modifier.fillMaxWidth().layout { measurable, constraints ->
            val height = (visible.value + inset).roundToInt()
            val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
            layout(placeable.width, height) { placeable.place(0, 0) }
        }.shadow(12.dp, shape).clip(shape).background(palette.panel)
            .draggable(rememberDraggableState(::drag), Orientation.Vertical, onDragStopped = { settle(it) }),
    ) {
        Box(
            Modifier.fillMaxWidth().height(32.dp)
                .clickable(role = Role.Button) { onPosition(if (position == SheetPosition.MIDDLE) SheetPosition.PEEK else SheetPosition.MIDDLE) }
                .semantics {
                    contentDescription = description
                    if (position != SheetPosition.FULL) expand { onPosition(SheetPosition.entries[position.ordinal + 1]); true }
                    if (position != SheetPosition.PEEK) collapse { onPosition(SheetPosition.entries[position.ordinal - 1]); true }
                }.testTag("panel-handle"),
            Alignment.Center,
        ) { Box(Modifier.size(48.dp, 6.dp).background(palette.line, CircleShape)) }
        header()
        Column(
            Modifier.weight(1f).nestedScroll(connection).verticalScroll(scroll, enabled = position == SheetPosition.FULL)
                .testTag("panel").padding(bottom = bottomInset + 16.dp),
        ) { content() }
    }
}
