package com.sysadmindoc.nimbus.data.api

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.cos
import kotlin.math.hypot

/** A department of mainland France or Corsica, by its INSEE code ("86", "2A"). */
data class FranceDepartment(
    val code: String,
    val name: String,
)

/**
 * Finds the department a point lies in. Meteo-France rates Vigilance by
 * department, so this is what turns a coordinate into a row of the bulletin.
 *
 * The outlines ship as `assets/france_departments.json`, built by
 * `tools/build_france_departments.py` from the department layer of IGN's
 * ADMIN EXPRESS COG CARTO PE, published under Licence Ouverte 2.0.
 */
@Singleton
class FranceDepartmentIndex internal constructor(
    private val openOutlines: () -> InputStream,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({ context.assets.open(OUTLINES_ASSET) })

    private val outlines: List<Outline> by lazy { readOutlines() }

    /**
     * The department holding the point, or null when it is not in mainland
     * France or Corsica. Reads the outlines on first use, so call it off the
     * main thread.
     */
    fun departmentAt(latitude: Double, longitude: Double): FranceDepartment? {
        if (latitude !in MIN_LATITUDE..MAX_LATITUDE || longitude !in MIN_LONGITUDE..MAX_LONGITUDE) return null
        val nearby = outlines.filter { it.mayHold(latitude, longitude) }
        nearby.firstOrNull { it.contains(latitude, longitude) }?.let { return it.department }
        // The outlines are simplified to about a kilometre and stop at the
        // shoreline, so a harbour, a causeway or a small island can sit just
        // outside its own department. The nearest outline within reach wins.
        return nearby
            .map { it to it.distanceKm(latitude, longitude) }
            .filter { (_, distance) -> distance <= SHORE_REACH_KM }
            .minByOrNull { (_, distance) -> distance }
            ?.first
            ?.department
    }

    private fun readOutlines(): List<Outline> {
        val raw = openOutlines().bufferedReader().use { it.readText() }
        return OUTLINE_JSON.decodeFromString<OutlineFile>(raw).departments.map { entry ->
            Outline(
                department = FranceDepartment(code = entry.code, name = entry.name),
                rings = entry.rings.map { it.toDoubleArray() },
            )
        }
    }

    /** One department's rings, each a flat run of longitude, latitude pairs. */
    private class Outline(
        val department: FranceDepartment,
        private val rings: List<DoubleArray>,
    ) {
        private val minLatitude: Double
        private val maxLatitude: Double
        private val minLongitude: Double
        private val maxLongitude: Double

        init {
            var south = Double.MAX_VALUE
            var north = -Double.MAX_VALUE
            var west = Double.MAX_VALUE
            var east = -Double.MAX_VALUE
            for (ring in rings) {
                for (index in ring.indices step 2) {
                    west = minOf(west, ring[index])
                    east = maxOf(east, ring[index])
                    south = minOf(south, ring[index + 1])
                    north = maxOf(north, ring[index + 1])
                }
            }
            minLatitude = south - BOX_MARGIN_DEGREES
            maxLatitude = north + BOX_MARGIN_DEGREES
            minLongitude = west - BOX_MARGIN_DEGREES
            maxLongitude = east + BOX_MARGIN_DEGREES
        }

        fun mayHold(latitude: Double, longitude: Double): Boolean =
            latitude in minLatitude..maxLatitude && longitude in minLongitude..maxLongitude

        /**
         * Counts crossings over every ring at once. A hole is a ring of its
         * own, so a point inside an enclave crosses twice and falls out of the
         * department around it.
         */
        fun contains(latitude: Double, longitude: Double): Boolean {
            var inside = false
            for (ring in rings) {
                val count = ring.size / 2
                var previous = count - 1
                for (current in 0 until count) {
                    val x1 = ring[current * 2]
                    val y1 = ring[current * 2 + 1]
                    val x2 = ring[previous * 2]
                    val y2 = ring[previous * 2 + 1]
                    if ((y1 > latitude) != (y2 > latitude) &&
                        longitude < (x2 - x1) * (latitude - y1) / (y2 - y1) + x1
                    ) {
                        inside = !inside
                    }
                    previous = current
                }
            }
            return inside
        }

        /** Distance to the nearest edge, on a flat map centred on the point. */
        fun distanceKm(latitude: Double, longitude: Double): Double {
            val kmPerLongitudeDegree = KM_PER_EQUATOR_LONGITUDE_DEGREE * cos(Math.toRadians(latitude))
            var nearest = Double.MAX_VALUE
            for (ring in rings) {
                val count = ring.size / 2
                var previous = count - 1
                for (current in 0 until count) {
                    val ax = (ring[previous * 2] - longitude) * kmPerLongitudeDegree
                    val ay = (ring[previous * 2 + 1] - latitude) * KM_PER_LATITUDE_DEGREE
                    val bx = (ring[current * 2] - longitude) * kmPerLongitudeDegree
                    val by = (ring[current * 2 + 1] - latitude) * KM_PER_LATITUDE_DEGREE
                    val dx = bx - ax
                    val dy = by - ay
                    val lengthSquared = dx * dx + dy * dy
                    val along = if (lengthSquared == 0.0) {
                        0.0
                    } else {
                        (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
                    }
                    nearest = minOf(nearest, hypot(ax + along * dx, ay + along * dy))
                    previous = current
                }
            }
            return nearest
        }
    }

    @Serializable
    private data class OutlineFile(
        val departments: List<OutlineEntry> = emptyList(),
    )

    @Serializable
    private data class OutlineEntry(
        val code: String,
        val name: String,
        val rings: List<List<Double>> = emptyList(),
    )

    private companion object {
        const val OUTLINES_ASSET = "france_departments.json"

        // Mainland France and Corsica, with room for the shore reach below.
        const val MIN_LATITUDE = 41.2
        const val MAX_LATITUDE = 51.2
        const val MIN_LONGITUDE = -5.3
        const val MAX_LONGITUDE = 9.7

        /** How far outside an outline a point may sit and still belong to it. */
        const val SHORE_REACH_KM = 5.0
        const val KM_PER_LATITUDE_DEGREE = 110.57
        const val KM_PER_EQUATOR_LONGITUDE_DEGREE = 111.32

        // The shore reach in degrees of longitude at Dunkirk's latitude, rounded up.
        const val BOX_MARGIN_DEGREES = 0.08

        val OUTLINE_JSON = Json { ignoreUnknownKeys = true }
    }
}
