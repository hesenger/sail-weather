package io.simplestcode.sailweather.core

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.text.Normalizer
import java.util.Locale
import kotlin.math.cos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A name on the map: a city, a bay, a strait. */
data class Place(
    val id: Long,
    val coordinate: Coordinate,
    /** The name used there. */
    val localName: String,
    /** By language, only where it differs from the local name. */
    private val translations: Map<String, String>,
) {
    fun name(language: String): String = translations[language] ?: localName
}

/** Finds places by any part of their name in the map that comes with the app. Never uses the network. */
class PlaceFinder(map: File) {
    private val database = SQLiteDatabase.openDatabase(map.path, null, SQLiteDatabase.OPEN_READONLY)

    /**
     * Names that start with the text come first, then the ones with a word that does. Among equals, the nearest to the boat,
     * or the largest when there is no position.
     */
    suspend fun search(text: String, boat: Coordinate?, limit: Int = 30): List<Place> = withContext(Dispatchers.IO) {
        val folded = fold(text)
        if (folded.isEmpty()) return@withContext emptyList()
        // Good enough to put places in order, and SQLite may not have cosines.
        val shrink = if (boat == null) 1.0 else cos(Math.toRadians(boat.latitude))
        read(
            """
            SELECT $COLUMNS FROM place WHERE instr(search, ?1) > 0
            ORDER BY CASE WHEN instr(search, char(10) || ?1) > 0 THEN 0 WHEN instr(search, ' ' || ?1) > 0 THEN 1 ELSE 2 END,
                CASE WHEN ?2 = '' THEN 0 ELSE
                    (latitude - CAST(?2 AS REAL)) * (latitude - CAST(?2 AS REAL)) +
                    (longitude - CAST(?3 AS REAL)) * (longitude - CAST(?3 AS REAL)) * CAST(?4 AS REAL) END,
                rank DESC, name
            LIMIT CAST(?5 AS INTEGER)
            """,
            folded, boat?.latitude?.toString().orEmpty(), boat?.longitude?.toString().orEmpty(), (shrink * shrink).toString(), limit.toString(),
        )
    }

    /** The place found before, from its saved point. */
    suspend fun placeAt(point: Coordinate): Place? = withContext(Dispatchers.IO) {
        read(
            "SELECT $COLUMNS FROM place WHERE abs(latitude - CAST(?1 AS REAL)) < 0.00001 AND abs(longitude - CAST(?2 AS REAL)) < 0.00001",
            point.latitude.toString(), point.longitude.toString(),
        ).firstOrNull()
    }

    fun close() = database.close()

    private fun read(sql: String, vararg values: String): List<Place> = database.rawQuery(sql, values).use { cursor ->
        buildList { while (cursor.moveToNext()) add(place(cursor)) }
    }

    private fun place(cursor: Cursor) = Place(
        cursor.getLong(0), Coordinate(cursor.getDouble(1), cursor.getDouble(2)), cursor.getString(3),
        LANGUAGES.withIndex().mapNotNull { (index, language) -> cursor.getString(4 + index)?.let { language to it } }.toMap(),
    )

    companion object {
        private val LANGUAGES = listOf("pt", "en", "es")
        private const val COLUMNS = "id, latitude, longitude, name, name_pt, name_en, name_es"
        private val MARKS = Regex("\\p{Mn}+")
        private val SPACES = Regex("\\s+")
        private val SPECIAL = mapOf(
            'ø' to "o", 'ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ł' to "l", 'đ' to "d", 'ð' to "d", 'þ' to "th", 'ı' to "i", '’' to "'",
        )

        /** Lower case without accents, the same as `fold` in shared/basemap/places.py. */
        fun fold(text: String): String {
            val plain = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(MARKS, "")
            return buildString { for (letter in plain) append(SPECIAL[letter] ?: letter) }.trim().replace(SPACES, " ")
        }
    }
}
