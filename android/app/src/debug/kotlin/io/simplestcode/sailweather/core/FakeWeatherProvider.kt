package io.simplestcode.sailweather.core

import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** Deterministic weather for tests, emulator runs and screenshots. Never compiled into a release build. */
class FakeWeatherProvider(@Volatile var scenario: Scenario, now: () -> Instant = Instant::now) : WeatherProvider {
    enum class Scenario(val option: String) {
        OK("ok"), OFFLINE("offline"), SLOW("slow"), DROP_MIDWAY("dropMidway"), INVALID("invalid"), STALE("stale")
    }

    private val downloadCount = AtomicInteger()
    val downloads: Int get() = downloadCount.get()

    @Volatile private var run = Instant.ofEpochSecond(now().minus(Duration.ofHours(7)).epochSecond / 3600 * 3600)

    fun publishNewRun() { run = run.plus(Duration.ofHours(6)) }

    override suspend fun latestRun(policy: NetworkPolicy): PublishedRun {
        if (scenario == Scenario.OFFLINE) throw SyncException(SyncFailure.OFFLINE)
        if (scenario == Scenario.SLOW) delay(4.seconds)
        val tiles = (-30 until 0 step 2).flatMap { south -> (-52 until -34 step 2).map { TileId(south, it) } }
        return PublishedRun(if (scenario == Scenario.STALE) run.minus(Duration.ofHours(24)) else run, 73, tiles.toSet())
    }

    /** Empty unless a test asks for rain. */
    @Volatile var measured = emptyList<Gauge>()

    override suspend fun gauges(source: RainSource, policy: NetworkPolicy): List<Gauge> {
        if (scenario == Scenario.OFFLINE) throw SyncException(SyncFailure.OFFLINE)
        return measured
    }

    /** The server may not have the temperature. */
    @Volatile var hasTemperature = true

    override suspend fun temperature(id: TileId, run: PublishedRun, policy: NetworkPolicy): List<Series> {
        if (!hasTemperature) throw SyncException(SyncFailure.SERVER)
        // Coolest before sunrise, warmest in the afternoon.
        val day = Series.of(run.hours) { 25.5 + 3.5 * sin(((run.times[it].epochSecond / 3600 + 21) % 24 - 9) / 12.0 * PI) }
        return List(TileId.SIDE * TileId.SIDE) { day }
    }

    override suspend fun tile(id: TileId, run: PublishedRun, policy: NetworkPolicy): ForecastTile {
        if (scenario == Scenario.SLOW) delay(4.seconds)
        val download = downloadCount.incrementAndGet()
        if (scenario == Scenario.DROP_MIDWAY && download % 2 == 0) throw SyncException(SyncFailure.OFFLINE)
        // Sea breeze: light at night, strongest mid-afternoon, stronger offshore.
        val hours = run.times.map { ((it.epochSecond / 3600 + 21) % 24).toDouble() }
        val points = List(TileId.SIDE * TileId.SIDE) { i ->
            val latitude = (id.south * 10 + i / TileId.SIDE) / 10.0
            val offshore = max(0.0, -23.0 - latitude)
            val atSea = latitude < -22.95
            fun speed(hour: Int) = 7 + offshore * 6 + 8 * max(0.0, sin((hours[hour] - 8) / 12 * PI))
            fun afterFirst(value: (Int) -> Double) = Series.of(hours.size) { if (it == 0) null else value(it) }
            fun wave(value: Double) = Series.of(hours.size) { if (atSea) value else null }
            WindSeries(
                speed = Series.of(hours.size) { if (scenario == Scenario.INVALID && it == 10) null else speed(it) },
                gust = afterFirst { speed(it) * 1.4 + 2 },
                direction = Series.of(hours.size) { if (hours[it] >= 11 && hours[it] < 20) 130.0 else 50.0 },
                rain = afterFirst { if (hours[it] >= 17 && hours[it] < 20) 1.6 else 0.0 },
            ) to WaveSeries(wave(0.4 + offshore * 1.5), wave(150.0), wave(8.0))
        }
        return ForecastTile(points.map { it.first }, points.map { it.second })
    }
}
