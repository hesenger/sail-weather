package io.simplestcode.sailweather

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.simplestcode.sailweather.core.AppDatabase
import io.simplestcode.sailweather.core.AreaForecast
import io.simplestcode.sailweather.core.Coordinate
import io.simplestcode.sailweather.core.ForecastGrid
import io.simplestcode.sailweather.core.Gauge
import io.simplestcode.sailweather.core.NetworkPolicy
import io.simplestcode.sailweather.core.SyncEngine
import io.simplestcode.sailweather.core.SyncState
import io.simplestcode.sailweather.core.WeatherProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** A place with its own saved forecast and sync state: the boat, or a point chosen on the map. Used on the main thread. */
class SavedPlace(val database: AppDatabase, provider: WeatherProvider) {
    var coordinate by mutableStateOf<Coordinate?>(null)
    var forecast by mutableStateOf<AreaForecast?>(null)
        private set
    var syncState by mutableStateOf(SyncState())
        private set
    var gauges by mutableStateOf(emptyList<Gauge>())
        private set
    var isSyncing by mutableStateOf(false)
        private set

    private val engine = SyncEngine(database, provider)

    /** Delivers the saved data before returning. */
    fun observe(scope: CoroutineScope, onChange: () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { database.forecast.collect { forecast = it; onChange() } }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { database.syncState.collect { syncState = it; onChange() } }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { database.gauges.collect { gauges = it; onChange() } }
    }

    suspend fun sync(policy: NetworkPolicy) {
        if (isSyncing) return
        isSyncing = true
        try {
            // The place may change during a download, which was then for the previous one.
            while (true) {
                val center = coordinate ?: return
                engine.sync(center, policy)
                val current = coordinate ?: return
                if (current.distanceTo(center) < ForecastGrid.RECENTER_DISTANCE) return
            }
        } finally {
            isSyncing = false
        }
    }
}
