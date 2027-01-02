package io.simplestcode.sailweather.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import javax.net.ssl.SSLException
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Reads the forecast tiles published by the data folder of this repository. */
class TileProvider(private val isDataSaverOn: () -> Boolean = { false }) : WeatherProvider {
    override suspend fun latestRun(policy: NetworkPolicy): PublishedRun = TileParser.run(load("index.json", policy))

    override suspend fun tile(id: TileId, run: PublishedRun, policy: NetworkPolicy): ForecastTile =
        TileParser.tile(load(path(id, run), policy), id, run)

    override suspend fun temperature(id: TileId, run: PublishedRun, policy: NetworkPolicy): List<Series> =
        TileParser.temperature(load(path(id, run, "-air"), policy), id, run)

    override suspend fun gauges(source: RainSource, policy: NetworkPolicy): List<Gauge> =
        TileParser.gauges(load(source.file, policy))

    private suspend fun load(path: String, policy: NetworkPolicy): ByteArray = withContext(Dispatchers.IO) {
        if (policy == NetworkPolicy.AUTOMATIC && isDataSaverOn()) throw SyncException(SyncFailure.LOW_DATA_MODE)
        try {
            read(url(path))
        } catch (error: IOException) {
            throw SyncException(failureFor(error), error)
        }
    }

    private fun read(url: URL): ByteArray {
        val deadline = System.nanoTime() + TOTAL_TIMEOUT_NANOS
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = REQUEST_TIMEOUT_MILLIS
            connection.readTimeout = REQUEST_TIMEOUT_MILLIS
            // The forecast comes from this server only.
            connection.instanceFollowRedirects = false
            // The default one tells the model of the phone.
            connection.setRequestProperty("User-Agent", "SailWeather")
            when (connection.responseCode) {
                200 -> Unit
                429 -> throw SyncException(SyncFailure.RATE_LIMITED)
                else -> throw SyncException(SyncFailure.SERVER)
            }
            val body = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            connection.inputStream.use { stream ->
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    body.write(buffer, 0, count)
                    valid(body.size() <= MAXIMUM_SIZE)
                    if (System.nanoTime() > deadline) throw SocketTimeoutException()
                }
            }
            return body.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val BASE = "https://sailweather-data.simplestcode.io/v1/"
        private const val REQUEST_TIMEOUT_MILLIS = 20_000
        private const val TOTAL_TIMEOUT_NANOS = 60_000_000_000
        private const val MAXIMUM_SIZE = 4 * 1024 * 1024
        private val RUN_NAME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

        fun path(id: TileId, run: PublishedRun, suffix: String = ""): String = "runs/${RUN_NAME.format(run.initializedAt)}/${id.name}$suffix.bin"

        /** A plus sign in a path is literal, so the names need no escaping. */
        fun url(path: String) = URL(BASE + path)

        fun failureFor(error: IOException): SyncFailure = when (error) {
            is SocketTimeoutException -> SyncFailure.TIMEOUT
            is SSLException -> SyncFailure.SERVER
            // No route, no name, or a connection that was lost.
            else -> SyncFailure.OFFLINE
        }
    }
}

object TileParser {
    private const val HEADER_SIZE = 24
    private const val KNOTS = 3600.0 / 1852

    fun run(file: ByteArray): PublishedRun = try {
        val index = JSONObject(file.decodeToString())
        val hours = index.getInt("hours")
        valid(hours in 48..240)
        val names = index.getJSONArray("tiles")
        valid(names.length() > 0)
        val tiles = (0 until names.length()).mapTo(mutableSetOf()) {
            TileId.parse(names.getString(it)) ?: throw SyncException(SyncFailure.INVALID_DATA)
        }
        PublishedRun(Instant.parse(index.getString("run")), hours, tiles)
    } catch (error: JSONException) {
        throw SyncException(SyncFailure.INVALID_DATA, error)
    } catch (error: DateTimeException) {
        throw SyncException(SyncFailure.INVALID_DATA, error)
    }

    /** Each gauge is `[latitude, longitude, millimetres in the last hour, Unix time]`. */
    fun gauges(file: ByteArray): List<Gauge> = try {
        val list = JSONObject(file.decodeToString()).getJSONArray("gauges")
        List(list.length()) { i ->
            val gauge = list.getJSONArray(i)
            val rain = gauge.getDouble(2)
            valid(rain in 0.0..500.0)
            Gauge(Coordinate(gauge.getDouble(0), gauge.getDouble(1)), rain, Instant.ofEpochSecond(gauge.getLong(3)))
        }
    } catch (error: JSONException) {
        throw SyncException(SyncFailure.INVALID_DATA, error)
    }

    /**
     * The layout is described in shared/forecast-format.md: a header, then for each variable the low bytes and the
     * high bytes of the change since the previous hour. Gives one variable at one point, divided by its scale.
     */
    private fun decode(file: ByteArray, id: TileId, run: PublishedRun, variables: Int): (Int, Int, Double) -> DoubleArray {
        val points = TileId.SIDE * TileId.SIDE
        val hours = run.hours
        val count = points * hours
        val bytes = unzip(file, HEADER_SIZE + variables * 2 * count)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        valid(
            bytes.decodeToString(0, 4) == "SWD1" && header.getLong(4) == run.initializedAt.epochSecond &&
                header.getShort(12).toInt() == id.south && header.getShort(14).toInt() == id.west &&
                header.getShort(16).toInt() == TileId.SIDE && header.getShort(18).toInt() == hours && header.getShort(20).toInt() == variables,
        )

        return { variable, point, scale ->
            val low = HEADER_SIZE + variable * 2 * count
            val high = low + count
            var value: Short = 0
            DoubleArray(hours) { hour ->
                val i = hour * points + point
                val change = (bytes[low + i].toInt() and 0xFF) or (bytes[high + i].toInt() and 0xFF shl 8)
                value = (value + change).toShort()
                if (value == Short.MIN_VALUE) Double.NaN else value / scale
            }
        }

    }

    fun temperature(file: ByteArray, id: TileId, run: PublishedRun): List<Series> {
        val values = decode(file, id, run, variables = 1)
        return List(TileId.SIDE * TileId.SIDE) { Series(values(0, it, 10.0)) }
    }

    fun tile(file: ByteArray, id: TileId, run: PublishedRun): ForecastTile {
        val values = decode(file, id, run, variables = 7)
        val points = TileId.SIDE * TileId.SIDE
        val hours = run.hours
        return ForecastTile(
            wind = List(points) { p ->
                val u = values(0, p, 10.0)
                val v = values(1, p, 10.0)
                WindSeries(
                    speed = Series(DoubleArray(hours) { hypot(u[it], v[it]) * KNOTS }),
                    gust = Series(values(2, p, 10 / KNOTS)),
                    direction = Series(DoubleArray(hours) {
                        if (u[it] == 0.0 && v[it] == 0.0) Double.NaN else (atan2(-u[it], -v[it]) * 180 / PI + 360) % 360
                    }),
                    rain = Series(values(3, p, 10.0)),
                )
            },
            waves = List(points) { p ->
                WaveSeries(Series(values(4, p, 50.0)), Series(values(5, p, 1.0)), Series(values(6, p, 10.0)))
            },
        )
    }

    /** Plain gzip: a 10 byte header without optional fields, the compressed data, a checksum and the original size. */
    private fun unzip(file: ByteArray, size: Int): ByteArray {
        valid(file.size > 18 && file[0] == 0x1F.toByte() && file[1] == 0x8B.toByte() && file[2].toInt() == 8 && file[3].toInt() == 0)
        val trailer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        valid(trailer.getInt(file.size - 4) == size)
        val inflater = Inflater(true)
        try {
            inflater.setInput(file, 10, file.size - 18)
            val bytes = ByteArray(size)
            var length = 0
            while (length < size) {
                val count = inflater.inflate(bytes, length, size - length)
                if (count == 0) break
                length += count
            }
            // Bytes changed on the way may still unpack, so the checksum decides.
            val checksum = CRC32().apply { update(bytes) }.value
            valid(length == size && checksum == trailer.getInt(file.size - 8).toUInt().toLong())
            return bytes
        } catch (error: DataFormatException) {
            throw SyncException(SyncFailure.INVALID_DATA, error)
        } finally {
            inflater.end()
        }
    }
}
