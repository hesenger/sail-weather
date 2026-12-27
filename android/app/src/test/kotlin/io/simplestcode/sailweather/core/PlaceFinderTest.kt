package io.simplestcode.sailweather.core

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Uses the map that goes inside the app. The same cases as PlaceFinderTests of the iOS app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaceFinderTest {
    private val finder = PlaceFinder(File(System.getProperty("fixtures"), "../MapData/basemap.mbtiles").canonicalFile)

    @After fun close() = finder.close()

    private fun search(text: String, boat: Coordinate? = ilhaGrande) = runBlocking { finder.search(text, boat) }

    @Test fun findsAnyPartOfTheNameWithoutAccents() {
        assertEquals("Paraty", search("paraty").first().localName)
        assertEquals("Angra dos Reis", search("ANGRA  dos").first().localName)
        assertTrue(search("dos reis").any { it.localName == "Angra dos Reis" })
        assertTrue(search("sao sebast").first().localName.startsWith("São Sebastião"))
        assertTrue(search("arat").any { it.localName == "Paraty" })
    }

    @Test fun findsAPlaceByItsNameInEveryLanguage() {
        for (text in listOf("Lisboa", "Lisbon")) {
            val place = search(text, null).first()
            assertEquals("Lisboa", place.localName)
            assertEquals("Lisbon", place.name("en"))
            assertEquals("Lisboa", place.name("pt"))
        }
    }

    @Test fun startOfTheNameComesFirstThenTheNearest() {
        val places = search("san")
        assertEquals(30, places.size)
        assertTrue(places.all { PlaceFinder.fold(it.localName).startsWith("san") })
        assertTrue(ilhaGrande.distanceTo(places.first().coordinate) < ilhaGrande.distanceTo(places.last().coordinate))
    }

    @Test fun unknownOrEmptyTextFindsNothing() {
        for (text in listOf("", "   ", "xqzw", "%", "_", "'; DROP TABLE place")) assertTrue(text, search(text).isEmpty())
    }

    @Test fun savedPointGivesThePlaceBack() = runBlocking {
        val place = search("paraty", null).first()
        assertEquals(place, finder.placeAt(place.coordinate))
        assertNull(finder.placeAt(ilhaGrande))
    }
}
