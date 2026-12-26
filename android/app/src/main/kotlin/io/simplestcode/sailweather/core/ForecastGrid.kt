package io.simplestcode.sailweather.core

import kotlin.math.min

/**
 * Square grid of forecast points around a centre, on the same 0.1 degree points as the published tiles.
 * The centre is kept in tenths of a degree, so points match the tiles exactly.
 */
data class ForecastGrid(
    val latitudeTenths: Int,
    val longitudeTenths: Int,
    /** Points per side. Always odd, so the centre is a point. */
    val side: Int,
) {
    init { require(side >= 3 && side % 2 == 1) }

    /** Uses the grid point closest to [center]. */
    constructor(center: Coordinate, side: Int = STANDARD_SIDE) : this(
        roundHalfAway(center.latitude * 10).toInt(), roundHalfAway(center.longitude * 10).toInt(), side,
    )

    val center: Coordinate get() = point(side / 2, side / 2)

    /** Rows run south to north, columns west to east. */
    val points: List<Coordinate> get() = List(side * side) { point(it / side, it % side) }

    fun latitudeTenths(row: Int): Int = latitudeTenths + row - side / 2
    fun longitudeTenths(column: Int): Int = longitudeTenths + column - side / 2

    fun point(row: Int, column: Int) = Coordinate(latitudeTenths(row) / 10.0, longitudeTenths(column) / 10.0)

    data class Neighbor(val index: Int, val weight: Double)

    /** The four surrounding points with bilinear weights. Null outside the grid. */
    fun neighborsOf(coordinate: Coordinate): List<Neighbor>? {
        val row = position(coordinate.latitude * 10 - latitudeTenths + side / 2) ?: return null
        val column = position(coordinate.longitude * 10 - longitudeTenths + side / 2) ?: return null
        val r0 = min(row.toInt(), side - 2)
        val c0 = min(column.toInt(), side - 2)
        val fr = row - r0
        val fc = column - c0
        return listOf(
            Neighbor(r0 * side + c0, (1 - fr) * (1 - fc)),
            Neighbor(r0 * side + c0 + 1, (1 - fr) * fc),
            Neighbor((r0 + 1) * side + c0, fr * (1 - fc)),
            Neighbor((r0 + 1) * side + c0 + 1, fr * fc),
        )
    }

    operator fun contains(coordinate: Coordinate): Boolean = neighborsOf(coordinate) != null

    /** A point on the border must not fall outside because of rounding. */
    private fun position(value: Double): Double? {
        val limit = (side - 1).toDouble()
        return if (value in -1e-6..limit + 1e-6) value.coerceIn(0.0, limit) else null
    }

    companion object {
        const val STANDARD_SIDE = 21

        /** The area is downloaded again once the boat is this far from its centre, in nautical miles. */
        const val RECENTER_DISTANCE = 15.0
    }
}
