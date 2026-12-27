package io.simplestcode.sailweather.ui

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The style of the offline map: coast, lakes and cities, only to see where the boat is.
 * Everything it points to is inside the app.
 */
object BasemapStyle {
    const val POSITION = "position"
    const val CHOSEN = "chosen"
    const val AREA = "area"

    fun sea(isDark: Boolean) = if (isDark) "#06121b" else "#a8d3ee"

    /** MapLibre opens the map as a SQLite file, which cannot be inside the package, so each version of the app copies it once. */
    suspend fun install(context: Context): File = copying.withLock { withContext(Dispatchers.IO) { copy(context) } }

    /** The map and the search ask for the file at the same time. */
    private val copying = Mutex()

    private fun copy(context: Context): File {
        val folder = File(context.noBackupFilesDir, "map").apply { mkdirs() }
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val map = File(folder, "basemap-$version.mbtiles")
        if (!map.exists()) {
            folder.listFiles()?.forEach { it.delete() }
            // Moved into place when complete, so an interrupted copy is never used.
            val file = AtomicFile(map)
            val output = file.startWrite()
            try {
                context.assets.open("basemap.mbtiles").use { it.copyTo(output, 256 * 1024) }
                file.finishWrite(output)
            } catch (error: Exception) {
                file.failWrite(output)
                throw error
            }
        }
        return map
    }

    fun json(map: File, isDark: Boolean, language: String): String {
        val sea = sea(isDark)
        val land = if (isDark) "#1d2521" else "#fbf6e6"
        val coast = if (isDark) "#7f9d8f" else "#2f4a3e"
        val text = if (isDark) "#d9ded8" else "#101815"
        val seaText = if (isDark) "#9cc9e6" else "#003a5c"
        val halo = if (isDark) "#000000" else "#ffffff"
        val area = if (isDark) "#00d2e0" else "#0088ff"
        val boat = if (isDark) "#ff4245" else "#ff383c"
        val chosen = if (isDark) "#82bbff" else "#0033a0"

        fun points(id: String) = """"$id": {"type": "geojson", "data": {"type": "FeatureCollection", "features": []}}"""

        // Names in the language of the interface. English is the fallback, as the fonts have only Latin letters.
        fun label(id: String, layer: String, filter: String, font: String, sizes: String, color: String) = """
            {"id": "$id", "type": "symbol", "source": "base", "source-layer": "$layer", "minzoom": 5, "filter": $filter,
             "layout": {"text-field": ["coalesce", ["get", "name:$language"], ["get", "name:en"], ["get", "name"]],
                        "text-font": ["$font"], "text-size": ["interpolate", ["linear"], ["zoom"], $sizes],
                        "text-max-width": 8, "text-padding": 6},
             "paint": {"text-color": "$color", "text-halo-color": "$halo", "text-halo-width": 1.4}}"""

        return """
        {
          "version": 8,
          "glyphs": "asset://fonts/{fontstack}/{range}.pbf",
          "sources": {
            "base": {"type": "vector", "url": "mbtiles://${Uri.encode(map.path, "/")}"},
            ${points(AREA)}, ${points(POSITION)}, ${points(CHOSEN)}
          },
          "layers": [
            {"id": "background", "type": "background", "paint": {"background-color": "$sea"}},
            {"id": "land", "type": "fill", "source": "base", "source-layer": "earth",
             "paint": {"fill-color": "$land", "fill-outline-color": "$coast"}},
            {"id": "lakes", "type": "fill", "source": "base", "source-layer": "lakes", "minzoom": 4, "paint": {"fill-color": "$sea"}},
            {"id": "coast", "type": "line", "source": "base", "source-layer": "earth", "minzoom": 5,
             "paint": {"line-color": "$coast", "line-width": 1}},
            ${label("cities", "places", """["==", ["get", "kind"], "locality"]""", "Noto Sans Regular", "6, 11, 12, 15", text)},
            ${label("seas", "water", """["has", "name"]""", "Noto Sans Medium", "6, 12, 11, 16", seaText)},
            {"id": "area-outline", "type": "line", "source": "$AREA",
             "paint": {"line-color": "$area", "line-width": 1.5, "line-dasharray": [4, 3]}},
            {"id": "position", "type": "circle", "source": "$POSITION",
             "paint": {"circle-radius": 9, "circle-color": "$boat", "circle-stroke-color": "#ffffff", "circle-stroke-width": 3}},
            {"id": "chosen", "type": "circle", "source": "$CHOSEN",
             "paint": {"circle-radius": 10, "circle-color": "#ffffff", "circle-stroke-color": "$chosen", "circle-stroke-width": 6}}
          ]
        }"""
    }
}
