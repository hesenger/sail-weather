package io.simplestcode.sailweather

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import io.simplestcode.sailweather.ui.RootScreen
import io.simplestcode.sailweather.ui.SailTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as SailWeatherApp
    private lateinit var model: AppModel

    /** The system did not refuse to show its question before this one. */
    private var couldExplain = false
    private var wasAskedByUser = false
    private val askForPosition = registerForActivityResult(RequestMultiplePermissions()) { answers ->
        app.settings.askedForPosition = true
        model.location.listen()
        // Denied for good: Android answers without asking, so only its settings can change it.
        if (wasAskedByUser && answers.values.none { it } && !couldExplain && !canExplain()) open(ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val options = launchOptions(intent)
        options.appearance?.let { app.settings.appearance = it }
        options.language?.let { app.settings.chooseLanguage(it) }
        options.temperatureUnit?.let { app.settings.temperatureUnit = it }
        model = app.model(options)
        setContent {
            val isDark = when (app.settings.appearance) {
                Appearance.AUTOMATIC -> isSystemInDarkTheme()
                Appearance.LIGHT -> false
                Appearance.DARK -> true
            }
            LaunchedEffect(isDark) {
                val style = if (isDark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
                if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            }
            SailTheme(app.settings, isDark) { RootScreen(model, app.settings, ::allowPosition) }
        }
    }

    override fun onStart() {
        super.onStart()
        app.settings.refreshLanguage()
        model.becomeActive()
        if (model.location.shouldAsk) ask(byUser = false)
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        model.enterBackground()
        app.scheduleRefresh()
    }

    private fun canExplain() = shouldShowRequestPermissionRationale(ACCESS_COARSE_LOCATION)

    private fun ask(byUser: Boolean) {
        couldExplain = canExplain()
        wasAskedByUser = byUser
        askForPosition.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
    }

    /** The button shown while there is no position. */
    private fun allowPosition() {
        if (model.location.problem == LocationSource.Problem.SWITCHED_OFF) open(ACTION_LOCATION_SOURCE_SETTINGS) else ask(byUser = true)
    }

    private fun open(action: String, uri: String? = null) {
        try {
            startActivity(Intent(action, uri?.let(Uri::parse)))
        } catch (_: ActivityNotFoundException) {
            // Some devices have no such screen. The text already says what to change.
        }
    }
}
