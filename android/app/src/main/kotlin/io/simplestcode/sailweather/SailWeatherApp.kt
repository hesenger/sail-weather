package io.simplestcode.sailweather

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SailWeatherApp : Application(), Configuration.Provider {
    val settings by lazy { Settings(this) }
    private var model: AppModel? = null

    /** The options count only for the first call, which opens the database. */
    fun model(options: LaunchOptions = LaunchOptions()): AppModel = model ?: AppModel(this, settings, options).also { model = it }

    /** Only for tests, which open the app many times in one process. */
    fun closeModel() {
        model?.close()
        model = null
    }

    /** WorkManager starts when it is first used, not before the first screen. */
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    /** Android decides when this really runs. */
    fun scheduleRefresh() {
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(settings.syncIntervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setInitialDelay(settings.syncIntervalMinutes.toLong(), TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}

/** Refreshes the saved forecast at the last known position. The position itself is never read in the background. */
class RefreshWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        withContext(Dispatchers.Main) { (applicationContext as SailWeatherApp).model().syncInBackground() }
        // A failure is already saved, and the next period tries again.
        return Result.success()
    }
}
