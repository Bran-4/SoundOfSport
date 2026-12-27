package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.GravityState
import com.example.soundofsport.engine.model.SensorSnapshot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure Kotlin Gravity Engine.
 * Detects free-fall (airtime), landing drop impacts, and barometric descent speed.
 * Safe when barometer is unavailable (falls back cleanly to null altitude/vertical speed).
 */
class GravityEngine(
    private val freeFallThresholdMps2: Float = 2.0f,
    private val airtimeMinDurationMs: Long = 250L,
    private val landingImpactThresholdMps2: Float = 15.0f,
    private val landingWindowMs: Long = 450L,
    private val landingDropDurationMs: Long = 1500L,
    private val fullDescentSpeedMps: Float = 5.0f,
) {
    private var freeFallStartMs: Long? = null
    private var wasInAirtime = false
    private var awaitingLandingUntilMs = 0L
    private var lastJumpDurationMs = 0L
    private var lastLandingImpactMps2 = 0f
    private var lastLandingTimestampMs = 0L

    private var minAccelSinceReset: Float? = null
    private var maxAccelSinceReset: Float? = null
    private var longestFreeFallMsSinceReset = 0L

    private var smoothedAltitudeMeters: Float? = null
    private var lastAltTimestampMs: Long? = null
    private var referenceAltitudeMeters: Float? = null
    private var smoothedVerticalSpeedMps: Float? = null

    fun process(snapshot: SensorSnapshot): GravityState {
        val nowMs = snapshot.timestampMs
        val totalAccel = snapshot.accelerometer.magnitude

        if (totalAccel > 0f) {
            minAccelSinceReset = minAccelSinceReset?.let { min(it, totalAccel) } ?: totalAccel
            maxAccelSinceReset = maxAccelSinceReset?.let { max(it, totalAccel) } ?: totalAccel
        }

        val currentFreeFallMs: Long
        val isAirtime: Boolean

        if (totalAccel in (0f..<freeFallThresholdMps2)) {
            val start = freeFallStartMs ?: nowMs.also { freeFallStartMs = it }
            currentFreeFallMs = (nowMs - start).coerceAtLeast(0L)
            if (currentFreeFallMs > longestFreeFallMsSinceReset) {
                longestFreeFallMsSinceReset = currentFreeFallMs
            }
            isAirtime = currentFreeFallMs >= airtimeMinDurationMs
            if (isAirtime) {
                wasInAirtime = true
            }
        } else {
            if (wasInAirtime) {
                freeFallStartMs?.let { start ->
                    lastJumpDurationMs = (nowMs - start).coerceAtLeast(airtimeMinDurationMs)
                }
                awaitingLandingUntilMs = nowMs + landingWindowMs
                lastLandingImpactMps2 = 0f
                wasInAirtime = false
            }
            freeFallStartMs = null
            currentFreeFallMs = 0L
            isAirtime = false
        }

        if (nowMs <= awaitingLandingUntilMs && totalAccel >= landingImpactThresholdMps2) {
            if (totalAccel > lastLandingImpactMps2) {
                lastLandingImpactMps2 = totalAccel
            }
            lastLandingTimestampMs = nowMs
        }

        val elapsedSinceDrop = if (lastLandingTimestampMs > 0L) {
            (nowMs - lastLandingTimestampMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val isLandingDropActive = elapsedSinceDrop <= landingDropDurationMs
        val dropBoost = if (isLandingDropActive) {
            (1f - (elapsedSinceDrop.toFloat() / landingDropDurationMs.toFloat())).coerceIn(0f, 1f)
        } else {
            0f
        }

        updateBarometer(snapshot.pressureHpa, nowMs)

        // Negative vertical speed means descending; normalize into 0..1 intensity
        val descentMps = smoothedVerticalSpeedMps?.let { (-it).coerceAtLeast(0f) } ?: 0f
        val descentIntensity = (descentMps / fullDescentSpeedMps).coerceIn(0f, 1f)

        return GravityState(
            totalAccelMps2 = totalAccel,
            isAirtime = isAirtime,
            currentFreeFallMs = currentFreeFallMs,
            isLandingDropActive = isLandingDropActive,
            dropBoost = dropBoost,
            lastJumpDurationMs = lastJumpDurationMs,
            lastLandingImpactMps2 = lastLandingImpactMps2,
            altitudeMeters = smoothedAltitudeMeters,
            verticalSpeedMps = smoothedVerticalSpeedMps,
            descentIntensity = descentIntensity,
            minAccelSinceReset = minAccelSinceReset,
            maxAccelSinceReset = maxAccelSinceReset,
            longestFreeFallMsSinceReset = longestFreeFallMsSinceReset,
        )
    }

    fun resetPeaks() {
        minAccelSinceReset = null
        maxAccelSinceReset = null
        longestFreeFallMsSinceReset = 0L
        lastJumpDurationMs = 0L
        lastLandingImpactMps2 = 0f
        lastLandingTimestampMs = 0L
        awaitingLandingUntilMs = 0L
    }

    private fun updateBarometer(pressureHpa: Float?, nowMs: Long) {
        if (pressureHpa == null || pressureHpa <= 0f) {
            smoothedAltitudeMeters = null
            smoothedVerticalSpeedMps = null
            referenceAltitudeMeters = null
            lastAltTimestampMs = null
            return
        }

        val rawAltitude = (44330.0 * (1.0 - (pressureHpa / 1013.25).pow(1.0 / 5.255))).toFloat()
        val prevSmoothed = smoothedAltitudeMeters
        val newSmoothed = if (prevSmoothed == null) {
            rawAltitude
        } else {
            (prevSmoothed * 0.85f) + (rawAltitude * 0.15f)
        }
        smoothedAltitudeMeters = newSmoothed

        val refTime = lastAltTimestampMs
        val refAlt = referenceAltitudeMeters
        if (refTime == null || refAlt == null) {
            lastAltTimestampMs = nowMs
            referenceAltitudeMeters = newSmoothed
            smoothedVerticalSpeedMps = 0f
        } else if (nowMs - refTime >= 500L) {
            val dtSec = (nowMs - refTime) / 1000f
            val instantVSpeed = (newSmoothed - refAlt) / dtSec
            smoothedVerticalSpeedMps = smoothedVerticalSpeedMps?.let {
                (it * 0.6f) + (instantVSpeed * 0.4f)
            } ?: instantVSpeed
            lastAltTimestampMs = nowMs
            referenceAltitudeMeters = newSmoothed
        }
    }
}
