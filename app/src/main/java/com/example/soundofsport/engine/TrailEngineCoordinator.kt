package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.SensorSnapshot
import com.example.soundofsport.engine.model.TrailEngineOutput

/**
 * Pure Kotlin coordinator running all 3 engines (Gravity, G-Force, Rhythm) simultaneously
 * on every incoming sensor snapshot and mapping their combined outputs into AudioMixState.
 */
class TrailEngineCoordinator(
    private val gravityEngine: GravityEngine = GravityEngine(),
    private val gForceEngine: GForceEngine = GForceEngine(),
    private val rhythmEngine: RhythmEngine = RhythmEngine(),
    private val audioMapper: TrailAudioMapper = TrailAudioMapper(),
) {
    private var lastSampleTimestampMs: Long? = null
    private var smoothedSampleRateHz = 0f

    fun process(snapshot: SensorSnapshot): TrailEngineOutput {
        updateSampleRate(snapshot.timestampMs)

        val gravityState = gravityEngine.process(snapshot)
        val gForceState = gForceEngine.process(snapshot)
        val rhythmState = rhythmEngine.process(
            snapshot = snapshot,
            descentIntensity = gravityState.descentIntensity,
        )
        val audioMix = audioMapper.map(
            timestampMs = snapshot.timestampMs,
            gravity = gravityState,
            gForce = gForceState,
            rhythm = rhythmState,
        )

        return TrailEngineOutput(
            snapshot = snapshot,
            sampleRateHz = smoothedSampleRateHz,
            gravity = gravityState,
            gForce = gForceState,
            rhythm = rhythmState,
            audioMix = audioMix,
        )
    }

    fun resetPeaks() {
        gravityEngine.resetPeaks()
    }

    private fun updateSampleRate(nowMs: Long) {
        val prev = lastSampleTimestampMs
        lastSampleTimestampMs = nowMs
        if ((prev != null) && (nowMs > prev)) {
            val instantHz = 1000f / (nowMs - prev)
            if (instantHz in 1f..500f) {
                smoothedSampleRateHz = if (smoothedSampleRateHz == 0f) {
                    instantHz
                } else {
                    (smoothedSampleRateHz * 0.9f) + (instantHz * 0.1f)
                }
            }
        }
    }
}
