package io.simplestcode.sailweather.ui

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.simplestcode.sailweather.core.Coordinate
import io.simplestcode.sailweather.core.ForecastGrid
import java.io.File
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Geometry
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** What the map shows. A boat is a dot; the point chosen by a long press is a ring, so they differ even without colors. */
data class MapContent(
    val boat: Coordinate?,
    val chosen: Coordinate?,
    val area: ForecastGrid?,
    val isDark: Boolean,
    val language: String,
    /** Pixels covered by the panel and the system bars: left, top, right, bottom. */
    val padding: List<Int>,
    /** Changes when the user asks to go back to the boat. */
    val recenterCount: Int,
) {
    val target: Coordinate? get() = chosen ?: boat
}

@Composable
fun OfflineMap(content: MapContent, description: String, onLongPress: (Coordinate) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val controller = remember { MapController(context, content) }
    controller.onLongPress = onLongPress
    LaunchedEffect(controller) { controller.show(BasemapStyle.install(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(controller, lifecycle) {
        lifecycle.addObserver(controller)
        context.registerComponentCallbacks(controller)
        onDispose {
            lifecycle.removeObserver(controller)
            context.unregisterComponentCallbacks(controller)
            controller.destroy()
        }
    }
    AndroidView(factory = { controller.view }, modifier = modifier) {
        it.contentDescription = description
        controller.update(content)
    }
}

private class MapController(context: Context, private var content: MapContent) : LifecycleEventObserver, ComponentCallbacks2 {
    val view: MapView
    var onLongPress: (Coordinate) -> Unit = {}

    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var file: File? = null
    private var drawn: MapContent? = null
    private var isStarted = false
    private var isResumed = false
    private var isDestroyed = false

    init {
        MapLibre.getInstance(context)
        // Everything is on the device. This map never asks the network for anything.
        MapLibre.setConnected(false)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .camera(camera(content))
            .minZoomPreference(minimumZoom(content))
            .maxZoomPreference(MAXIMUM_ZOOM)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            .compassEnabled(false)
            .logoEnabled(false)
            .attributionEnabled(false) // Credits are in the details screen.
            .foregroundLoadColor(Color.parseColor(BasemapStyle.sea(content.isDark)))
        view = MapView(context, options)
        view.onCreate(null)
        view.getMapAsync { map ->
            if (isDestroyed) return@getMapAsync
            this.map = map
            map.moveCamera(CameraUpdateFactory.newCameraPosition(camera(content)))
            map.addOnMapLongClickListener { point ->
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onLongPress(Coordinate(point.latitude, point.wrap().longitude))
                true
            }
            loadStyle()
        }
    }

    /** The map may be ready before its file, or the other way round. */
    fun show(file: File) {
        this.file = file
        loadStyle()
    }

    private fun loadStyle() {
        val map = map ?: return
        val file = file ?: return
        style = null
        map.setStyle(Style.Builder().fromJson(BasemapStyle.json(file, content.isDark, content.language))) { style ->
            this.style = style
            drawn = null
            draw()
        }
    }

    fun update(new: MapContent) {
        val old = content
        if (new == old) return
        content = new
        val map = map ?: return
        if (new.isDark != old.isDark || new.language != old.language) loadStyle()
        // The first position may arrive after the map is on screen. Later ones never move a map the user is reading.
        // From far away the finger is not precise, so a point chosen there is brought closer.
        val firstTarget = old.target == null && new.target != null
        val chosenFromAfar = new.chosen != null && new.chosen != old.chosen && map.cameraPosition.zoom < AFAR_ZOOM
        if (new.recenterCount != old.recenterCount || firstTarget || chosenFromAfar) {
            map.setMinZoomPreference(minimumZoom(new))
            val update = CameraUpdateFactory.newCameraPosition(camera(new, if (chosenFromAfar && !firstTarget) CLOSER_ZOOM else BOAT_ZOOM))
            if (firstTarget) map.moveCamera(update) else map.animateCamera(update)
        } else if (new.padding != old.padding) {
            map.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(map.cameraPosition).padding(paddingOf(new)).build()))
        }
        draw()
    }

    private fun draw() {
        val style = style ?: return
        val last = drawn
        if (last == null || last.boat != content.boat) style.put(BasemapStyle.POSITION, content.boat?.let(::pointOf))
        if (last == null || last.chosen != content.chosen) style.put(BasemapStyle.CHOSEN, content.chosen?.let(::pointOf))
        if (last == null || last.area != content.area) {
            style.put(BasemapStyle.AREA, content.area?.let { grid ->
                val end = grid.side - 1
                LineString.fromLngLats(listOf(0 to 0, 0 to end, end to end, end to 0, 0 to 0).map { (row, column) -> pointOf(grid.point(row, column)) })
            })
        }
        drawn = content
    }

    private fun Style.put(source: String, shape: Geometry?) {
        getSourceAs<GeoJsonSource>(source)?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(shape).map { Feature.fromGeometry(it) }))
    }

    private fun pointOf(place: Coordinate) = Point.fromLngLat(place.longitude, place.latitude)

    // region Life of the view

    override fun onStateChanged(source: androidx.lifecycle.LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_START -> start()
            Lifecycle.Event.ON_RESUME -> resume()
            Lifecycle.Event.ON_PAUSE -> pause()
            Lifecycle.Event.ON_STOP -> stop()
            else -> Unit
        }
    }

    private fun start() { if (!isStarted && !isDestroyed) { isStarted = true; view.onStart() } }
    private fun resume() { if (!isResumed && !isDestroyed) { isResumed = true; view.onResume() } }
    private fun pause() { if (isResumed) { isResumed = false; view.onPause() } }
    private fun stop() { if (isStarted) { isStarted = false; view.onStop() } }

    fun destroy() {
        if (isDestroyed) return
        pause()
        stop()
        isDestroyed = true
        map = null
        style = null
        view.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Part of the interface")
    override fun onLowMemory() { if (!isDestroyed) view.onLowMemory() }

    @SuppressLint("SwitchIntDef")
    override fun onTrimMemory(level: Int) { if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && !isDestroyed) view.onLowMemory() }

    // endregion

    private companion object {
        const val BOAT_ZOOM = 8.3
        const val AFAR_ZOOM = 5.5
        const val CLOSER_ZOOM = 6.0
        const val MAXIMUM_ZOOM = 11.0

        /** Before the first position: the Atlantic, with the three coasts that have a forecast. */
        val OVERVIEW = LatLng(20.0, -45.0)
        const val OVERVIEW_ZOOM = 0.6

        /** Wide enough to go from one coast to another. */
        fun minimumZoom(content: MapContent) = if (content.target == null) 0.0 else 2.0

        fun paddingOf(content: MapContent) = content.padding.map { it.toDouble() }.toDoubleArray()

        fun camera(content: MapContent, zoom: Double = BOAT_ZOOM): CameraPosition = CameraPosition.Builder()
            .target(content.target?.let { LatLng(it.latitude, it.longitude) } ?: OVERVIEW)
            .zoom(if (content.target == null) OVERVIEW_ZOOM else zoom)
            .padding(paddingOf(content))
            .build()
    }
}
