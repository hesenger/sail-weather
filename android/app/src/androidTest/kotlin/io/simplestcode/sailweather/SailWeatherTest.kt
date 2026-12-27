package io.simplestcode.sailweather

import android.app.UiAutomation
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.simplestcode.sailweather.core.AppDatabase
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opens the real app with fake weather. The same scenarios as SailWeatherUITests of the iOS app. */
@RunWith(AndroidJUnit4::class)
class SailWeatherTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as SailWeatherApp
    private val database = "uitest-${UUID.randomUUID()}.sqlite"
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun forgetTheUser() = instrumentation.runOnMainSync {
        app.settings.knowsLongPress = false
        app.settings.appearance = Appearance.LIGHT
        app.settings.syncIntervalMinutes = 60
    }

    @After fun cleanUp() {
        terminate()
        app.deleteDatabase(database)
        app.deleteDatabase("chosen-$database")
        instrumentation.runOnMainSync { app.settings.chooseLanguage(Language.AUTOMATIC) }
    }

    private fun launch(weather: String, position: String = "-23.1,-44.25", language: Language = Language.PORTUGUESE) {
        terminate()
        val intent = Intent(app, MainActivity::class.java)
            .putExtra("databaseName", database).putExtra("fakeWeather", weather).putExtra("fakePosition", position)
            .putExtra("language", language.tag)
        scenario = ActivityScenario.launch(intent)
    }

    /** Closes the screen, the model and the databases, so the next launch reads everything from the disk again. */
    private fun terminate() {
        scenario?.close()
        scenario = null
        instrumentation.runOnMainSync { app.closeModel() }
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(tag: String, seconds: Long = 10) = compose.waitUntil("$tag appears", seconds * 1000) { exists(tag) }
    private fun waitForNo(tag: String, seconds: Long = 5) = compose.waitUntil("$tag goes away", seconds * 1000) { !exists(tag) }
    private fun waitForText(text: String, seconds: Long = 10) =
        compose.waitUntil("'$text' appears", seconds * 1000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(tag: String) = compose.onNodeWithTag(tag).performClick()

    /** What TalkBack reads. */
    private fun label(tag: String): String {
        val config = compose.onNodeWithTag(tag).fetchSemanticsNode().config
        return config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
            ?: config[SemanticsProperties.Text].joinToString(" ") { it.text }
    }

    private fun waitForLabel(tag: String, text: String, seconds: Long = 10) =
        compose.waitUntil("'$text' in $tag", seconds * 1000) { exists(tag) && label(tag).contains(text, ignoreCase = true) }

    private fun mapPoint(x: Float, y: Float): Offset {
        val bounds = compose.onNodeWithTag("map").fetchSemanticsNode().boundsInWindow
        return Offset(bounds.left + bounds.width * x, bounds.top + bounds.height * y)
    }

    /** The map listens to real touches with real time, not to the ones of the test clock. */
    private fun touchMap(x: Float, y: Float, toY: Float = y, holdMillis: Long = 0) {
        fun at(share: Float) = mapPoint(x, share)
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, point: Offset) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, point.x, point.y, 0)
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, at(y))
        SystemClock.sleep(holdMillis)
        if (toY != y) for (step in 1..20) {
            send(MotionEvent.ACTION_MOVE, at(y + (toY - y) * step / 20))
            SystemClock.sleep(16)
        }
        send(MotionEvent.ACTION_UP, at(toY))
        compose.waitForIdle()
    }

    /** The map draws after the panel, so a touch may come before it is ready. */
    private fun holdMap(x: Float, y: Float) {
        repeat(5) {
            SystemClock.sleep(1000)
            touchMap(x, y, holdMillis = 900)
            if (exists("chosen-place")) return
        }
        waitFor("chosen-place", seconds = 2)
    }

    @Test fun syncThenOpenOfflineWithSavedData() {
        launch("ok")
        waitFor("wind-now")
        val wind = label("wind-now")
        assertNotNull(wind.toIntOrNull())

        launch("offline")
        waitFor("wind-now", seconds = 5)
        assertEquals(wind, label("wind-now"))
        waitForLabel("sync-badge", "Sem internet")
    }

    @Test fun failedSyncKeepsDataAndExplains() {
        launch("ok")
        waitFor("wind-now")

        // Far enough to download again, with a broken answer.
        launch("invalid", position = "-23.4,-44.25")
        waitFor("wind-now", seconds = 5)
        tap("sync-badge")
        tap("sync-now")
        waitForText("A previsão veio incompleta e foi recusada. Os dados salvos foram mantidos.")
        tap("close-details")
        waitForNo("close-details")
        waitForLabel("sync-badge", "Falha")
        assertTrue(exists("wind-now"))
    }

    @Test fun emptyStateWithoutInternet() {
        launch("offline")
        waitFor("sync-now-empty", seconds = 5)
        compose.onNodeWithText("Ainda sem previsão salva").assertIsDisplayed()
        assertTrue(!exists("wind-now"))
    }

    @Test fun slowNetworkShowsProgressThenUpdatesTheBadge() {
        launch("slow")
        waitForLabel("sync-badge", "Sincronizando", seconds = 4)
        waitForText("Baixando a previsão")
        waitFor("wind-now", seconds = 20)
        waitForLabel("sync-badge", "agora")
    }

    @Test fun oneTapSwitchesBetweenSunAndNight() {
        launch("ok")
        waitFor("toggle-appearance")
        repeat(3) {
            waitForLabel("toggle-appearance", "Mudar para o modo noite", seconds = 3)
            tap("toggle-appearance")
            waitForLabel("toggle-appearance", "Mudar para o modo sol", seconds = 3)
            tap("toggle-appearance")
        }
        tap("toggle-appearance")
        // Saved for the next time.
        launch("offline")
        waitForLabel("toggle-appearance", "Mudar para o modo sol")
    }

    @Test fun withoutPositionAsksForTheGps() {
        launch("ok", position = "denied")
        waitFor("no-position")
        waitForText("Libere o GPS")
        swipe("panel", up = true) // The small panel may hide the button.
        compose.onNodeWithTag("open-settings").assertIsDisplayed().assertHasClickAction()
        waitForText("Toque e segure no mapa para ver a previsão de outro lugar.")
        SystemClock.sleep(3000)
        assertTrue(!exists("wind-now"))
    }

    @Test fun holdingTheMapShowsAPlaceNearby() {
        launch("ok")
        waitFor("wind-now")
        waitFor("map-hint")
        holdMap(0.3f, 0.25f)
        waitForLabel("chosen-place", "Ponto no mapa", seconds = 3)
        waitForLabel("chosen-place", "MN de você", seconds = 3)
        assertTrue(exists("wind-now"))
        assertTrue(!exists("map-hint"))
        // The forecast saved for the boat already covers this place.
        val state = chosenDatabase { it.readSyncState() to it.readForecast() }
        assertEquals(null, state.first.lastAttemptAt)
        assertEquals(null, state.second)

        tap("recenter")
        waitForNo("chosen-place", seconds = 3)
        assertTrue(exists("wind-now"))
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y

    private fun swipe(tag: String, up: Boolean) {
        compose.onNodeWithTag(tag).performTouchInput { if (up) swipeUp(durationMillis = 100) else swipeDown(durationMillis = 100) }
        compose.waitForIdle()
    }

    /** The whole panel is its own handle: up opens it, down closes it, and the content never scrolls inside. */
    @Test fun draggingTheContentMovesThePanel() {
        launch("ok")
        waitFor("wind-now")
        compose.waitForIdle()
        val middle = top("panel-handle")
        val gap = top("wind-now") - middle
        fun assertNotScrolled() = assertEquals("the content scrolled", gap, top("wind-now") - top("panel-handle"), 1f)

        swipe("hour-table", up = true)
        val full = top("panel-handle")
        assertTrue("$full is not above $middle", full < middle - 100)
        assertNotScrolled()
        // Sideways still belongs to the hours.
        compose.onNodeWithTag("hour-table").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(full, top("panel-handle"), 1f)
        repeat(3) { if (top("panel-handle") <= middle + 100) swipe("hour-table", up = false) }
        assertTrue(top("panel-handle") > middle + 100)
        assertNotScrolled()
    }

    /** With very large text the content does not fit even in the open panel, so there it scrolls. */
    @Test fun largeTextIsStillReachable() {
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes().decodeToString().trim() }
        val before = shell("settings get system font_scale")
        try {
            shell("settings put system font_scale 2.0")
            launch("ok")
            waitFor("wind-now")
            compose.waitForIdle()
            val middle = top("panel-handle")
            swipe("panel", up = true)
            val full = top("panel-handle")
            assertTrue(full < middle - 100)
            repeat(3) { swipe("panel", up = true) }
            assertEquals(full, top("panel-handle"), 1f)
            val panel = compose.onNodeWithTag("panel").fetchSemanticsNode().boundsInRoot
            val hours = compose.onNodeWithTag("hour-table").fetchSemanticsNode()
            assertTrue("the last row is hidden", hours.positionInRoot.y + hours.size.height <= panel.bottom + 1)
            repeat(5) { if (top("panel-handle") <= full + 100) swipe("panel", up = false) }
            assertTrue(top("panel-handle") > full + 100)
        } finally {
            if (before == "null") shell("settings delete system font_scale") else shell("settings put system font_scale $before")
        }
    }

    /** The name of the place stays with the numbers while the panel moves, also in the smallest panel. */
    @Test fun nameOfTheChosenPlaceStaysWithTheNumbers() {
        launch("ok")
        waitFor("wind-now")
        holdMap(0.3f, 0.25f)
        val gap = top("wind-now") - top("chosen-place")
        repeat(2) { swipe("panel", up = true) }
        compose.onNodeWithTag("chosen-place").assertIsDisplayed()
        assertEquals(gap, top("wind-now") - top("chosen-place"), 1f)
        tap("panel-handle")
        compose.waitForIdle()
        compose.onNodeWithTag("chosen-place").assertIsDisplayed()
        compose.onNodeWithTag("leave-chosen").assertIsDisplayed()
    }

    private fun type(text: String) = compose.onNodeWithTag("search-text").performTextReplacement(text)

    private fun results() = compose.onAllNodesWithTag("search-result").fetchSemanticsNodes()
        .map { node -> node.config[SemanticsProperties.Text].joinToString("|") { it.text } }

    /** Found by any part of the name, and still named after opening the app again. */
    @Test fun searchFindsAPlaceByName() {
        launch("ok")
        waitFor("wind-now")
        tap("open-search")
        waitFor("search-text")
        val started = SystemClock.elapsedRealtime()
        type("arat")
        compose.waitUntil("Paraty is found", 5000) { results().any { it.startsWith("Paraty|") } }
        Log.i("SailWeather", "MEASURE search on screen: ${SystemClock.elapsedRealtime() - started} ms")
        assertTrue(results().all { it.endsWith("MN de você") })
        // The keyboard covers part of the screen, but never the text being typed.
        compose.onNodeWithTag("search-text").assertIsDisplayed()
        compose.onNodeWithText("Paraty").performClick()
        waitForNo("search-text")
        waitForLabel("chosen-place", "Paraty")
        waitFor("wind-now")

        launch("offline")
        waitForLabel("chosen-place", "Paraty", seconds = 5)
        // A point touched on the map has no name.
        holdMap(0.3f, 0.2f)
        waitForLabel("chosen-place", "Ponto no mapa", seconds = 5)
        tap("recenter")
        waitForNo("chosen-place", seconds = 3)
    }

    @Test fun searchWithoutResultsAndWithoutGps() {
        launch("ok", position = "denied")
        waitFor("no-position")
        tap("open-search")
        waitFor("search-text")
        type("xqz")
        waitFor("search-none", seconds = 5)
        type("venice")
        compose.waitUntil("Venice is found", 5000) { results().any { "Venezia" in it } }
        tap("close-search")
        waitForNo("search-text")
        assertTrue(exists("no-position"))
    }

    /** A distant place has its own saved forecast, and the one of the boat stays saved. */
    @Test fun distantPlaceIsKeptWithoutInternetAndSoIsTheBoat() {
        launch("ok")
        waitFor("wind-now")
        SystemClock.sleep(1500)
        val boat = savedForecast(database)
        repeat(3) { touchMap(0.3f, 0.1f, toY = 0.4f) }
        holdMap(0.3f, 0.25f)
        waitFor("wind-now")
        val label = label("chosen-place")
        compose.waitUntil("the place has its own forecast", 10_000) { savedForecast("chosen-$database") != null }

        launch("offline")
        waitFor("chosen-place", seconds = 5)
        assertEquals(label, label("chosen-place"))
        assertTrue(exists("wind-now"))
        assertEquals(boat, savedForecast(database))
        tap("leave-chosen")
        waitForNo("chosen-place", seconds = 3)
        assertTrue(exists("wind-now"))

        launch("offline")
        waitFor("wind-now", seconds = 5)
        assertTrue(!exists("chosen-place"))
    }

    @Test fun placeCanBeChosenWithoutGps() {
        launch("ok", position = "denied")
        waitFor("no-position")
        holdMap(0.4f, 0.3f)
        assertTrue(label("chosen-place"), Regex("""\d{2}° \d{2}\.\d{3}' [NS]""").containsMatchIn(label("chosen-place")))
        assertTrue(!exists("no-position"))
        tap("leave-chosen")
        waitFor("no-position", seconds = 3)
    }

    @Test fun hintIsClosedForGoodAndStaysInTheDetails() {
        launch("ok")
        waitFor("map-hint")
        tap("map-hint")
        waitForNo("map-hint")
        launch("offline")
        waitFor("wind-now")
        assertTrue(!exists("map-hint"))
        tap("open-details")
        compose.onNodeWithText("Toque e segure no mapa para ver a previsão de outro lugar.").performScrollTo().assertIsDisplayed()
    }

    @Test fun staleForecastIsFlagged() {
        launch("stale")
        waitFor("wind-now")
        waitForLabel("sync-badge", "Desatualizado")
        compose.onNodeWithTag("warnings").assertExists()
    }

    @Test fun tableHasEveryRemainingHour() {
        launch("ok")
        waitFor("hour-table")
        // The fake run started 7 hours ago and has 73 times.
        val table = compose.onNodeWithTag("hour-table")
        table.performScrollToIndex(65)
        val last = compose.onNode(hasScrollToIndexAction() and hasTestTag("hour-table")).fetchSemanticsNode()
        assertEquals(66, last.config[SemanticsProperties.CollectionInfo].columnCount)
        assertTrue(label("outlook").isNotEmpty())
    }

    @Test fun sentencesAreOneLineEach() {
        launch("ok")
        waitFor("outlook")
        val texts = compose.onNodeWithTag("outlook").fetchSemanticsNode().config[SemanticsProperties.Text]
        assertTrue(texts.size in 2..3)
        val lines = compose.onAllNodes(hasAnyAncestor(hasTestTag("outlook")), useUnmergedTree = true).fetchSemanticsNodes().map { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts))
            assertTrue(!layouts.single().hasVisualOverflow)
            layouts.single().lineCount
        }
        assertEquals(texts.map { 1 }, lines)
        assertTrue(texts.last().text.contains("chuva", ignoreCase = true))
    }

    @Test fun everyLicenseOpens() {
        launch("ok")
        waitFor("wind-now")
        tap("open-details")
        for (tag in listOf("source-code", "privacy-policy")) compose.onNodeWithTag(tag).performScrollTo().assertHasClickAction()
        compose.onNodeWithTag("licenses").performScrollTo().performClick()
        val words = listOf(
            "License-MapLibre-Android" to "MapLibre contributors", "License-Apache" to "Apache License",
            "License-OpenStreetMap-ODbL" to "Open Database License", "License-Forecast-CC-BY" to "Attribution 4.0",
            "License-Protomaps" to "Protomaps LLC", "License-Archivo" to "Archivo Project", "License-NotoSans" to "Noto Project",
            "License-Phosphor" to "Phosphor",
        )
        for ((file, word) in words) {
            waitFor(file)
            compose.onNodeWithTag(file).performScrollTo().performClick()
            waitFor("license-text")
            compose.onNodeWithTag("license-text").performScrollToNode(hasText(word, substring = true))
            tap("back")
        }
    }

    @Test fun languageChangesAtOnce() {
        launch("ok")
        waitForText("Rajada (nós)")
        val steps = listOf(
            Triple("English", "Gust (kn)", "Updated"), Triple("Español", "Racha (nudos)", "Actualizado"), Triple("Português", "Rajada (nós)", "Atualizado"),
        )
        for ((language, gust, updated) in steps) {
            tap("open-details")
            compose.onNodeWithTag("language").performScrollTo().performClick()
            waitFor("language-$language")
            tap("language-$language")
            tap("close-details")
            waitForNo("close-details")
            waitForText(gust, seconds = 4)
            waitForLabel("sync-badge", updated, seconds = 4)
        }
        assertEquals(Language.PORTUGUESE, Settings(app).language)
    }

    @Test fun nameOfTheChosenPlaceStaysInTheSidePanel() {
        launch("ok")
        waitFor("wind-now")
        try {
            // The emulator may ignore the first request, while it still turns back from an earlier one.
            repeat(5) {
                if (exists("toggle-panel")) return@repeat
                assertTrue(instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_90))
                SystemClock.sleep(1000)
            }
            waitFor("toggle-panel")
            holdMap(0.25f, 0.4f)
            val before = compose.onNodeWithTag("chosen-place").fetchSemanticsNode().boundsInRoot
            val wind = compose.onNodeWithTag("wind-now").fetchSemanticsNode().positionInRoot.y
            compose.onNodeWithTag("panel").performTouchInput { swipeUp() }
            compose.waitForIdle()
            assertTrue(compose.onNodeWithTag("wind-now").fetchSemanticsNode().positionInRoot.y < wind)
            compose.onNodeWithTag("chosen-place").assertIsDisplayed()
            assertEquals(before, compose.onNodeWithTag("chosen-place").fetchSemanticsNode().boundsInRoot)
        } finally {
            instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
            instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        }
    }

    /** The boat is a full red circle, the chosen place is a blue ring with a white center. */
    @Test fun boatIsADotAndTheChosenPlaceIsARing() {
        launch("ok")
        waitFor("wind-now")
        waitForColor(BOAT) { screen -> BOAT in colors(screen) }
        assertTrue(RING !in colors(screen()))
        holdMap(0.3f, 0.25f)
        val point = mapPoint(0.3f, 0.25f)
        val density = app.resources.displayMetrics.density
        waitForColor(RING) { it.getPixel((point.x + 13 * density).toInt(), point.y.toInt()) == RING }
        val screen = screen()
        assertEquals(Color.WHITE, screen.getPixel(point.x.toInt(), point.y.toInt()))
        assertTrue(BOAT in colors(screen))
    }

    @Test fun overviewOfTheAtlanticBeforeTheFirstPosition() {
        launch("ok", position = "denied")
        waitFor("no-position")
        waitForColor(SEA) { SEA in colors(it) && LAND in colors(it) }
        val colors = colors(screen())
        assertTrue(BOAT !in colors && RING !in colors)
    }

    private fun screen(): Bitmap = instrumentation.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)

    /** The colors of the map above the buttons. */
    private fun colors(screen: Bitmap): Set<Int> {
        val height = screen.height / 3
        val pixels = IntArray(screen.width * height)
        screen.getPixels(pixels, 0, screen.width, 0, 0, screen.width, height)
        return pixels.toSet()
    }

    private fun waitForColor(color: Int, condition: (Bitmap) -> Boolean) {
        repeat(20) {
            if (condition(screen())) return
            SystemClock.sleep(500)
        }
        throw AssertionError("Color ${Integer.toHexString(color)} is not on the map")
    }

    /** Leaving the app schedules the refresh, and the worker feeds the database with no screen open. */
    @Test fun backgroundWorkRefreshesTheSavedForecast() {
        launch("ok")
        waitFor("wind-now")
        val work = WorkManager.getInstance(app)
        scenario!!.moveToState(Lifecycle.State.CREATED)
        val planned = work.getWorkInfosForUniqueWork("refresh").get().single()
        assertEquals(WorkInfo.State.ENQUEUED, planned.state)
        assertEquals(TimeUnit.MINUTES.toMillis(60), planned.periodicityInfo?.repeatIntervalMillis)

        val before = onDatabase(database) { it.readSyncState() }.lastSuccessAt!!
        SystemClock.sleep(1100)
        val request = OneTimeWorkRequestBuilder<RefreshWorker>().build()
        work.enqueue(request).result.get()
        val end = SystemClock.uptimeMillis() + 15_000
        while (work.getWorkInfoById(request.id).get()?.state?.isFinished != true && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
        assertEquals(WorkInfo.State.SUCCEEDED, work.getWorkInfoById(request.id).get()?.state)
        assertTrue(onDatabase(database) { it.readSyncState() }.lastSuccessAt!!.isAfter(before))
    }

    @Test fun placeWithoutForecastIsExplained() {
        launch("ok", position = "10,100")
        waitForText("Sem previsão para esta região")
        assertTrue(!exists("wind-now"))
    }

    @Test fun launcherNameFollowsTheLanguageOfTheDevice() {
        val names = mapOf("en" to "Sail Weather", "fr" to "Sail Weather", "pt-BR" to "Vela e Tempo", "es" to "Vela y Tiempo")
        for ((tag, name) in names) {
            val configuration = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
            assertEquals(name, app.createConfigurationContext(configuration).getString(app.applicationInfo.labelRes))
        }
    }

    private fun savedForecast(name: String) = onDatabase(name) { it.readForecast() }
    private fun <T> chosenDatabase(block: suspend (AppDatabase) -> T) = onDatabase("chosen-$database", block)

    /** A second connection to the same file, to see what is really saved. */
    private fun <T> onDatabase(name: String, block: suspend (AppDatabase) -> T): T {
        val database = AppDatabase(app, name)
        return try { runBlocking { block(database) } } finally { database.close() }
    }

    private companion object {
        const val BOAT = 0xFFFF383C.toInt()
        const val RING = 0xFF0033A0.toInt()
        const val SEA = 0xFFA8D3EE.toInt()
        const val LAND = 0xFFFBF6E6.toInt()
    }
}
