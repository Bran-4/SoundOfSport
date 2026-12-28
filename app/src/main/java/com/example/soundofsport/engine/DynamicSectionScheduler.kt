package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.SongSection
import com.example.soundofsport.engine.model.SongStructureMap
import com.example.soundofsport.engine.model.SongZoneType
import com.example.soundofsport.engine.model.TrailRidePhase

/**
 * DJ transition command emitted by DynamicSectionScheduler when it is time to blend
 * smoothly into another section of the song.
 */
data class SectionJumpCommand(
    val targetSection: SongSection,
    val crossfadeFrames: Int,
    val isLandingDropSnap: Boolean,
)

/**
 * Pure Kotlin Pro DJ Dynamic Section Scheduler (v2):
 * - Bar-quantized 4-beat (~1.8s) Stem-Staggered DJ crossfades locked Beat-1-to-Beat-1!
 * - Zone debounce (~1.4s): brief taps on brake or small trail bumps are handled purely by
 *   smooth DSP without triggering premature jumps in the song.
 * - Calm musical hysteresis (6 bars normal / 8 bars after a Drop) so sections breathe naturally.
 * - Never jumps mid-AIRTIME; snaps immediately on LANDING_DROP with a crisp 180 ms Drop-Wash!
 * - Smart section rotation prevents looping the same section repeatedly.
 */
class DynamicSectionScheduler(
    private val map: SongStructureMap,
) {
    private val lastUsedIndexByZone = mutableMapOf<SongZoneType, Int>()
    private var framesSinceLastJump = Int.MAX_VALUE / 2
    private var previousPhase = TrailRidePhase.IDLE

    private var desiredZoneCandidate: SongZoneType? = null
    private var desiredZoneHoldFrames = 0

    private var pendingTargetSection: SongSection? = null
    private var pendingTriggerFrame = -1
    private var pendingCrossfadeFrames = 0

    // Musical timings derived from the track's own BPM / bar grid
    private val djCrossfadeFrames = map.barIntervalFrames.coerceIn(
        (map.sampleRate * 1.2f).toInt(),
        (map.sampleRate * 2.4f).toInt(),
    )
    private val dropWashCrossfadeFrames = (map.sampleRate * 0.18f).toInt().coerceAtLeast(1024)
    private val zoneDebounceFrames = (map.sampleRate * 1.4f).toInt()
    private val minStayNormalFrames = map.barIntervalFrames * 5 // ~9-10s minimum stay
    private val minStayDropFrames = map.barIntervalFrames * 7   // ~13-14s minimum stay in a Drop

    fun reset() {
        lastUsedIndexByZone.clear()
        framesSinceLastJump = Int.MAX_VALUE / 2
        previousPhase = TrailRidePhase.IDLE
        desiredZoneCandidate = null
        desiredZoneHoldFrames = 0
        clearPending()
    }

    fun evaluate(
        currentFrame: Int,
        chunkFrames: Int,
        ridePhase: TrailRidePhase,
        isCrossfadeActive: Boolean,
        allowLooping: Boolean = true,
    ): SectionJumpCommand? {
        if (map.sections.size < 2) return null

        framesSinceLastJump = (framesSinceLastJump + chunkFrames).coerceAtMost(Int.MAX_VALUE / 2)
        val currentSection = map.sectionAt(currentFrame) ?: return null

        val justLanded = (ridePhase == TrailRidePhase.LANDING_DROP) &&
            (previousPhase != TrailRidePhase.LANDING_DROP)
        previousPhase = ridePhase

        if (isCrossfadeActive) return null

        // In Normal (non-looping) mode, let the final section finish naturally instead of jumping back
        if (!allowLooping && (currentSection.index == map.sections.lastIndex)) {
            clearPending()
            return null
        }

        // 1. Highest priority: crisp Landing Drop snap into a fresh DROP section!
        if (justLanded) {
            clearPending()
            desiredZoneCandidate = SongZoneType.DROP
            desiredZoneHoldFrames = zoneDebounceFrames
            if (currentSection.zone != SongZoneType.DROP) {
                pickNextSection(SongZoneType.DROP, excludeIndex = currentSection.index)?.let { dropTarget ->
                    return commitJump(
                        target = dropTarget,
                        crossfadeFrames = dropWashCrossfadeFrames,
                        isLandingDropSnap = true,
                    )
                }
            }
            return null
        }

        // 2. Never jump mid-air: let weightless floating vocals & hall reverb breathe
        if (ridePhase == TrailRidePhase.AIRTIME) {
            clearPending()
            return null
        }

        val desiredZone = desiredZoneFor(ridePhase)
        if (desiredZone == desiredZoneCandidate) {
            desiredZoneHoldFrames = (desiredZoneHoldFrames + chunkFrames).coerceAtMost(Int.MAX_VALUE / 2)
        } else {
            desiredZoneCandidate = desiredZone
            desiredZoneHoldFrames = chunkFrames
        }

        // 3. Fire a scheduled bar-aligned DJ crossfade right on Beat 1 of the bar!
        val scheduled = pendingTargetSection
        if ((scheduled != null) && (pendingTriggerFrame >= 0)) {
            if (scheduled.zone != desiredZone) {
                clearPending()
            } else if (currentFrame >= pendingTriggerFrame) {
                val xf = pendingCrossfadeFrames
                clearPending()
                return commitJump(target = scheduled, crossfadeFrames = xf, isLandingDropSnap = false)
            } else {
                return null
            }
        }

        // 4. Seamless end-of-section transition: start 1-bar DJ mix 1 bar BEFORE the section ends
        //    only if the next sequential section does NOT already fit desiredZone.
        val framesRemainingInSection = currentSection.endFrame - currentFrame
        if (framesRemainingInSection <= (djCrossfadeFrames + (chunkFrames * 2))) {
            val nextSequential = map.sections.getOrNull(currentSection.index + 1)
            if ((nextSequential != null) && (nextSequential.zone == desiredZone)) {
                lastUsedIndexByZone[desiredZone] = nextSequential.index
                return null
            }
            // Only redirect if we're actually near the end of a non-matching transition
            if (framesRemainingInSection <= (djCrossfadeFrames + chunkFrames)) {
                pickNextSection(desiredZone, excludeIndex = currentSection.index)?.let { nextTarget ->
                    return commitJump(
                        target = nextTarget,
                        crossfadeFrames = djCrossfadeFrames,
                        isLandingDropSnap = false,
                    )
                }
            }
        }

        // 5. Mid-section zone change: require sustained desire (1.4s debounce) + calm hysteresis,
        //    then schedule a smooth 4-beat bar-aligned DJ mix on Beat 1 of the next bar!
        if ((currentSection.zone != desiredZone) && (desiredZoneHoldFrames >= zoneDebounceFrames)) {
            val minStay = if (currentSection.zone == SongZoneType.DROP) {
                minStayDropFrames
            } else {
                minStayNormalFrames
            }
            if (framesSinceLastJump >= minStay) {
                val target = pickNextSection(desiredZone, excludeIndex = currentSection.index)
                if (target != null) {
                    val nextBar = map.nextBarFrameAfter(currentFrame)
                    if ((nextBar - currentFrame) <= (chunkFrames * 2)) {
                        return commitJump(
                            target = target,
                            crossfadeFrames = djCrossfadeFrames,
                            isLandingDropSnap = false,
                        )
                    }
                    pendingTargetSection = target
                    pendingTriggerFrame = nextBar
                    pendingCrossfadeFrames = djCrossfadeFrames
                }
            }
        }

        return null
    }

    private fun desiredZoneFor(phase: TrailRidePhase): SongZoneType = when (phase) {
        TrailRidePhase.IDLE -> SongZoneType.CALM
        TrailRidePhase.FULL_GAS, TrailRidePhase.LANDING_DROP -> SongZoneType.DROP
        TrailRidePhase.FLOW,
        TrailRidePhase.BERM,
        TrailRidePhase.TECH_BRAKING,
        TrailRidePhase.TAKEOFF_LIP,
        TrailRidePhase.AIRTIME,
        -> SongZoneType.FLOW
    }

    private fun pickNextSection(zone: SongZoneType, excludeIndex: Int): SongSection? {
        val candidates = map.sectionsOf(zone)
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        val lastIdx = lastUsedIndexByZone[zone]
        val pool = candidates.filter { it.index != excludeIndex }.ifEmpty { candidates }
        if (lastIdx == null) return pool.first()
        return pool.firstOrNull { it.index > lastIdx } ?: pool.first()
    }

    private fun commitJump(
        target: SongSection,
        crossfadeFrames: Int,
        isLandingDropSnap: Boolean,
    ): SectionJumpCommand {
        lastUsedIndexByZone[target.zone] = target.index
        framesSinceLastJump = 0
        return SectionJumpCommand(
            targetSection = target,
            crossfadeFrames = crossfadeFrames,
            isLandingDropSnap = isLandingDropSnap,
        )
    }

    private fun clearPending() {
        pendingTargetSection = null
        pendingTriggerFrame = -1
        pendingCrossfadeFrames = 0
    }
}
