package com.example.soundofsport.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ReverbStabilityTest {

    @Test
    fun hallReverbNeverSelfOscillatesAndDecaysCleanly() {
        val sampleRate = 44_100
        val reverb = StereoHallReverb(sampleRate)

        var maxPeak = 0f
        // Feed 3 seconds of loud multi-frequency signal
        for (n in 0 until (sampleRate * 3)) {
            val t = n.toDouble() / sampleRate.toDouble()
            val input = (
                (0.5 * sin(2.0 * PI * 440.0 * t)) +
                    (0.3 * sin(2.0 * PI * 2200.0 * t)) +
                    (0.2 * sin(2.0 * PI * 7500.0 * t))
                ).toFloat()
            val outL = reverb.processLeft(input)
            val outR = reverb.processRight(input)
            assertTrue("Reverb L must remain finite", outL.isFinite())
            assertTrue("Reverb R must remain finite", outR.isFinite())
            maxPeak = maxOf(maxPeak, abs(outL), abs(outR))
        }
        assertTrue("Reverb output must stay strictly bounded (peak=$maxPeak)", maxPeak < 2.0f)

        // Feed 3 seconds of silence and verify tail decays smoothly toward 0 (no ringing!)
        var tailEndPeak = 0f
        for (n in 0 until (sampleRate * 3)) {
            val outL = reverb.processLeft(0f)
            val outR = reverb.processRight(0f)
            if (n >= sampleRate * 2) {
                tailEndPeak = maxOf(tailEndPeak, abs(outL), abs(outR))
            }
        }
        assertTrue("Reverb tail should decay cleanly without ringing (tailEndPeak=$tailEndPeak)", tailEndPeak < 0.05f)
    }
}
