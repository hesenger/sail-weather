package io.simplestcode.sailweather.core

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {
    @Test fun oneMinuteOfLatitudeIsOneNauticalMile() {
        val north = Coordinate(ilhaGrande.latitude + 1.0 / 60, ilhaGrande.longitude)
        assertEquals(1.0, ilhaGrande.distanceTo(north), 0.002)
        assertEquals(0.0, ilhaGrande.distanceTo(ilhaGrande), 0.0)
    }

    @Test fun coordinatesUseDegreesAndDecimalMinutes() {
        assertEquals("23° 06.000' S  044° 15.000' W", ilhaGrande.degreesAndMinutes)
        assertEquals("23° 00.000' S  009° 30.000' E", Coordinate(-22.9999999, 9.5).degreesAndMinutes)
    }

    @Test fun directionsCrossNorth() {
        assertEquals(20.0, Angle.difference(350.0, 10.0), 0.0)
        assertEquals(20.0, Angle.difference(10.0, 350.0), 0.0)
        assertEquals(0.0, Angle.difference(0.0, 360.0), 0.0)
        val mean = Angle.mean(listOf(Angle.Weighted(350.0, 1.0), Angle.Weighted(10.0, 1.0)))!!
        assertTrue(Angle.difference(mean, 0.0) < 1e-9)
        assertNull(Angle.mean(listOf(Angle.Weighted(0.0, 1.0), Angle.Weighted(180.0, 1.0))))
    }

    @Test fun compassPoints() {
        val expected = listOf(
            0.0 to CompassPoint.NORTH, 359.0 to CompassPoint.NORTH, 22.0 to CompassPoint.NORTH, 23.0 to CompassPoint.NORTHEAST,
            90.0 to CompassPoint.EAST, 225.0 to CompassPoint.SOUTHWEST, 360.0 to CompassPoint.NORTH, -45.0 to CompassPoint.NORTHWEST,
        )
        for ((degrees, point) in expected) assertEquals("$degrees", point, CompassPoint.of(degrees))
    }

    @Test fun gridCoversOneDegreeAroundTheCentre() {
        val grid = ForecastGrid(Coordinate(-23.12, -44.28))
        assertEquals(441, grid.points.size)
        assertEquals(Coordinate(-23.1, -44.3), grid.points[220])
        assertEquals(Coordinate(-24.1, -45.3), grid.points[0])
        assertFalse(Coordinate(-24.2, -44.25) in grid)
        assertEquals(grid, ForecastGrid(grid.center))
    }

    @Test fun gridNeighborsBlendLinearly() {
        val grid = ForecastGrid(ilhaGrande)
        val place = Coordinate(-23.0412, -44.4873)
        val neighbors = grid.neighborsOf(place)!!
        assertEquals(1.0, neighbors.sumOf { it.weight }, 1e-9)
        assertEquals(place.latitude, neighbors.sumOf { grid.points[it.index].latitude * it.weight }, 1e-9)
        assertEquals(place.longitude, neighbors.sumOf { grid.points[it.index].longitude * it.weight }, 1e-9)
        assertEquals(4, grid.neighborsOf(grid.points[0])?.size)
        assertEquals(4, grid.neighborsOf(grid.points[440])?.size)
    }

    @Test fun halvesRoundAwayFromZeroOnBothSidesOfTheEquator() {
        assertEquals(3, roundHalfAway(2.5))
        assertEquals(-3, roundHalfAway(-2.5))
        assertEquals(-2, roundHalfAway(-2.4))
        assertTrue(abs(roundHalfAway(-0.2)) == 0L)
    }
}
