package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.SensorAvailability
import com.example.soundofsport.engine.model.SensorSnapshot
import com.example.soundofsport.engine.model.TrailRidePhase
import com.example.soundofsport.engine.model.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailEnginesTest {

    private val allSensors = SensorAvailability(
        hasAccelerometer = true,
        hasLinearAcceleration = true,
        hasGyroscope = true,
        hasBarometer = true,
    )

    @Test
    fun gravityEngineDetectsAirtimeAndLandingDrop() {
        val engine = GravityEngine()

        val ground = engine.process(
            SensorSnapshot(timestampMs = 0L, accelerometer = Vec3(0f, 9.81f, 0f)),
        )
        assertFalse(ground.isAirtime)
        assertFalse(ground.isLandingDropActive)

        // Short free-fall (200 ms < 250 ms)
        engine.process(SensorSnapshot(timestampMs = 100L, accelerometer = Vec3(0.2f, 0.4f, 0.1f)))
        val shortFall = engine.process(
            SensorSnapshot(timestampMs = 300L, accelerometer = Vec3(0.2f, 0.4f, 0.1f)),
        )
        assertFalse(shortFall.isAirtime)
        assertEquals(200L, shortFall.currentFreeFallMs)

        // Sustained free-fall (300 ms >= 250 ms)
        val airtime = engine.process(
            SensorSnapshot(timestampMs = 400L, accelerometer = Vec3(0.1f, 0.3f, 0.1f)),
        )
        assertTrue(airtime.isAirtime)

        // Immediate landing impact > 15 m/s^2 triggers drop
        val landing = engine.process(
            SensorSnapshot(timestampMs = 420L, accelerometer = Vec3(0f, 23.0f, 0f)),
        )
        assertFalse(landing.isAirtime)
        assertTrue(landing.isLandingDropActive)
        assertEquals(320L, landing.lastJumpDurationMs)
        assertEquals(23.0f, landing.lastLandingImpactMps2, 0.01f)
    }

    @Test
    fun gravityEngineHandlesMissingBarometerSafely() {
        val engine = GravityEngine()
        val noBaro = engine.process(
            SensorSnapshot(timestampMs = 100L, accelerometer = Vec3(0f, 9.81f, 0f), pressureHpa = null),
        )
        assertNull(noBaro.altitudeMeters)
        assertNull(noBaro.verticalSpeedMps)
        assertEquals(0f, noBaro.descentIntensity, 0.001f)

        val withBaro = engine.process(
            SensorSnapshot(timestampMs = 200L, accelerometer = Vec3(0f, 9.81f, 0f), pressureHpa = 1000f),
        )
        assertNotNull(withBaro.altitudeMeters)
        assertNotNull(withBaro.verticalSpeedMps)
    }

    @Test
    fun gForceEngineDetectsBermPanOrientationIndependentlyAndCapsAt75_25() {
        val engine = GForceEngine()

        // Phone held upright (gravity along +Y). Turning right = negative gyro.y => positive pan (Right)
        var state = engine.process(
            SensorSnapshot(
                timestampMs = 0L,
                accelerometer = Vec3(0f, 13.5f, 0f),
                gyroscope = Vec3(0f, -2.5f, 0f),
                availability = allSensors,
            ),
        )
        repeat(20) { i ->
            state = engine.process(
                SensorSnapshot(
                    timestampMs = (i + 1) * 20L,
                    accelerometer = Vec3(0f, 13.5f, 0f),
                    gyroscope = Vec3(0f, -2.5f, 0f),
                    availability = allSensors,
                ),
            )
        }
        assertTrue("Expected berm to be active", state.isBermActive)
        assertTrue("Right turn should pan positive (right)", state.bermPan > 0.25f)
        assertTrue("Pan must never exceed +0.5 (75:25 limit)", state.bermPan <= 0.5f)
    }

    @Test
    fun rhythmEngineReachesFullGasOnHighRmsAndCombinesWithBermInCoordinator() {
        val coordinator = TrailEngineCoordinator()
        var output = coordinator.process(
            SensorSnapshot(
                timestampMs = 0L,
                accelerometer = Vec3(0f, 12.5f, 0f),
                linearAcceleration = Vec3(6f, 6f, 3f),
                gyroscope = Vec3(0f, -1.8f, 0f),
                availability = allSensors,
            ),
        )

        // Sustain high vibrations + right berm turn simultaneously
        repeat(50) { i ->
            output = coordinator.process(
                SensorSnapshot(
                    timestampMs = (i + 1) * 20L,
                    accelerometer = Vec3(0f, 12.5f, 0f),
                    linearAcceleration = Vec3(6f, 6f, 3f),
                    gyroscope = Vec3(0f, -1.8f, 0f),
                    availability = allSensors,
                ),
            )
        }

        assertTrue("Should reach Full Gas", output.rhythm.isFullGas)
        assertEquals(TrailRidePhase.FULL_GAS, output.audioMix.ridePhase)
        assertTrue("Drums should be near 100%", output.audioMix.drumsVolume > 0.9f)
        assertTrue("Tempo should rise into +4..6% range", output.audioMix.tempoMultiplier >= 1.03f)
        assertTrue("Stereo pan from GForceEngine should still apply during Full Gas", output.audioMix.stereoPan > 0.2f)
    }

    @Test
    fun airtimeOverridesFullGasAndLandingSnapsDrumsBack() {
        val coordinator = TrailEngineCoordinator()

        // First ramp up to Full Gas
        repeat(40) { i ->
            coordinator.process(
                SensorSnapshot(
                    timestampMs = i * 20L,
                    accelerometer = Vec3(0f, 9.81f, 0f),
                    linearAcceleration = Vec3(7f, 6f, 2f),
                    availability = allSensors,
                ),
            )
        }

        // Now launch into free-fall for 360 ms
        var t = 800L
        var airtimeOut = coordinator.process(
            SensorSnapshot(timestampMs = t, accelerometer = Vec3(0.1f, 0.2f, 0.1f), availability = allSensors),
        )
        repeat(20) {
            t += 20L
            airtimeOut = coordinator.process(
                SensorSnapshot(
                    timestampMs = t,
                    accelerometer = Vec3(0.1f, 0.2f, 0.1f),
                    linearAcceleration = Vec3(0.2f, 0.2f, 0.1f),
                    availability = allSensors,
                ),
            )
        }

        assertEquals(TrailRidePhase.AIRTIME, airtimeOut.audioMix.ridePhase)
        assertTrue("Drums should drop low during airtime", airtimeOut.audioMix.drumsVolume < 0.35f)
        assertTrue("Reverb should rise during airtime", airtimeOut.audioMix.reverbMix > 0.4f)

        // Land hard (> 15 m/s^2) -> Drop snaps drums & filter back!
        t += 20L
        var dropOut = coordinator.process(
            SensorSnapshot(timestampMs = t, accelerometer = Vec3(0f, 24.0f, 0f), availability = allSensors),
        )
        repeat(3) {
            t += 20L
            dropOut = coordinator.process(
                SensorSnapshot(timestampMs = t, accelerometer = Vec3(0f, 11.0f, 0f), availability = allSensors),
            )
        }

        assertEquals(TrailRidePhase.LANDING_DROP, dropOut.audioMix.ridePhase)
        assertTrue("Drums should snap back quickly on landing drop", dropOut.audioMix.drumsVolume > 0.75f)
    }

    @Test
    fun manualSimulatorSupportsThreeStageJumpGForceAndSpeedControls() {
        val sim = ManualTrailSimulator()
        var t = 0L

        // Hold Accelerate -> speed climbs toward Full Gas
        sim.setAccelerating(true)
        var state = sim.tick(t)
        repeat(60) {
            t += 20L
            state = sim.tick(t)
        }
        sim.setAccelerating(false)
        assertTrue("Accelerating should reach Full Gas", state.speedIndex >= 0.9f)
        assertEquals(TrailRidePhase.FULL_GAS, state.audioMix.ridePhase)
        assertTrue("Full Gas tempo should push strongly above 1.06x", state.audioMix.tempoMultiplier >= 1.07f)
        assertTrue("Full Gas should raise tensionDrive", state.audioMix.tensionDrive >= 0.70f)

        // Set G-Force right (+1.0) -> pans right up to +0.5 (75:25) with high bermPressure
        sim.setGForce(1.0f)
        repeat(30) {
            t += 20L
            state = sim.tick(t)
        }
        assertTrue("Right G-Force should pan right", state.audioMix.stereoPan > 0.35f)
        assertTrue("Pan must never exceed +0.5", state.audioMix.stereoPan <= 0.5f)
        assertTrue("Full berm should raise bermPressure", state.audioMix.bermPressure >= 0.85f)
        assertTrue("Full berm should swell spatial reverb", state.audioMix.reverbMix in 0.25f..0.55f)

        // Jump stage 1: Hold -> TAKEOFF_LIP
        t += 20L
        sim.onJumpButtonPress(t)
        state = sim.tick(t)
        assertEquals(ManualJumpPhase.TAKEOFF_LIP, state.jumpPhase)
        assertEquals(TrailRidePhase.TAKEOFF_LIP, state.audioMix.ridePhase)

        // Jump stage 2: Release -> AIRTIME (weightless HPF, 0% drums/bass, lush hall reverb, slow-mo)
        t += 100L
        sim.onJumpButtonRelease(t)
        repeat(25) {
            t += 20L
            state = sim.tick(t)
        }
        assertEquals(ManualJumpPhase.AIRTIME, state.jumpPhase)
        assertEquals(TrailRidePhase.AIRTIME, state.audioMix.ridePhase)
        assertTrue("Drums should drop near zero in airtime", state.audioMix.drumsVolume < 0.05f)
        assertTrue("Bass should drop near zero in airtime", state.audioMix.bassVolume < 0.05f)
        assertTrue("High-Pass should sweep up for weightless floating", state.audioMix.highPassCutoffHz >= 280f)
        assertTrue("Hall reverb should be high in airtime", state.audioMix.reverbMix >= 0.75f)
        assertTrue("Stereo width should expand in airtime", state.audioMix.stereoWidth >= 1.35f)
        assertTrue("Airtime should slow tempo for float feel", state.audioMix.tempoMultiplier <= 0.94f)

        // Jump stage 3: Press -> LANDING_DROP (instant drop with punch & HPF snap back to 20 Hz!)
        t += 20L
        sim.onJumpButtonPress(t)
        repeat(4) {
            t += 20L
            state = sim.tick(t)
        }
        assertEquals(ManualJumpPhase.LANDING_DROP, state.jumpPhase)
        assertEquals(TrailRidePhase.LANDING_DROP, state.audioMix.ridePhase)
        assertTrue("Drums should snap back on landing drop", state.audioMix.drumsVolume > 0.85f)
        assertTrue("Drop punch should fire on landing", state.audioMix.dropPunch > 0.5f)
        assertTrue("High-Pass should snap back low on landing", state.audioMix.highPassCutoffHz < 80f)

        // Braking decreases speed and activates braking/tech phase after drop ends
        t += 1300L
        sim.onJumpButtonRelease(t)
        sim.setBraking(true)
        repeat(25) {
            t += 20L
            state = sim.tick(t)
        }
        assertTrue("Braking should lower speed", state.speedIndex < 0.7f)
        assertEquals(TrailRidePhase.TECH_BRAKING, state.audioMix.ridePhase)
        assertTrue("Braking should sweep Low-Pass strongly down", state.audioMix.lowPassCutoffHz < 1600f)
    }
}
