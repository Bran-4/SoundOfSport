package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.TrailRidePhase
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure Kotlin, zero-noise, zero-allocation Impact FX generator.
 * Produces ONLY a clean, pitch-dropping 808 Sub-Bass Boom on LANDING_DROP
 * (pure sine wave 105 Hz -> 42 Hz, 0% white noise, never clashes with song key or rhythm).
 * All speed/tension beat intensification is applied directly to the song's REAL drums & bass stems
 * in SyncedStemAudioEngine for 100% rhythm lock and zero artificial clutter.
 */
class TrailSoundFxSynth(
    sampleRate: Int,
) {
    private val invSampleRate = 1.0f / sampleRate.coerceAtLeast(1).toFloat()

    var outLeft: Float = 0f
        private set
    var outRight: Float = 0f
        private set

    private var boomActive = false
    private var boomTimeSec = 0f
    private var boomPhase = 0.0
    private var lastPhase = TrailRidePhase.IDLE

    fun reset() {
        boomActive = false
        boomTimeSec = 0f
        boomPhase = 0.0
        lastPhase = TrailRidePhase.IDLE
        outLeft = 0f
        outRight = 0f
    }

    /**
     * Generates one stereo sample of clean zero-noise landing impact sub-bass into [outLeft]/[outRight].
     */
    fun processSample(ridePhase: TrailRidePhase) {
        if ((ridePhase == TrailRidePhase.LANDING_DROP) && (lastPhase != TrailRidePhase.LANDING_DROP)) {
            boomActive = true
            boomTimeSec = 0f
            boomPhase = 0.0
        }
        lastPhase = ridePhase

        if (!boomActive) {
            outLeft = 0f
            outRight = 0f
            return
        }

        boomTimeSec += invSampleRate
        if (boomTimeSec >= 0.34f) {
            boomActive = false
            outLeft = 0f
            outRight = 0f
            return
        }

        // Pure, warm, zero-noise 808 sine sweep (105 Hz -> 42 Hz)
        val freq = 42.0 + (63.0 * exp((-boomTimeSec / 0.050f).toDouble()))
        boomPhase += (2.0 * PI * freq) * invSampleRate.toDouble()
        val attack = (boomTimeSec / 0.005f).coerceIn(0f, 1f)
        val decay = exp((-boomTimeSec / 0.115f).toDouble()).toFloat()
        val sample = (sin(boomPhase).toFloat() * attack * decay * 0.36f).coerceIn(-0.85f, 0.85f)

        outLeft = sample
        outRight = sample
    }

    fun isQuiet(): Boolean = (abs(outLeft) < 1e-4f) && (abs(outRight) < 1e-4f)
}
