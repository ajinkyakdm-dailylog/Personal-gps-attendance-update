package com.personal.attendance.v2.util

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object DistanceUtils {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /**
     * Computes great-circle distance in metres (Haversine formula).
     * Pure Kotlin so it works identically on Android devices and JVM unit tests.
     */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2.0).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2.0).pow(2)
        val c = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        return EARTH_RADIUS_METERS * c
    }

    fun isValidLatitude(lat: Double): Boolean = lat.isFinite() && lat in -90.0..90.0

    fun isValidLongitude(lon: Double): Boolean = lon.isFinite() && lon in -180.0..180.0

    fun isValidRadius(radiusMeters: Int): Boolean = radiusMeters in 50..1000
}
