package com.example.soundofsport.engine.model

/**
 * Output of GravityEngine: jumps (airtime), landing drops, and barometric descent.
 */
data class GravityState(
    val totalAccelMps2: Float = 0f,
    val isTakeoffCompression: Boolean = false,
    val isAirtime: Boolean = false,
    val currentFreeFallMs: Long = 0L,
    val isLandingDropActive: Boolean = false,
    val dropBoost: Float = 0f,
    val lastJumpDurationMs: Long = 0L,
    val lastLandingImpactMps2: Float = 0f,
    val altitudeMeters: Float? = null,
    val verticalSpeedMps: Float? = null,
    val descentIntensity: Float = 0f,
    val minAccelSinceReset: Float? = null,
    val maxAccelSinceReset: Float? = null,
    val longestFreeFallMsSinceReset: Long = 0L,
)

/**
 * Output of GForceEngine: berms/turns (stereo panning + lateral pressure) and braking/tech load.
 */
data class GForceState(
    val verticalYawRateRadPerSec: Float = 0f,
    val excessG: Float = 0f,
    val bermPan: Float = 0f,
    val bermPressure: Float = 0f,
    val isBermActive: Boolean = false,
    val shockIntensity: Float = 0f,
    val isTechBraking: Boolean = false,
)

/**
 * Output of RhythmEngine: vibration RMS and normalized trail speed/flow intensity.
 */
data class RhythmState(
    val linearAccelMps2: Float = 0f,
    val vibrationRms: Float = 0f,
    val speedIndex: Float = 0f,
    val isMoving: Boolean = false,
    val isFullGas: Boolean = false,
)

/**
 * Dominant ride phase computed by TrailAudioMapper for display and audio routing.
 */
enum class TrailRidePhase(val label: String) {
    IDLE("Štart / Pokoj"),
    TECH_BRAKING("Technická / Brzdenie"),
    FLOW("Jazda / Flow"),
    FULL_GAS("Full Gas"),
    BERM("Klopka"),
    TAKEOFF_LIP("Náraz na odraz (Napätie)"),
    AIRTIME("Airtime / Vznášanie"),
    LANDING_DROP("Dopad / Drop!"),
}

/**
 * Platform-independent expressive DSP target parameters for the 4-stem audio engine.
 * - Stem volumes: 0.0f .. 1.0f
 * - lowPassCutoffHz: 500f .. 20000f (muffled idle / brake sweep -> wide open full gas)
 * - highPassCutoffHz: 20f .. 450f (360+ Hz in Airtime removes bass weight for floating feel)
 * - stereoPan: -0.5f (75% L / 25% R) .. +0.5f (25% L / 75% R)
 * - bermPressure: 0.0f .. 1.0f (drives Haas micro-delay, opposite-ear LPF shadow & pressure boost)
 * - stereoWidth: 0.55f (narrow idle) .. 1.45f (wide floating airtime)
 * - tensionDrive: 0.0f .. 1.0f (brightness exciter & warm analog energy on speed/takeoff)
 * - dropPunch: 0.0f .. 1.0f (brief sub-bass + drum slam immediately after landing)
 * - tempoMultiplier: 0.91f (slow-mo airtime) .. 1.10f (full gas +10% BPM, pitch preserved)
 * - reverbMix: 0.0f .. 1.0f (lush hall reverb wash in Airtime)
 */
data class AudioMixState(
    val drumsVolume: Float = 0f,
    val bassVolume: Float = 0.45f,
    val vocalsVolume: Float = 0.80f,
    val otherVolume: Float = 0.60f,
    val lowPassCutoffHz: Float = 500f,
    val highPassCutoffHz: Float = 20f,
    val stereoPan: Float = 0f,
    val bermPressure: Float = 0f,
    val stereoWidth: Float = 0.55f,
    val tensionDrive: Float = 0f,
    val speedIntensity: Float = 0f,
    val dropPunch: Float = 0f,
    val tempoMultiplier: Float = 1.0f,
    val reverbMix: Float = 0f,
    val ridePhase: TrailRidePhase = TrailRidePhase.IDLE,
)

/**
 * Combined output of all 3 parallel engines plus the mapped audio mix state.
 */
data class TrailEngineOutput(
    val snapshot: SensorSnapshot = SensorSnapshot(),
    val sampleRateHz: Float = 0f,
    val gravity: GravityState = GravityState(),
    val gForce: GForceState = GForceState(),
    val rhythm: RhythmState = RhythmState(),
    val audioMix: AudioMixState = AudioMixState(),
)
