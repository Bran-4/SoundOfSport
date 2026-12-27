package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.GForceState
import com.example.soundofsport.engine.model.SensorSnapshot
import com.example.soundofsport.engine.model.Vec3
import kotlin.math.abs

/**
 * Pure Kotlin G-Force / Flow Engine.
 * Estimates orientation-independent horizontal turning (berms) by projecting gyroscope
 * rotation onto the smoothed gravity vector, combined with G-load for stereo panning
 * (strictly capped at +/-0.5 => max ~75:25 channel balance), and detects sharp technical
 * shocks / braking events.
 */
class GForceEngine(
    private val maxPan: Float = 0.5f,
    private val fullTurnRateRadPerSec: Float = 1.8f,
    private val bermActivationPanThreshold: Float = 0.15f,
    private val shockThresholdMps2: Float = 6.5f,
    private val shockFullMps2: Float = 16.0f,
) {
    private var gravityEstimate = Vec3(0f, 9.81f, 0f)
    private var hasGravityInit = false

    private var smoothedYawRate = 0f
    private var smoothedExcessG = 0f
    private var smoothedBermPan = 0f
    private var shockEnvelope = 0f

    fun process(snapshot: SensorSnapshot): GForceState {
        val accel = snapshot.accelerometer
        val totalAccel = accel.magnitude

        // Slow gravity direction tracker (paused during free-fall so direction stays stable)
        if (totalAccel > 4.0f) {
            gravityEstimate = if (!hasGravityInit) {
                hasGravityInit = true
                accel
            } else {
                val alpha = 0.92f
                Vec3(
                    x = (alpha * gravityEstimate.x) + ((1f - alpha) * accel.x),
                    y = (alpha * gravityEstimate.y) + ((1f - alpha) * accel.y),
                    z = (alpha * gravityEstimate.z) + ((1f - alpha) * accel.z),
                )
            }
        }

        // Dot product of gyro with unit gravity vector gives true left/right yaw rate
        // regardless of how the phone is tilted in a pocket or mount.
        val gravityUp = gravityEstimate.normalized()
        val rawVerticalYaw = if (snapshot.availability.hasGyroscope) {
            snapshot.gyroscope.dot(gravityUp)
        } else {
            0f
        }
        smoothedYawRate = (smoothedYawRate * 0.78f) + (rawVerticalYaw * 0.22f)

        // Extra G-load above 1G (berms compress suspension & rider -> > 1.0 G)
        val rawExcessG = ((totalAccel / GRAVITY_MPS2) - 1.0f).coerceAtLeast(0f)
        smoothedExcessG = (smoothedExcessG * 0.82f) + (rawExcessG * 0.18f)

        // Turn direction: positive CCW (left) -> negative pan; negative CW (right) -> positive pan.
        // Excess G amplifies pan in real berms while still responding smoothly to turning in hand.
        val normalizedTurn = (-smoothedYawRate / fullTurnRateRadPerSec).coerceIn(-1f, 1f)
        val gBoost = (0.55f + (smoothedExcessG * 0.9f)).coerceIn(0.55f, 1.35f)
        val targetPan = (normalizedTurn * maxPan * gBoost).coerceIn(-maxPan, maxPan)

        // Small deadzone around center to keep straight-line riding dead-center (0.0)
        val deadzonedTarget = if (abs(targetPan) < 0.04f) 0f else targetPan
        smoothedBermPan = (smoothedBermPan * 0.75f) + (deadzonedTarget * 0.25f)

        val isBermActive = abs(smoothedBermPan) >= bermActivationPanThreshold
        val panRatio = (abs(smoothedBermPan) / maxPan).coerceIn(0f, 1f)
        val bermPressure = (panRatio * (0.65f + (smoothedExcessG * 0.70f))).coerceIn(0f, 1f)

        // Technical / braking shock envelope (fast attack on sharp impacts, gentle decay)
        val linearMag = snapshot.linearAcceleration.magnitude
        val rawShock = ((linearMag - shockThresholdMps2) / (shockFullMps2 - shockThresholdMps2))
            .coerceIn(0f, 1f)
        shockEnvelope = if (rawShock > shockEnvelope) {
            (shockEnvelope * 0.45f) + (rawShock * 0.55f)
        } else {
            shockEnvelope * 0.92f
        }
        val isTechBraking = shockEnvelope >= 0.35f

        return GForceState(
            verticalYawRateRadPerSec = smoothedYawRate,
            excessG = smoothedExcessG,
            bermPan = smoothedBermPan,
            bermPressure = bermPressure,
            isBermActive = isBermActive,
            shockIntensity = shockEnvelope,
            isTechBraking = isTechBraking,
        )
    }

    private companion object {
        const val GRAVITY_MPS2 = 9.81f
    }
}
