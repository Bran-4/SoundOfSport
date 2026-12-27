package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.AudioMixState
import com.example.soundofsport.engine.model.GForceState
import com.example.soundofsport.engine.model.GravityState
import com.example.soundofsport.engine.model.RhythmState
import com.example.soundofsport.engine.model.TrailRidePhase
import kotlin.math.exp

/**
 * Pure Kotlin Expressive Trail/MTB Audio Mapper.
 * Combines outputs from all 3 parallel engines (Gravity, GForce, Rhythm) into bold,
 * psychoacoustically vivid DSP targets:
 * - Airtime: strips all bass/drums + 360 Hz High-Pass + huge wide Hall Reverb + 0.91x slow-mo
 * - Landing Drop: instant slam back to 20 Hz + sub-bass/drum Drop Punch + dry crisp impact
 * - Berms: directional pan + lateral bermPressure (Haas micro-delay + opposite-ear LPF shadow)
 * - Speed / Full Gas: expands stereo width, opens brightness/drive tension, ramps BPM to +10%
 * - Braking: dramatic downward DJ Low-Pass sweep + subtle tempo pull
 */
class TrailAudioMapper {

    private var current = AudioMixState()
    private var lastTimestampMs: Long? = null

    fun map(
        timestampMs: Long,
        gravity: GravityState,
        gForce: GForceState,
        rhythm: RhythmState,
    ): AudioMixState {
        val dtSec = lastTimestampMs?.let { prev ->
            ((timestampMs - prev).coerceIn(1L, 250L)) / 1000f
        } ?: 0.02f
        lastTimestampMs = timestampMs

        val phase = resolvePhase(gravity, gForce, rhythm)

        val targetDrums: Float
        val targetBass: Float
        val targetVocals: Float
        val targetOther: Float
        val targetLowPassHz: Float
        val targetHighPassHz: Float
        val targetPan: Float
        val targetBermPressure: Float
        val targetStereoWidth: Float
        val targetTensionDrive: Float
        val targetDropPunch: Float
        val targetTempo: Float
        val targetReverb: Float

        when (phase) {
            TrailRidePhase.AIRTIME -> {
                // Weightless floating: remove all low-end gravity & surround in lush hall reverb
                targetDrums = 0.0f
                targetBass = 0.0f
                targetVocals = 1.0f
                targetOther = 0.95f
                targetLowPassHz = 5500f
                targetHighPassHz = 360f
                targetPan = 0f
                targetBermPressure = 0f
                targetStereoWidth = 1.45f
                targetTensionDrive = 0.15f
                targetDropPunch = 0f
                targetTempo = 0.91f
                targetReverb = 0.92f
            }

            TrailRidePhase.LANDING_DROP -> {
                // Maximum contrast slam: full sub-bass gravity returns with transient punch!
                targetDrums = 1.0f
                targetBass = 1.0f
                targetVocals = 1.0f
                targetOther = 1.0f
                targetLowPassHz = MAX_CUTOFF_HZ
                targetHighPassHz = MIN_HPF_HZ
                targetPan = gForce.bermPan
                targetBermPressure = gForce.bermPressure
                targetStereoWidth = 1.35f
                targetTensionDrive = 0.65f
                targetDropPunch = gravity.dropBoost.coerceIn(0f, 1f)
                targetTempo = 1.04f + (rhythm.speedIndex * 0.06f)
                targetReverb = 0f
            }

            TrailRidePhase.TAKEOFF_LIP -> {
                // Compression on jump lip: rising tension lift right before launching into Airtime
                targetDrums = 0.85f
                targetBass = 0.65f
                targetVocals = 0.95f
                targetOther = 1.0f
                targetLowPassHz = 13_000f
                targetHighPassHz = 160f
                targetPan = gForce.bermPan
                targetBermPressure = gForce.bermPressure
                targetStereoWidth = 1.18f
                targetTensionDrive = 0.80f
                targetDropPunch = 0f
                targetTempo = 1.03f
                targetReverb = 0.28f
            }

            TrailRidePhase.IDLE -> {
                // Calm start/climb: narrow intimate stereo, deeply muffled LPF, no drums
                targetDrums = 0f
                targetBass = 0.45f
                targetVocals = 0.80f
                targetOther = 0.60f
                targetLowPassHz = MIN_LPF_HZ
                targetHighPassHz = MIN_HPF_HZ
                targetPan = gForce.bermPan
                targetBermPressure = gForce.bermPressure
                targetStereoWidth = 0.55f + (gForce.bermPressure * 0.15f)
                targetTensionDrive = 0f
                targetDropPunch = 0f
                targetTempo = 1.00f
                targetReverb = (gForce.bermPressure * BERM_REVERB_MAX).coerceIn(0f, BERM_REVERB_MAX)
            }

            TrailRidePhase.TECH_BRAKING -> {
                // Audible braking bite: strong bass/drums, dramatic downward melody filter sweep
                targetDrums = 0.90f
                targetBass = 1.00f
                targetVocals = 0.78f
                targetOther = 0.62f
                targetLowPassHz = lerp(1900f, 680f, gForce.shockIntensity)
                targetHighPassHz = MIN_HPF_HZ
                targetPan = gForce.bermPan
                targetBermPressure = gForce.bermPressure
                targetStereoWidth = 0.75f + (gForce.bermPressure * 0.12f)
                targetTensionDrive = 0.25f
                targetDropPunch = 0f
                targetTempo = 0.97f
                targetReverb = (gForce.bermPressure * BERM_REVERB_MAX).coerceIn(0f, BERM_REVERB_MAX)
            }

            TrailRidePhase.FULL_GAS -> {
                // Maximum adrenaline: wide stereo, crisp exciter tension, +6% to +10% BPM!
                // Carving a berm in Full Gas layers directional spatial reverb & acoustic bowl focus.
                val gasProgress = ((rhythm.speedIndex - 0.72f) / 0.28f).coerceIn(0f, 1f)
                val berm = gForce.bermPressure.coerceIn(0f, 1f)
                targetDrums = 1.0f
                targetBass = 1.0f
                targetVocals = 1.0f
                targetOther = 1.0f
                targetLowPassHz = lerp(MAX_CUTOFF_HZ, 8500f, berm * 0.7f)
                targetHighPassHz = MIN_HPF_HZ
                targetPan = gForce.bermPan
                targetBermPressure = berm
                targetStereoWidth = (lerp(1.18f, 1.38f, gasProgress) + (berm * 0.10f)).coerceAtMost(1.45f)
                targetTensionDrive = lerp(0.55f, 1.0f, gasProgress)
                targetDropPunch = 0f
                targetTempo = lerp(1.06f, 1.10f, gasProgress)
                targetReverb = (berm * BERM_REVERB_MAX).coerceIn(0f, BERM_REVERB_MAX)
            }

            TrailRidePhase.FLOW, TrailRidePhase.BERM -> {
                val energy = rhythm.speedIndex.coerceIn(0f, 1f)
                val berm = gForce.bermPressure.coerceIn(0f, 1f)
                val baseCutoff = lerp(1000f, 17_500f, energy)
                targetDrums = lerp(0.30f, 0.96f, energy)
                targetBass = lerp(0.60f, 0.98f, energy)
                targetVocals = lerp(0.85f, 1.0f, energy)
                targetOther = lerp(0.65f, 1.0f, energy)
                targetLowPassHz = lerp(baseCutoff, minOf(baseCutoff, 7500f), berm * 0.65f)
                targetHighPassHz = MIN_HPF_HZ
                targetPan = gForce.bermPan
                targetBermPressure = berm
                targetStereoWidth = (lerp(0.75f, 1.18f, energy) + (berm * 0.16f)).coerceAtMost(1.42f)
                targetTensionDrive = lerp(0.10f, 0.55f, energy)
                targetDropPunch = 0f
                targetTempo = lerp(1.00f, 1.06f, energy)
                targetReverb = (berm * BERM_REVERB_MAX).coerceIn(0f, BERM_REVERB_MAX)
            }
        }

        // Fast dramatic snap on landing drop & airtime launch; fluid musical glide on trail
        val volumeTimeConstant = when (phase) {
            TrailRidePhase.LANDING_DROP -> 0.03f
            TrailRidePhase.AIRTIME -> 0.06f
            TrailRidePhase.TAKEOFF_LIP -> 0.10f
            else -> 0.18f
        }
        val filterTimeConstant = when (phase) {
            TrailRidePhase.LANDING_DROP -> 0.04f
            TrailRidePhase.AIRTIME -> 0.08f
            TrailRidePhase.TECH_BRAKING -> 0.10f
            else -> 0.22f
        }
        val panTimeConstant = 0.09f
        val tempoTimeConstant = when (phase) {
            TrailRidePhase.LANDING_DROP -> 0.09f
            TrailRidePhase.AIRTIME -> 0.14f
            else -> 0.32f
        }
        val reverbTimeConstant = when (phase) {
            TrailRidePhase.LANDING_DROP -> 0.05f
            TrailRidePhase.AIRTIME -> 0.12f
            else -> 0.18f
        }

        val targetSpeedIntensity = when (phase) {
            TrailRidePhase.AIRTIME, TrailRidePhase.IDLE -> 0f
            TrailRidePhase.TECH_BRAKING -> (rhythm.speedIndex * 0.35f).coerceIn(0f, 1f)
            else -> rhythm.speedIndex.coerceIn(0f, 1f)
        }

        val speedIntensityTimeConstant = when (phase) {
            TrailRidePhase.AIRTIME -> 0.06f
            TrailRidePhase.LANDING_DROP -> 0.08f
            else -> 0.28f
        }

        current = AudioMixState(
            drumsVolume = smooth(current.drumsVolume, targetDrums, dtSec, volumeTimeConstant),
            bassVolume = smooth(current.bassVolume, targetBass, dtSec, volumeTimeConstant),
            vocalsVolume = smooth(current.vocalsVolume, targetVocals, dtSec, volumeTimeConstant),
            otherVolume = smooth(current.otherVolume, targetOther, dtSec, volumeTimeConstant),
            lowPassCutoffHz = smooth(current.lowPassCutoffHz, targetLowPassHz, dtSec, filterTimeConstant),
            highPassCutoffHz = smooth(current.highPassCutoffHz, targetHighPassHz, dtSec, filterTimeConstant),
            stereoPan = smooth(current.stereoPan, targetPan, dtSec, panTimeConstant),
            bermPressure = smooth(current.bermPressure, targetBermPressure, dtSec, panTimeConstant),
            stereoWidth = smooth(current.stereoWidth, targetStereoWidth, dtSec, filterTimeConstant),
            tensionDrive = smooth(current.tensionDrive, targetTensionDrive, dtSec, filterTimeConstant),
            speedIntensity = smooth(current.speedIntensity, targetSpeedIntensity, dtSec, speedIntensityTimeConstant),
            dropPunch = smooth(current.dropPunch, targetDropPunch, dtSec, 0.03f),
            tempoMultiplier = smooth(current.tempoMultiplier, targetTempo, dtSec, tempoTimeConstant),
            reverbMix = smooth(current.reverbMix, targetReverb, dtSec, reverbTimeConstant),
            ridePhase = phase,
        )
        return current
    }

    private fun resolvePhase(
        gravity: GravityState,
        gForce: GForceState,
        rhythm: RhythmState,
    ): TrailRidePhase = when {
        gravity.isAirtime -> TrailRidePhase.AIRTIME
        gravity.isLandingDropActive -> TrailRidePhase.LANDING_DROP
        gravity.isTakeoffCompression -> TrailRidePhase.TAKEOFF_LIP
        rhythm.isFullGas -> TrailRidePhase.FULL_GAS
        gForce.isTechBraking -> TrailRidePhase.TECH_BRAKING
        gForce.isBermActive && rhythm.isMoving -> TrailRidePhase.BERM
        rhythm.isMoving -> TrailRidePhase.FLOW
        else -> TrailRidePhase.IDLE
    }

    private fun smooth(current: Float, target: Float, dtSec: Float, timeConstantSec: Float): Float {
        val alpha = 1f - exp((-dtSec / timeConstantSec).toDouble()).toFloat()
        return current + ((target - current) * alpha.coerceIn(0f, 1f))
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        return start + ((end - start) * f)
    }

    private companion object {
        const val MIN_LPF_HZ = 500f
        const val MAX_CUTOFF_HZ = 20_000f
        const val MIN_HPF_HZ = 20f
        const val BERM_REVERB_MAX = 0.46f
    }
}
