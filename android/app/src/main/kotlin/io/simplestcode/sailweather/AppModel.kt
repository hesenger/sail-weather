package io.simplestcode.sailweather

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.simplestcode.sailweather.core.AppDatabase
import io.simplestcode.sailweather.core.AreaForecast
import io.simplestcode.sailweather.core.Coordinate
import io.simplestcode.sailweather.core.ForecastGrid
import io.simplestcode.sailweather.core.Gauge
import io.simplestcode.sailweather.core.HourForecast
import io.simplestcode.sailweather.core.MeasuredRain
import io.simplestcode.sailweather.core.NetworkPolicy
import io.simplestcode.sailweather.core.Place
import io.simplestcode.sailweather.core.PlaceFinder
import io.simplestcode.sailweather.core.StoredPosition
import io.simplestcode.sailweather.core.SyncSchedule
import io.simplestcode.sailweather.core.SyncState
import io.simplestcode.sailweather.core.SyncStatus
import io.simplestcode.sailweather.core.TileProvider
import io.simplestcode.sailweather.ui.BasemapStyle
import java.time.Duration
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds what the screens show. Every value comes from the local database; the network only feeds the database.
 * One for the whole process, used on the main thread.
 */
class AppModel(context: Context, private val settings: Settings, options: LaunchOptions) {
    var position by mutableStateOf<StoredPosition?>(null)
        private set
    var isOnline by mutableStateOf(true)
        private set
    var now: Instant by mutableStateOf(Instant.now())
        private set

    /** Hours at the place on screen, from the current one. Prepared here so that drawing never computes. */
    var hours by mutableStateOf(emptyList<HourForecast>())
        private set

    /** The gauge behind the rain of the current hour. Null when that is the forecast. */
    var gauge by mutableStateOf<Gauge?>(null)
        private set

    /** The place found by name, while it is the chosen point. */
    var chosenPlace by mutableStateOf<Place?>(null)
        private set

    var syncIntervalMinutes: Int
        get() = settings.syncIntervalMinutes
        set(value) {
            settings.syncIntervalMinutes = value
            scheduleNextSync()
        }
    private val syncInterval: Duration get() = Duration.ofMinutes(syncIntervalMinutes.toLong())

    val location = LocationSource(context, settings, options.fakePosition, options.deniesPosition)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val network = NetworkMonitor(context)

    /** Saved apart, so looking at another place never drops the forecast of the boat. */
    private val boat: SavedPlace
    private val chosen: SavedPlace
    private val places: Deferred<PlaceFinder?>
    private var nextSync: Job? = null
    private var ticker: Job? = null
    private var isActive = false

    init {
        val started = SystemClock.elapsedRealtime()
        val provider = options.provider ?: TileProvider { network.isDataSaverOn }
        fun place(name: String): SavedPlace {
            if (options.resetsDatabase) context.deleteDatabase(name)
            return SavedPlace(AppDatabase(context, name), provider)
        }
        boat = place(options.databaseName)
        chosen = place("chosen-" + options.databaseName)
        isOnline = !options.isOffline && network.isOnline
        position = boat.database.lastPosition
        boat.coordinate = position?.coordinate
        chosen.coordinate = chosen.database.lastPosition?.coordinate

        places = scope.async {
            runCatching { BasemapStyle.install(context).let { withContext(Dispatchers.IO) { PlaceFinder(it) } } }
                .onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
        chosenPoint?.let { point ->
            scope.launch {
                val place = places.await()?.placeAt(point)
                if (chosenPoint == point) chosenPlace = place
            }
        }

        // Both calls deliver the saved data before returning.
        for (place in listOf(boat, chosen)) place.observe(scope, ::savedDataChanged)
        location.onUpdate = ::receive
        if (!options.isOffline) network.start(::networkChanged)
        Log.i("SailWeather", "Saved data ready in ${SystemClock.elapsedRealtime() - started} ms")
    }

    /** Only for tests, which open the app many times in one process. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun close() {
        enterBackground()
        network.stop()
        if (places.isCompleted && !places.isCancelled) places.getCompleted()?.close()
        scope.cancel()
        boat.database.close()
        chosen.database.close()
    }

    // region Where

    /**
     * The point the forecast is for: the one chosen on the map, or the boat.
     * Without either there is none, and nothing is downloaded.
     */
    val place: Coordinate? get() = chosenPoint ?: position?.coordinate
    val chosenPoint: Coordinate? get() = chosen.coordinate

    /** Nautical miles from the boat to the chosen point. */
    val chosenDistance: Double?
        get() {
            val point = chosenPoint ?: return null
            return position?.coordinate?.distanceTo(point)
        }

    /** Near the boat, the forecast already saved for it is used, with or without internet. */
    private val needsOwnForecast: Boolean get() = chosenPoint?.let { !boat.covers(it) } ?: false
    private val shown: SavedPlace get() = if (needsOwnForecast) chosen else boat
    private val inUse: List<SavedPlace> get() = if (needsOwnForecast) listOf(boat, chosen) else listOf(boat)

    val forecast: AreaForecast? get() = shown.forecast
    val syncState: SyncState get() = shown.syncState
    val isSyncing: Boolean get() = shown.isSyncing
    val isOutsideArea: Boolean
        get() {
            val place = place ?: return false
            return forecast != null && !shown.covers(place)
        }

    private fun SavedPlace.covers(place: Coordinate) = forecast?.let { place in it.grid } ?: false

    suspend fun findPlaces(text: String): List<Place> = places.await()?.search(text, position?.coordinate).orEmpty()

    fun choose(place: Place) = choose(place.coordinate, place)

    fun choose(point: Coordinate, place: Place? = null) {
        chosen.coordinate = point
        chosenPlace = place
        refreshDerived()
        scope.launch { chosen.database.savePosition(StoredPosition(point, Instant.now())) }
        // Starts before the next frame, so the result of a previous point is never shown for this one.
        if (needsOwnForecast) launchSync(listOf(chosen), NetworkPolicy.USER_INITIATED)
    }

    fun returnToBoat() {
        if (chosenPoint == null) return
        chosen.coordinate = null
        chosenPlace = null
        refreshDerived()
        scope.launch { chosen.database.clearPosition() }
    }

    // endregion
    // region Sync

    val status: SyncStatus get() = SyncStatus.of(syncState, forecast, isSyncing, isOnline, syncInterval, now)

    val nextSyncAt: Instant? get() = if (syncState.lastAttemptAt == null) null else nextSyncOf(shown)

    private fun nextSyncOf(place: SavedPlace) = SyncSchedule.nextSync(place.syncState, syncInterval)

    fun syncNow() = launchSync(inUse, NetworkPolicy.USER_INITIATED)

    suspend fun syncInBackground() = sync(inUse, NetworkPolicy.AUTOMATIC)

    private fun launchSync(places: List<SavedPlace>, policy: NetworkPolicy) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { sync(places, policy) }
    }

    private suspend fun sync(places: List<SavedPlace>, policy: NetworkPolicy) {
        places.map { place -> scope.launch(start = CoroutineStart.UNDISPATCHED) { place.sync(policy) } }.joinAll()
        now = Instant.now()
        scheduleNextSync()
    }

    fun becomeActive() {
        now = Instant.now()
        if (isActive) return
        isActive = true
        location.start()
        refreshDerived()
        // Coming back to the app always checks, except right after a sync.
        val due = inUse.filter { place -> place.syncState.lastSuccessAt?.let { Duration.between(it, now).seconds >= 60 } ?: true }
        if (due.isNotEmpty() && isOnline) launchSync(due, NetworkPolicy.AUTOMATIC) else scheduleNextSync()
        ticker = scope.launch {
            while (true) {
                delay(20.seconds)
                now = Instant.now()
                refreshDerived()
            }
        }
    }

    fun enterBackground() {
        isActive = false
        location.stop()
        ticker?.cancel()
        nextSync?.cancel()
    }

    private fun scheduleNextSync() {
        nextSync?.cancel()
        if (!isActive || !isOnline) return
        val date = inUse.filter { it.coordinate != null }.minOfOrNull(::nextSyncOf) ?: return
        nextSync = scope.launch {
            delay(maxOf(Duration.ofSeconds(5), Duration.between(Instant.now(), date)).toKotlinDuration())
            // Runs in its own job: scheduling the next one cancels this one.
            launchSync(inUse.filter { nextSyncOf(it) <= Instant.now() }, NetworkPolicy.AUTOMATIC)
        }
    }

    private fun networkChanged(online: Boolean) {
        if (online == isOnline) return
        isOnline = online
        if (online && isActive) launchSync(inUse, NetworkPolicy.AUTOMATIC) else nextSync?.cancel()
    }

    // endregion
    // region Incoming values

    private fun savedDataChanged() {
        refreshDerived()
        // The boat moved away and its forecast no longer covers the chosen point.
        val point = chosenPoint
        if (isActive && needsOwnForecast && point != null && !chosen.covers(point) && isOnline && !chosen.isSyncing &&
            chosen.syncState.consecutiveFailures == 0
        ) {
            launchSync(listOf(chosen), NetworkPolicy.AUTOMATIC)
        }
    }

    private fun receive(position: StoredPosition) {
        val previous = this.position
        this.position = position
        boat.coordinate = position.coordinate
        refreshDerived()
        val hasMoved = previous == null || previous.coordinate.distanceTo(position.coordinate) > 0.05
        val isOld = previous == null || Duration.between(previous.recordedAt, position.recordedAt).seconds > 60
        if (hasMoved || isOld) scope.launch { boat.database.savePosition(position) }
        val isFar = boat.forecast?.let { it.grid.center.distanceTo(position.coordinate) >= ForecastGrid.RECENTER_DISTANCE } ?: true
        if (isFar && isOnline && !boat.isSyncing && boat.syncState.consecutiveFailures == 0) {
            launchSync(listOf(boat), NetworkPolicy.AUTOMATIC)
        }
    }

    private fun refreshDerived() {
        val place = place
        val hours = if (place == null) emptyList() else forecast?.hours(place, now).orEmpty()
        // What was measured takes the place of what was expected, only in the current hour.
        val gauge = place?.let { MeasuredRain.near(shown.gauges, it, now) }.takeIf { hours.isNotEmpty() }
        this.gauge = gauge
        this.hours = if (gauge == null) hours else listOf(hours.first().copy(rain = gauge.rain)) + hours.drop(1)
    }

    // endregion
}
