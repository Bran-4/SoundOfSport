package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.SongSection
import com.example.soundofsport.engine.model.SongStructureMap
import com.example.soundofsport.engine.model.SongZoneType
import com.example.soundofsport.engine.model.TrailRidePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class SongStructureTest {

    @Test
    fun analyzerDetects128BpmAndClassifiesCalmFlowDropSections() {
        val sampleRate = 44_100
        val bpm = 128.0
        val beatFrames = ((60.0 / bpm) * sampleRate).toInt()
        val totalSeconds = 36
        val totalFrames = sampleRate * totalSeconds

        // Synthetic track with 3 clear energy tiers:
        // 0..12s: CALM (quiet pad, almost no drums)
        // 12..24s: FLOW (moderate groove + drums)
        // 24..36s: DROP (loud full drums + bass + melody)
        val drumsSampler = SongStructureAnalyzer.MonoFrameSampler { f ->
            val sec = f.toFloat() / sampleRate.toFloat()
            val posInBeat = f % beatFrames
            val kickEnv = if (posInBeat < 2400) 1f - (posInBeat / 2400f) else 0f
            val tone = sin((2.0 * PI * 75.0 * f) / sampleRate).toFloat()
            when {
                sec < 12f -> kickEnv * tone * 0.08f
                sec < 24f -> kickEnv * tone * 0.48f
                else -> kickEnv * tone * 1.0f
            }
        }
        val bassSampler = SongStructureAnalyzer.MonoFrameSampler { f ->
            val sec = f.toFloat() / sampleRate.toFloat()
            val wave = sin((2.0 * PI * 110.0 * f) / sampleRate).toFloat()
            when {
                sec < 12f -> wave * 0.05f
                sec < 24f -> wave * 0.45f
                else -> wave * 0.95f
            }
        }
        val otherSampler = SongStructureAnalyzer.MonoFrameSampler { f ->
            val sec = f.toFloat() / sampleRate.toFloat()
            val wave = sin((2.0 * PI * 440.0 * f) / sampleRate).toFloat()
            when {
                sec < 12f -> wave * 0.15f
                sec < 24f -> wave * 0.45f
                else -> wave * 0.85f
            }
        }

        val map = SongStructureAnalyzer.analyze(
            totalFrames = totalFrames,
            sampleRate = sampleRate,
            drumsSampler = drumsSampler,
            bassSampler = bassSampler,
            vocalsSampler = { 0f },
            otherSampler = otherSampler,
        )

        assertTrue(
            "Expected sub-BPM accuracy close to 128, got ${map.bpm}",
            abs(map.bpm - 128f) <= 1.5f,
        )
        assertTrue("Should produce multiple sections", map.sections.size >= 3)
        assertTrue("Should classify at least one CALM section", map.sectionsOf(SongZoneType.CALM).isNotEmpty())
        assertTrue("Should classify at least one FLOW section", map.sectionsOf(SongZoneType.FLOW).isNotEmpty())
        assertTrue("Should classify at least one DROP section", map.sectionsOf(SongZoneType.DROP).isNotEmpty())

        // Opening should be CALM, climax near end should be DROP
        assertEquals(SongZoneType.CALM, map.sections.first().zone)
        assertEquals(SongZoneType.DROP, map.sections.last().zone)
    }

    @Test
    fun schedulerUsesBarQuantizedDjCrossfadeDebounceAndInstantLandingDrop() {
        val sampleRate = 44_100
        val beatFrames = 22_050 // 120 BPM
        val barFrames = beatFrames * 4 // 2.0s per bar
        val secLen = barFrames * 8 // 16s per section

        val sections = listOf(
            SongSection(0, 0, secLen, 0L, 16000L, 0.1f, 0.1f, SongZoneType.CALM),
            SongSection(1, secLen, secLen * 2, 16000L, 32000L, 0.5f, 0.5f, SongZoneType.FLOW),
            SongSection(2, secLen * 2, secLen * 3, 32000L, 48000L, 0.95f, 0.95f, SongZoneType.DROP),
            SongSection(3, secLen * 3, secLen * 4, 48000L, 64000L, 0.55f, 0.55f, SongZoneType.FLOW),
            SongSection(4, secLen * 4, secLen * 5, 64000L, 80000L, 0.98f, 0.98f, SongZoneType.DROP),
        )
        val map = SongStructureMap(
            bpm = 120f,
            beatIntervalFrames = beatFrames,
            firstBeatFrame = 0,
            firstBarFrame = 0,
            totalFrames = secLen * 5,
            sampleRate = sampleRate,
            sections = sections,
        )

        val scheduler = DynamicSectionScheduler(map)

        // Brief 0.5s FULL_GAS blip in FLOW should NOT jump (debounced < 1.4s)
        var frame = secLen + 10_000
        repeat(40) {
            val cmd = scheduler.evaluate(frame, 512, TrailRidePhase.FULL_GAS, isCrossfadeActive = false)
            assertNull("Brief blip should be debounced without jumping", cmd)
            frame += 512
        }

        // Sustained FULL_GAS (> 1.4s) schedules a long 4-beat DJ crossfade aligned to the next bar!
        var barMixCmd: SectionJumpCommand? = null
        repeat(260) {
            val cmd = scheduler.evaluate(frame, 512, TrailRidePhase.FULL_GAS, isCrossfadeActive = false)
            if (cmd != null) {
                barMixCmd = cmd
            }
            frame += 512
        }
        assertNotNull("Sustained Full Gas should trigger bar-aligned DJ mix", barMixCmd)
        assertEquals(2, barMixCmd!!.targetSection.index)
        assertTrue(
            "DJ crossfade should be a smooth ~4-beat mix (> 1.2s)",
            barMixCmd!!.crossfadeFrames >= (sampleRate * 1.2f).toInt(),
        )

        // While in AIRTIME inside a FLOW section -> must NOT jump mid-air
        val midAir = scheduler.evaluate(
            currentFrame = secLen + 10_000,
            chunkFrames = 512,
            ridePhase = TrailRidePhase.AIRTIME,
            isCrossfadeActive = false,
        )
        assertNull("Must not jump mid-air", midAir)

        // Landing Drop immediately snaps to next fresh DROP section (#4), rotating from #2!
        val dropSnap = scheduler.evaluate(
            currentFrame = secLen + 10_512,
            chunkFrames = 512,
            ridePhase = TrailRidePhase.LANDING_DROP,
            isCrossfadeActive = false,
        )
        assertNotNull("Landing should trigger immediate drop snap", dropSnap)
        assertEquals(4, dropSnap!!.targetSection.index)
        assertTrue(dropSnap.isLandingDropSnap)
        assertNotEquals(barMixCmd!!.targetSection.index, dropSnap.targetSection.index)
    }

    @Test
    fun structureMapSerializesAndDeserializesRoundTrip() {
        val original = SongStructureMap(
            bpm = 131.4f,
            beatIntervalFrames = 20_137,
            firstBeatFrame = 1024,
            firstBarFrame = 1024,
            totalFrames = 9_600_000,
            sampleRate = 44_100,
            sections = listOf(
                SongSection(0, 0, 320_000, 0L, 7256L, 0.12f, 0.08f, SongZoneType.CALM),
                SongSection(1, 320_000, 640_000, 7256L, 14512L, 0.54f, 0.49f, SongZoneType.FLOW),
                SongSection(2, 640_000, 960_000, 14512L, 21768L, 0.96f, 0.91f, SongZoneType.DROP),
            ),
        )
        val encoded = original.serialize()
        val decoded = SongStructureMap.deserialize(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun schedulerDoesNotLoopFinalSectionWhenLoopingDisabled() {
        val sampleRate = 44_100
        val beatFrames = 22_050
        val secLen = beatFrames * 16
        val map = SongStructureMap(
            bpm = 120f,
            beatIntervalFrames = beatFrames,
            firstBeatFrame = 0,
            totalFrames = secLen * 3,
            sampleRate = sampleRate,
            sections = listOf(
                SongSection(0, 0, secLen, 0L, 8_000L, 0.2f, 0.2f, SongZoneType.CALM),
                SongSection(1, secLen, secLen * 2, 8_000L, 16_000L, 0.6f, 0.6f, SongZoneType.FLOW),
                SongSection(2, secLen * 2, secLen * 3, 16_000L, 24_000L, 0.9f, 0.9f, SongZoneType.DROP),
            ),
        )
        val scheduler = DynamicSectionScheduler(map)
        var frame = (secLen * 3) - (beatFrames * 6)
        repeat(150) {
            val cmd = scheduler.evaluate(
                currentFrame = frame,
                chunkFrames = 512,
                ridePhase = TrailRidePhase.IDLE,
                isCrossfadeActive = false,
                allowLooping = false,
            )
            assertNull("Normal (non-looping) mode must let final section end naturally", cmd)
            frame = (frame + 512).coerceAtMost((secLen * 3) - 1)
        }
    }
}
