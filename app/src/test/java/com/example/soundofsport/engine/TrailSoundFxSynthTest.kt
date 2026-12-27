package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.TrailRidePhase
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrailSoundFxSynthTest {

    @Test
    fun producesCleanZeroNoiseDropBoomAndStaysSilentInAllOtherPhases() {
        val sampleRate = 44_100
        val synth = TrailSoundFxSynth(sampleRate)

        // All non-landing phases must remain completely silent (zero hiss/noise in berm, airtime, full gas)
        val silentPhases = listOf(
            TrailRidePhase.IDLE,
            TrailRidePhase.FLOW,
            TrailRidePhase.BERM,
            TrailRidePhase.TECH_BRAKING,
            TrailRidePhase.TAKEOFF_LIP,
            TrailRidePhase.AIRTIME,
            TrailRidePhase.FULL_GAS,
        )
        for (phase in silentPhases) {
            repeat(500) {
                synth.processSample(phase)
                assertTrue("Phase $phase must produce zero noise", synth.isQuiet())
            }
        }

        // LANDING_DROP triggers a clean, bounded 808 Sub-Bass Boom that decays smoothly to silence
        var boomPeak = 0f
        repeat(sampleRate / 4) {
            synth.processSample(TrailRidePhase.LANDING_DROP)
            assertTrue(synth.outLeft.isFinite() && synth.outRight.isFinite())
            boomPeak = maxOf(boomPeak, abs(synth.outLeft), abs(synth.outRight))
        }
        assertTrue("Landing Drop boom should be clearly audible (peak=$boomPeak)", boomPeak > 0.25f)
        assertTrue("Boom must stay safely bounded", boomPeak <= 0.85f)

        // After 0.4s it finishes completely cleanly
        repeat(sampleRate / 4) {
            synth.processSample(TrailRidePhase.LANDING_DROP)
        }
        assertTrue("Boom should finish completely cleanly", synth.isQuiet())
    }
}
