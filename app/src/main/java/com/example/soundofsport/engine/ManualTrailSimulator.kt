package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.AudioMixState
import com.example.soundofsport.engine.model.GForceState
import com.example.soundofsport.engine.model.GravityState
import com.example.soundofsport.engine.model.RhythmState
import kotlin.math.abs

enum class ManualJumpPhase {
    GROUND,
    TAKEOFF_LIP,
    AIRTIME,
    LANDING_DROP,
}

data class ManualSimulatorState(
    val gForceInput: Float = 0f,
    val speedIndex: Float = 0.45f,
    val isAccelerating: Boolean = false,
    val isBraking: Boolean = false,
    val jumpPhase: ManualJumpPhase = ManualJumpPhase.GROUND,
    val airtimeMs: Long = 0L,
    val audioMix: AudioMixState = AudioMixState(),
)

/**
 * Pure Kotlin interactive trail physics simulator for desk/headphone testing.
 * Drives the exact same TrailAudioMapper used by real hardware sensors:
 * - G-Force slider (-1.0 Left .. +1.0 Right) -> berm stereo pan (max 75:25)
 * - Accelerate button (tap/hold) -> raises speedIndex (0..100%)
 * - Brake button (tap/hold) -> lowers speedIndex + triggers braking/tech response
 * - Jump button 3-stage cycle:
 *     1. Hold down -> TAKEOFF_LIP (compression on jump lip)
 *     2. Release   -> AIRTIME (flying in air: drums drop, reverb & slow-mo active)
 *     3. Press     -> LANDING_DROP (instant drop impact: drums/bass/filter snap to 100%)
 */
class ManualTrailSimulator(
    private val audioMapper: TrailAudioMapper = TrailAudioMapper(),
) {
    private var gForceInput = 0f
    private var speedIndex = 0.45f
    private var isAccelerating = false
    private var isBraking = false
    private var jumpPhase = ManualJumpPhase.GROUND
    private var airtimeStartMs = 0L
    private var landingDropUntilMs = 0L
    private var lastJumpDurationMs = 0L
    private var lastTickMs: Long? = null

    fun setGForce(value: Float) {
        gForceInput = value.coerceIn(-1f, 1f)
    }

    fun setAccelerating(pressed: Boolean) {
        if (pressed && !isAccelerating) {
            // Immediate responsive nudge on tap, followed by continuous ramp while held
            speedIndex = (speedIndex + 0.06f).coerceIn(0f, 1f)
        }
        isAccelerating = pressed
        if (pressed) isBraking = false
    }

    fun setBraking(pressed: Boolean) {
        if (pressed && !isBraking) {
            speedIndex = (speedIndex - 0.07f).coerceIn(0f, 1f)
        }
        isBraking = pressed
        if (pressed) isAccelerating = false
    }

    fun onJumpButtonPress(nowMs: Long) {
        when (jumpPhase) {
            ManualJumpPhase.AIRTIME -> {
                // Pressing while airborne triggers immediate Landing Drop!
                lastJumpDurationMs = (nowMs - airtimeStartMs).coerceAtLeast(250L)
                jumpPhase = ManualJumpPhase.LANDING_DROP
                landingDropUntilMs = nowMs + LANDING_DROP_DURATION_MS
            }

            ManualJumpPhase.GROUND, ManualJumpPhase.LANDING_DROP -> {
                // Holding button simulates loading suspension on the takeoff lip
                jumpPhase = ManualJumpPhase.TAKEOFF_LIP
            }

            ManualJumpPhase.TAKEOFF_LIP -> Unit
        }
    }

    fun onJumpButtonRelease(nowMs: Long) {
        if (jumpPhase == ManualJumpPhase.TAKEOFF_LIP) {
            // Releasing from the jump lip launches into Airtime!
            jumpPhase = ManualJumpPhase.AIRTIME
            airtimeStartMs = nowMs
        }
    }

    fun tick(nowMs: Long): ManualSimulatorState {
        val dtSec = lastTickMs?.let { prev ->
            ((nowMs - prev).coerceIn(1L, 200L)) / 1000f
        } ?: 0.02f
        lastTickMs = nowMs

        if (isAccelerating) {
            speedIndex = (speedIndex + (ACCEL_RATE_PER_SEC * dtSec)).coerceIn(0f, 1f)
        } else if (isBraking) {
            speedIndex = (speedIndex - (BRAKE_RATE_PER_SEC * dtSec)).coerceIn(0f, 1f)
        }

        if ((jumpPhase == ManualJumpPhase.LANDING_DROP) && (nowMs >= landingDropUntilMs)) {
            jumpPhase = ManualJumpPhase.GROUND
        }

        val currentAirtimeMs = if (jumpPhase == ManualJumpPhase.AIRTIME) {
            (nowMs - airtimeStartMs).coerceAtLeast(0L)
        } else {
            0L
        }

        val isAirtime = jumpPhase == ManualJumpPhase.AIRTIME
        val isLandingDrop = jumpPhase == ManualJumpPhase.LANDING_DROP
        val isTakeoffLip = jumpPhase == ManualJumpPhase.TAKEOFF_LIP

        val dropBoost = if (isLandingDrop) {
            ((landingDropUntilMs - nowMs).toFloat() / LANDING_DROP_DURATION_MS.toFloat())
                .coerceIn(0f, 1f)
        } else {
            0f
        }

        val totalAccel = when (jumpPhase) {
            ManualJumpPhase.AIRTIME -> 0.4f
            ManualJumpPhase.LANDING_DROP -> 22.0f
            ManualJumpPhase.TAKEOFF_LIP -> 16.5f
            ManualJumpPhase.GROUND -> 9.81f + (abs(gForceInput) * 4.5f)
        }

        val gravityState = GravityState(
            totalAccelMps2 = totalAccel,
            isTakeoffCompression = isTakeoffLip,
            isAirtime = isAirtime,
            currentFreeFallMs = currentAirtimeMs,
            isLandingDropActive = isLandingDrop,
            dropBoost = dropBoost,
            lastJumpDurationMs = lastJumpDurationMs,
            lastLandingImpactMps2 = if (isLandingDrop) 22.0f else 0f,
        )

        val bermPan = (gForceInput * 0.5f).coerceIn(-0.5f, 0.5f)
        val gForceState = GForceState(
            verticalYawRateRadPerSec = -gForceInput * 1.8f,
            excessG = if (isTakeoffLip) 0.70f else abs(gForceInput) * 0.65f,
            bermPan = bermPan,
            bermPressure = abs(gForceInput).coerceIn(0f, 1f),
            isBermActive = abs(bermPan) >= 0.15f,
            shockIntensity = if (isBraking) 0.90f else 0f,
            isTechBraking = isBraking,
        )

        val rhythmState = RhythmState(
            linearAccelMps2 = speedIndex * 9.0f,
            vibrationRms = speedIndex * 8.5f,
            speedIndex = speedIndex,
            isMoving = speedIndex >= 0.12f,
            isFullGas = speedIndex >= 0.72f,
        )

        val audioMix = audioMapper.map(
            timestampMs = nowMs,
            gravity = gravityState,
            gForce = gForceState,
            rhythm = rhythmState,
        )

        return ManualSimulatorState(
            gForceInput = gForceInput,
            speedIndex = speedIndex,
            isAccelerating = isAccelerating,
            isBraking = isBraking,
            jumpPhase = jumpPhase,
            airtimeMs = currentAirtimeMs,
            audioMix = audioMix,
        )
    }

    private companion object {
        const val ACCEL_RATE_PER_SEC = 0.50f
        const val BRAKE_RATE_PER_SEC = 0.65f
        const val LANDING_DROP_DURATION_MS = 1200L
    }
}
