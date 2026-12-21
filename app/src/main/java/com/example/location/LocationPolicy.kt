package com.example.location

import android.location.Location

/**
 * Pure location transmission rules matching the TapLink Reparto API contract:
 * - Coordinates within [-90, 90] and [-180, 180].
 * - `instante` Unix ms: age < 90s and ahead <= 10s (never mutated/re-stamped).
 * - First point sent right after connecting.
 * - Minimum 5 seconds between sends.
 * - Transmit when moved >= 10 meters OR >= 25 seconds since last successful send.
 * - Network/5xx backoff: 5s, 15s, 30s.
 */
object LocationPolicy {
    const val MIN_INTERVAL_MS = 5_000L
    const val MAX_IDLE_INTERVAL_MS = 25_000L
    const val MIN_DISTANCE_METERS = 10f
    const val MAX_AGE_MS = 89_000L // Strict margin under server's 90s limit
    const val MAX_FUTURE_SKEW_MS = 10_000L
    val RETRY_BACKOFF_MS = longArrayOf(5_000L, 15_000L, 30_000L)

    fun isValidCoordinates(latitude: Double, longitude: Double): Boolean {
        return !latitude.isNaN() && !longitude.isNaN() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0
    }

    fun isTimestampAcceptable(sampleTimeMs: Long, nowMs: Long): Boolean {
        if (sampleTimeMs <= 0L) return false
        val ageMs = nowMs - sampleTimeMs
        return ageMs < MAX_AGE_MS && ageMs >= -MAX_FUTURE_SKEW_MS
    }

    fun shouldSend(
        sampleTimeMs: Long,
        sampleLat: Double,
        sampleLon: Double,
        lastSentTimeMs: Long?,
        lastSentLat: Double?,
        lastSentLon: Double?,
        lastAttemptElapsedMs: Long?,
        nowElapsedMs: Long,
        nowWallMs: Long,
    ): Boolean {
        if (!isValidCoordinates(sampleLat, sampleLon)) return false
        if (!isTimestampAcceptable(sampleTimeMs, nowWallMs)) return false

        // First fix after connecting goes out immediately
        if (lastSentTimeMs == null || lastSentLat == null || lastSentLon == null) {
            return true
        }

        // Never send more often than once every 5 seconds
        if (lastAttemptElapsedMs != null && (nowElapsedMs - lastAttemptElapsedMs) < MIN_INTERVAL_MS) {
            return false
        }

        val elapsedSinceLastSuccess = nowWallMs - lastSentTimeMs
        if (elapsedSinceLastSuccess >= MAX_IDLE_INTERVAL_MS) {
            return true
        }

        val distanceMeters = computeDistanceMeters(lastSentLat, lastSentLon, sampleLat, sampleLon)
        return distanceMeters >= MIN_DISTANCE_METERS
    }

    fun backoffDelayMs(attemptIndex: Int): Long {
        val clamped = attemptIndex.coerceIn(0, RETRY_BACKOFF_MS.lastIndex)
        return RETRY_BACKOFF_MS[clamped]
    }

    private fun computeDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val results = FloatArray(1)
        Location.distanceBetween(lat1, lon1, lat2, lon2, results)
        return results[0]
    }
}
