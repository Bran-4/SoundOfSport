package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.RhythmState
import com.example.soundofsport.engine.model.SensorSnapshot
import kotlin.math.sqrt

/**
 * Pure Kotlin Rhythm / Speed Engine.
 * Estimates trail speed & energy from rolling RMS vibrations (linear acceleration),
 * optionally fused with barometric descent intensity when available.
 */
class RhythmEngine(
    private val rmsWindowSize: Int = 25,
    private val idleRmsThresholdMps2: Float = 0.6f,
    private val fullGasRmsMps2: Float = 8.5f,
    private val movingThreshold: Float = 0.12f,
    private val fullGasThreshold: Float = 0.72f,
) {
    private val rmsBuffer = FloatArray(rmsWindowSize)
    private var rmsIndex = 0
    private var rmsCount = 0
    private var smoothedSpeedIndex = 0f

    fun process(
        snapshot: SensorSnapshot,
        descentIntensity: Float = 0f,
    ): RhythmState {
        val linearMag = snapshot.linearAcceleration.magnitude

        rmsBuffer[rmsIndex] = linearMag
        rmsIndex = (rmsIndex + 1) % rmsWindowSize
        if (rmsCount < rmsWindowSize) rmsCount++

        val rms = computeRms()
        val rmsScore = ((rms - idleRmsThresholdMps2) / (fullGasRmsMps2 - idleRmsThresholdMps2))
            .coerceIn(0f, 1f)

        // When barometer reports active descent, fuse 75% RMS + 25% descent; otherwise 100% RMS
        val rawSpeedIndex = if (snapshot.availability.hasBarometer && (descentIntensity > 0.05f)) {
            ((rmsScore * 0.75f) + (descentIntensity * 0.25f)).coerceIn(0f, 1f)
        } else {
            rmsScore
        }

        // Smooth speed estimate so tempo/filter react organically without jitter
        val alpha = if (rawSpeedIndex > smoothedSpeedIndex) 0.18f else 0.08f
        smoothedSpeedIndex += (rawSpeedIndex - smoothedSpeedIndex) * alpha

        return RhythmState(
            linearAccelMps2 = linearMag,
            vibrationRms = rms,
            speedIndex = smoothedSpeedIndex,
            isMoving = smoothedSpeedIndex >= movingThreshold,
            isFullGas = smoothedSpeedIndex >= fullGasThreshold,
        )
    }

    private fun computeRms(): Float {
        if (rmsCount == 0) return 0f
        var sumSquares = 0.0
        for (i in 0 until rmsCount) {
            val v = rmsBuffer[i].toDouble()
            sumSquares += v * v
        }
        return sqrt(sumSquares / rmsCount).toFloat()
    }
}
