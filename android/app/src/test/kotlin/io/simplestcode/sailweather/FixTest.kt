package io.simplestcode.sailweather

import io.simplestcode.sailweather.LocationSource.Fix
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FixTest {
    private val gps = Fix(time = 1_000_000, accuracy = 12f)

    @Test fun theFirstPositionIsAlwaysUsed() = assertTrue(Fix(0, 5000f).isBetterThan(null))

    @Test fun anOlderPositionIsNever() = assertFalse(Fix(gps.time - 1, 1f).isBetterThan(gps))

    @Test fun aRoughPositionDoesNotReplaceAGoodOneAtOnce() {
        assertFalse(Fix(gps.time + 10_000, 2000f).isBetterThan(gps))
        assertTrue(Fix(gps.time + 10_000, 90f).isBetterThan(gps))
        assertTrue(Fix(gps.time + 180_000, 2000f).isBetterThan(gps))
    }
}
