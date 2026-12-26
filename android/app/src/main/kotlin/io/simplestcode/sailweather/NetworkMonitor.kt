package io.simplestcode.sailweather

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper

class NetworkMonitor(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    val isOnline: Boolean get() = manager.activeNetwork != null

    /** With Data Saver on, only the user starts downloads on a network that is paid by use. */
    val isDataSaverOn: Boolean
        get() = manager.isActiveNetworkMetered && manager.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED

    /** [onChange] runs on the main thread. */
    fun start(onChange: (Boolean) -> Unit) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onChange(true)
            override fun onLost(network: Network) = onChange(false)
        }
        manager.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
        this.callback = callback
    }

    fun stop() {
        callback?.let(manager::unregisterNetworkCallback)
        callback = null
    }
}
