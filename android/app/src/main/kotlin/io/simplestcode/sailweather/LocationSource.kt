package io.simplestcode.sailweather

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import io.simplestcode.sailweather.core.Coordinate
import io.simplestcode.sailweather.core.StoredPosition
import java.time.Instant

/**
 * Position while the app is open, from the system itself, without Google Play Services. Works without internet.
 * The providers may disagree, so each fix is compared with the last one by its age and accuracy.
 */
class LocationSource(private val context: Context, private val settings: Settings, private val fake: Coordinate?, private val alwaysDenied: Boolean) {
    /** Why there is no position, when it is something the user can change. */
    enum class Problem { NOT_ALLOWED, SWITCHED_OFF }

    var problem by mutableStateOf(if (alwaysDenied) Problem.NOT_ALLOWED else null)
        private set
    var onUpdate: (StoredPosition) -> Unit = {}

    private val manager = context.getSystemService(LocationManager::class.java)
    private val executor = ContextCompat.getMainExecutor(context)
    private var lastFix: Fix? = null
    private var isStarted = false

    private val listener = object : LocationListenerCompat {
        override fun onLocationChanged(location: Location) = receive(location)
    }

    /** Location switched on or off, for the whole device or for one provider. */
    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = listen()
    }

    private fun isAllowed(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** True before the user has answered the question of the system for the first time. */
    val shouldAsk: Boolean get() = !alwaysDenied && fake == null && !isAllowed(ACCESS_COARSE_LOCATION) && !settings.askedForPosition

    fun start() {
        if (alwaysDenied) return
        if (fake != null) {
            onUpdate(StoredPosition(fake, Instant.now()))
            return
        }
        if (!isStarted) {
            isStarted = true
            val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION).apply { addAction(LocationManager.MODE_CHANGED_ACTION) }
            ContextCompat.registerReceiver(context, changes, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        listen()
    }

    @SuppressLint("MissingPermission") // Android only asks for it to start.
    fun stop() {
        if (!isStarted) return
        isStarted = false
        context.unregisterReceiver(changes)
        LocationManagerCompat.removeUpdates(manager, listener)
    }

    /** Called again when the answer about the permission arrives, or when location is switched on or off. */
    @SuppressLint("MissingPermission") // Checked in the first lines.
    fun listen() {
        if (!isStarted) return
        LocationManagerCompat.removeUpdates(manager, listener)
        val isPrecise = isAllowed(ACCESS_FINE_LOCATION)
        if (!isPrecise && !isAllowed(ACCESS_COARSE_LOCATION)) {
            problem = if (settings.askedForPosition) Problem.NOT_ALLOWED else null
            return
        }
        problem = if (LocationManagerCompat.isLocationEnabled(manager)) null else Problem.SWITCHED_OFF

        val usable = buildList {
            // Before Android 12, the GPS refuses an app that has only the approximate permission.
            if (isPrecise || Build.VERSION.SDK_INT >= 31) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
        }.filter { it in manager.allProviders }
        usable.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }?.let(::receive)
        // The forecast changes over miles, so save battery.
        val request = LocationRequestCompat.Builder(INTERVAL_MILLIS)
            .setMinUpdateDistanceMeters(MINIMUM_DISTANCE_METERS)
            .setQuality(LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY)
            .build()
        for (provider in usable) LocationManagerCompat.requestLocationUpdates(manager, provider, request, executor, listener)
    }

    private fun receive(location: Location) {
        val fix = Fix(location.time, if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE)
        if (!fix.isBetterThan(lastFix)) return
        lastFix = fix
        onUpdate(StoredPosition(Coordinate(location.latitude, location.longitude), Instant.ofEpochMilli(location.time)))
    }

    /** Time and accuracy, in metres, of a position. */
    data class Fix(val time: Long, val accuracy: Float) {
        fun isBetterThan(last: Fix?): Boolean = when {
            last == null -> true
            time <= last.time -> false
            // A rough position from the network must not move the boat right after a good one from the GPS.
            else -> accuracy <= maxOf(last.accuracy, GOOD_ACCURACY_METERS) || time - last.time > FORGET_MILLIS
        }
    }

    private companion object {
        const val INTERVAL_MILLIS = 15_000L
        const val MINIMUM_DISTANCE_METERS = 50f
        const val GOOD_ACCURACY_METERS = 100f
        const val FORGET_MILLIS = 120_000L
    }
}
