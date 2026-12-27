package com.example.soundofsport.engine

import com.example.soundofsport.engine.model.SongSection
import com.example.soundofsport.engine.model.SongStructureMap
import com.example.soundofsport.engine.model.SongZoneType
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin local Music Information Retrieval (MIR) analyzer (v2 - Pro DJ Structural Analysis).
 * 1. Computes ~86 Hz energy & onset-flux envelopes across drums, bass, vocals, and other.
 * 2. Estimates sub-0.1 BPM tempo via onset autocorrelation + 3-point parabolic interpolation.
 * 3. Aligns both beat phase (firstBeatFrame) and 4/4 downbeat bar phase (firstBarFrame).
 * 4. Finds REAL structural song boundaries (intro/verse/chorus/drop/breakdown) via a
 *    multi-bar novelty curve weighted toward vocal pauses, snaps each section start onto the
 *    exact nearest drum kick transient, and classifies sections into CALM / FLOW / DROP.
 */
object SongStructureAnalyzer {

    private const val HOP_FRAMES = 512
    private const val SAMPLE_STRIDE = 4
    private const val MIN_BPM = 85.0
    private const val MAX_BPM = 175.0
    private const val PREFERRED_BPM_CENTER = 126.0
    private const val PREFERRED_BPM_SIGMA = 34.0

    fun interface MonoFrameSampler {
        fun sampleMono(frameIndex: Int): Float
    }

    fun analyze(
        totalFrames: Int,
        sampleRate: Int,
        drumsSampler: MonoFrameSampler,
        bassSampler: MonoFrameSampler,
        vocalsSampler: MonoFrameSampler,
        otherSampler: MonoFrameSampler,
    ): SongStructureMap {
        val hopCount = totalFrames / HOP_FRAMES
        if (hopCount < 12) {
            return fallbackSingleSection(totalFrames, sampleRate)
        }

        val drumRms = FloatArray(hopCount)
        val bassRms = FloatArray(hopCount)
        val vocalsRms = FloatArray(hopCount)
        val totalRms = FloatArray(hopCount)
        val onsetFlux = FloatArray(hopCount)

        var prevDrum = 0f
        var prevTotal = 0f

        for (h in 0 until hopCount) {
            val baseFrame = h * HOP_FRAMES
            var dSq = 0.0
            var bSq = 0.0
            var vSq = 0.0
            var tSq = 0.0
            var count = 0

            var offset = 0
            while (offset < HOP_FRAMES) {
                val f = baseFrame + offset
                val d = drumsSampler.sampleMono(f)
                val b = bassSampler.sampleMono(f)
                val v = vocalsSampler.sampleMono(f)
                val o = otherSampler.sampleMono(f)
                val mix = d + b + v + o

                dSq += (d * d).toDouble()
                bSq += (b * b).toDouble()
                vSq += (v * v).toDouble()
                tSq += (mix * mix).toDouble()
                count++
                offset += SAMPLE_STRIDE
            }

            val invN = 1.0 / max(1, count)
            val dVal = sqrt(dSq * invN).toFloat()
            val bVal = sqrt(bSq * invN).toFloat()
            val vVal = sqrt(vSq * invN).toFloat()
            val tVal = sqrt(tSq * invN).toFloat()

            drumRms[h] = dVal
            bassRms[h] = bVal
            vocalsRms[h] = vVal
            totalRms[h] = tVal

            val dFlux = max(0f, dVal - prevDrum)
            val tFlux = max(0f, tVal - prevTotal)
            onsetFlux[h] = dFlux + (0.40f * tFlux)

            prevDrum = dVal
            prevTotal = tVal
        }

        // Mean-centered onset flux for autocorrelation
        var meanFlux = 0.0
        for (v in onsetFlux) meanFlux += v
        meanFlux /= hopCount
        val centeredFlux = FloatArray(hopCount) { (onsetFlux[it] - meanFlux).toFloat() }

        val hopsPerSec = sampleRate.toDouble() / HOP_FRAMES.toDouble()
        val minLag = ((60.0 / MAX_BPM) * hopsPerSec).roundToInt().coerceAtLeast(4)
        val maxLag = ((60.0 / MIN_BPM) * hopsPerSec).roundToInt()
            .coerceAtMost((hopCount / 3).coerceAtLeast(minLag))

        val scores = DoubleArray((maxLag - minLag) + 1)
        var bestIdx = 0
        var bestScore = Double.NEGATIVE_INFINITY

        for (lag in minLag..maxLag) {
            var corr = 0.0
            val limit = hopCount - lag
            var i = 0
            while (i < limit) {
                corr += (centeredFlux[i] * centeredFlux[i + lag]).toDouble()
                i++
            }
            corr /= max(1, limit)

            val candidateBpm = (60.0 * hopsPerSec) / lag.toDouble()
            val dist = (candidateBpm - PREFERRED_BPM_CENTER) / PREFERRED_BPM_SIGMA
            val prior = 0.72 + (0.28 * exp(-0.5 * dist * dist))
            val score = corr * prior
            val idx = lag - minLag
            scores[idx] = score
            if (score > bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }

        // 3-point parabolic interpolation for sub-0.1 BPM precision (eliminates beat drift over 3+ min!)
        val bestLagInt = minLag + bestIdx
        val refinedLag = if ((bestIdx > 0) && (bestIdx < scores.lastIndex)) {
            val y0 = scores[bestIdx - 1]
            val y1 = scores[bestIdx]
            val y2 = scores[bestIdx + 1]
            val denom = y0 - (2.0 * y1) + y2
            val delta = if (abs(denom) > 1e-9) {
                (0.5 * (y0 - y2) / denom).coerceIn(-0.5, 0.5)
            } else {
                0.0
            }
            bestLagInt.toDouble() + delta
        } else {
            bestLagInt.toDouble()
        }

        val estimatedBpm = ((60.0 * hopsPerSec) / refinedLag).toFloat()
        val beatIntervalFrames = ((60.0 / estimatedBpm.toDouble()) * sampleRate.toDouble())
            .roundToInt()
            .coerceAtLeast(HOP_FRAMES * 4)

        // Phase alignment using floating-point beat interval so beat grid stays tight across full song
        var bestPhaseHop = 0
        var bestPhaseSum = Double.NEGATIVE_INFINITY
        for (phase in 0 until bestLagInt) {
            var sum = 0.0
            var k = 0
            while (true) {
                val pos = phase + (k * refinedLag).roundToInt()
                if (pos >= hopCount) break
                sum += onsetFlux[pos].toDouble()
                k++
            }
            if (sum > bestPhaseSum) {
                bestPhaseSum = sum
                bestPhaseHop = phase
            }
        }
        val firstBeatFrame = (bestPhaseHop * HOP_FRAMES).coerceIn(0, totalFrames - 1)

        // Find strongest 4/4 downbeat offset (0..3) for bar alignment
        var bestDownbeatOffset = 0
        var bestDownbeatScore = Double.NEGATIVE_INFINITY
        for (beatOffset in 0 until 4) {
            var sum = 0.0
            var bar = 0
            while (true) {
                val beatIdx = (bar * 4) + beatOffset
                val pos = bestPhaseHop + (beatIdx * refinedLag).roundToInt()
                if (pos >= hopCount) break
                sum += onsetFlux[pos].toDouble() + (0.5 * drumRms[pos].toDouble())
                bar++
            }
            if (sum > bestDownbeatScore) {
                bestDownbeatScore = sum
                bestDownbeatOffset = beatOffset
            }
        }
        val firstBarFrame = (firstBeatFrame + (bestDownbeatOffset * beatIntervalFrames))
            .coerceIn(0, totalFrames - 1)

        val sections = buildStructuralSections(
            totalFrames = totalFrames,
            sampleRate = sampleRate,
            firstBarFrame = firstBarFrame,
            beatIntervalFrames = beatIntervalFrames,
            drumRms = drumRms,
            bassRms = bassRms,
            vocalsRms = vocalsRms,
            totalRms = totalRms,
            onsetFlux = onsetFlux,
        )

        return SongStructureMap(
            bpm = estimatedBpm,
            beatIntervalFrames = beatIntervalFrames,
            firstBeatFrame = firstBeatFrame,
            firstBarFrame = firstBarFrame,
            totalFrames = totalFrames,
            sampleRate = sampleRate,
            sections = sections,
        )
    }

    /**
     * Detects real structural boundaries (8-16 bars each on full songs) using a multi-bar
     * novelty curve weighted toward vocal pauses, and snaps each boundary onto the nearest
     * drum transient so DJ transitions lock tight on Beat 1.
     */
    private fun buildStructuralSections(
        totalFrames: Int,
        sampleRate: Int,
        firstBarFrame: Int,
        beatIntervalFrames: Int,
        drumRms: FloatArray,
        bassRms: FloatArray,
        vocalsRms: FloatArray,
        totalRms: FloatArray,
        onsetFlux: FloatArray,
    ): List<SongSection> {
        val barFrames = beatIntervalFrames * 4
        val totalBars = ((totalFrames - firstBarFrame) / max(1, barFrames)).coerceAtLeast(1)

        if (totalBars < 6) {
            return fallbackSingleSection(totalFrames, sampleRate).sections
        }

        // Measure per-bar total, drum+bass, and vocal RMS
        val barTotal = FloatArray(totalBars)
        val barDb = FloatArray(totalBars)
        val barVocal = FloatArray(totalBars)
        var vocalSumAll = 0.0

        for (b in 0 until totalBars) {
            val fStart = firstBarFrame + (b * barFrames)
            val fEnd = min(totalFrames, fStart + barFrames)
            val m = measureBlock(fStart, fEnd, drumRms, bassRms, vocalsRms, totalRms)
            barTotal[b] = m.total
            barDb[b] = m.drumBass
            barVocal[b] = m.vocals
            vocalSumAll += m.vocals.toDouble()
        }
        val avgVocal = (vocalSumAll / totalBars).toFloat().coerceAtLeast(1e-4f)

        // Choose musical section length bounds: 8..16 bars (~15..30s) on full tracks,
        // or 4..8 bars on short < 45s tracks so unit tests & short clips still get 3+ zones
        val minSectionBars = if (totalBars >= 32) 8 else max(2, totalBars / 5)
        val maxSectionBars = if (totalBars >= 32) 16 else max(minSectionBars + 2, totalBars / 2)
        val compareWindow = min(4, minSectionBars)

        // Structural novelty score at each candidate bar boundary (preferring 4-bar phrase multiples)
        val novelty = FloatArray(totalBars)
        for (b in minSectionBars..(totalBars - minSectionBars)) {
            var beforeT = 0f
            var afterT = 0f
            var beforeDb = 0f
            var afterDb = 0f
            for (k in 0 until compareWindow) {
                beforeT += barTotal[b - 1 - k]
                beforeDb += barDb[b - 1 - k]
                afterT += barTotal[b + k]
                afterDb += barDb[b + k]
            }
            val invW = 1f / compareWindow
            val diffT = abs((afterT - beforeT) * invW)
            val diffDb = abs((afterDb - beforeDb) * invW)

            // Prefer cutting at a 4-bar phrase boundary and where vocals pause/breathe
            val phraseWeight = if ((b % 4) == 0) 1.35f else 0.75f
            val boundaryHop = ((firstBarFrame + (b * barFrames)) / HOP_FRAMES)
                .coerceIn(0, vocalsRms.lastIndex)
            val localVocal = localWindowAverage(vocalsRms, boundaryHop, radius = 8)
            val vocalPauseBonus = if (localVocal < (avgVocal * 0.35f)) 1.35f else 1.0f

            novelty[b] = (diffT + (0.85f * diffDb)) * phraseWeight * vocalPauseBonus
        }

        // Greedy peak picking with minSectionBars spacing
        val boundaryBars = mutableListOf(0)
        val candidateOrder = (minSectionBars..(totalBars - minSectionBars))
            .sortedByDescending { novelty[it] }

        for (b in candidateOrder) {
            if (novelty[b] <= 0f) break
            val tooClose = boundaryBars.any { abs(it - b) < minSectionBars } ||
                ((totalBars - b) < minSectionBars)
            if (!tooClose) {
                boundaryBars += b
            }
        }
        boundaryBars.sort()
        boundaryBars += totalBars

        // Subdivide any overly long flat stretch (> maxSectionBars) cleanly at a 4-bar boundary
        val refinedBars = mutableListOf<Int>()
        for (i in 0 until boundaryBars.lastIndex) {
            var startB = boundaryBars[i]
            val endB = boundaryBars[i + 1]
            refinedBars += startB
            while ((endB - startB) > maxSectionBars) {
                val midTarget = startB + ((endB - startB) / 2)
                val snappedMid = ((midTarget + 2) / 4) * 4
                val splitB = snappedMid.coerceIn(startB + minSectionBars, endB - minSectionBars)
                refinedBars += splitB
                startB = splitB
            }
        }
        refinedBars += totalBars

        // Convert bar indices into frame boundaries snapped to exact nearest kick transient
        val searchRadiusHops = max(2, (sampleRate * 0.08f / HOP_FRAMES).roundToInt())
        val frameBounds = IntArray(refinedBars.size)
        for (i in refinedBars.indices) {
            frameBounds[i] = when (i) {
                0 -> if (firstBarFrame > (sampleRate * 2)) 0 else firstBarFrame
                refinedBars.lastIndex -> totalFrames
                else -> {
                    val nominalFrame = (firstBarFrame + (refinedBars[i] * barFrames))
                        .coerceIn(0, totalFrames - 1)
                    snapToNearestTransient(nominalFrame, onsetFlux, searchRadiusHops, totalFrames)
                }
            }
        }

        data class RawBlock(
            val startFrame: Int,
            val endFrame: Int,
            val rawTotal: Float,
            val rawDrumBass: Float,
        )

        val blocks = mutableListOf<RawBlock>()
        for (i in 0 until frameBounds.lastIndex) {
            val s = frameBounds[i]
            val e = frameBounds[i + 1]
            if (e <= s) continue
            val m = measureBlock(s, e, drumRms, bassRms, vocalsRms, totalRms)
            blocks += RawBlock(s, e, m.total, m.drumBass)
        }

        if (blocks.isEmpty()) {
            return fallbackSingleSection(totalFrames, sampleRate).sections
        }

        val minTotal = blocks.minOf { it.rawTotal }
        val maxTotal = blocks.maxOf { it.rawTotal }
        val totalSpan = max(1e-5f, maxTotal - minTotal)

        val minDb = blocks.minOf { it.rawDrumBass }
        val maxDb = blocks.maxOf { it.rawDrumBass }
        val dbSpan = max(1e-5f, maxDb - minDb)

        val scored = blocks.map { b ->
            val normTotal = ((b.rawTotal - minTotal) / totalSpan).coerceIn(0f, 1f)
            val normDb = ((b.rawDrumBass - minDb) / dbSpan).coerceIn(0f, 1f)
            val composite = (0.55f * normTotal) + (0.45f * normDb)
            Triple(b, composite, normDb)
        }

        val sortedScores = scored.asSequence().map { it.second }.sorted().toList()
        val calmCutoff = sortedScores[(sortedScores.size * 0.28f).toInt().coerceIn(0, sortedScores.lastIndex)]
        val dropCutoff = sortedScores[(sortedScores.size * 0.68f).toInt().coerceIn(0, sortedScores.lastIndex)]

        val classified = scored.mapIndexed { idx, (block, composite, normDb) ->
            val zone = when {
                scored.size < 3 -> SongZoneType.FLOW
                composite <= calmCutoff -> SongZoneType.CALM
                composite >= dropCutoff -> SongZoneType.DROP
                else -> SongZoneType.FLOW
            }
            SongSection(
                index = idx,
                startFrame = block.startFrame,
                endFrame = block.endFrame,
                startMs = (block.startFrame.toLong() * 1000L) / sampleRate.toLong(),
                endMs = (block.endFrame.toLong() * 1000L) / sampleRate.toLong(),
                energyScore = composite,
                drumBassEnergy = normDb,
                zone = zone,
            )
        }.toMutableList()

        if (classified.size >= 3) {
            if (classified.none { it.zone == SongZoneType.CALM }) {
                val lowestIdx = classified.indices.minBy { classified[it].energyScore }
                classified[lowestIdx] = classified[lowestIdx].copy(zone = SongZoneType.CALM)
            }
            if (classified.none { it.zone == SongZoneType.DROP }) {
                val highestIdx = classified.indices.maxBy { classified[it].energyScore }
                classified[highestIdx] = classified[highestIdx].copy(zone = SongZoneType.DROP)
            }
            if (classified.none { it.zone == SongZoneType.FLOW }) {
                val medianIdx = classified.indices.minBy { abs(classified[it].energyScore - 0.5f) }
                classified[medianIdx] = classified[medianIdx].copy(zone = SongZoneType.FLOW)
            }
        }

        return classified
    }

    private fun snapToNearestTransient(
        nominalFrame: Int,
        onsetFlux: FloatArray,
        radiusHops: Int,
        totalFrames: Int,
    ): Int {
        val centerHop = (nominalFrame / HOP_FRAMES).coerceIn(0, onsetFlux.lastIndex)
        val from = (centerHop - radiusHops).coerceAtLeast(0)
        val to = (centerHop + radiusHops).coerceAtMost(onsetFlux.lastIndex)

        var bestHop = centerHop
        var bestVal = onsetFlux[centerHop]
        for (h in from..to) {
            // Slight preference for staying close to the nominal bar grid if flux is flat
            val distPenalty = 1f - (abs(h - centerHop).toFloat() / (radiusHops.toFloat() * 3f))
            val score = onsetFlux[h] * distPenalty
            if (score > bestVal) {
                bestVal = score
                bestHop = h
            }
        }
        return (bestHop * HOP_FRAMES).coerceIn(0, totalFrames - 1)
    }

    private fun localWindowAverage(values: FloatArray, center: Int, radius: Int): Float {
        val from = (center - radius).coerceAtLeast(0)
        val to = (center + radius).coerceAtMost(values.lastIndex)
        var sum = 0f
        var count = 0
        for (i in from..to) {
            sum += values[i]
            count++
        }
        return sum / max(1, count)
    }

    private data class BlockMetrics(
        val total: Float,
        val drumBass: Float,
        val vocals: Float,
    )

    private fun measureBlock(
        startFrame: Int,
        endFrame: Int,
        drumRms: FloatArray,
        bassRms: FloatArray,
        vocalsRms: FloatArray,
        totalRms: FloatArray,
    ): BlockMetrics {
        val hStart = (startFrame / HOP_FRAMES).coerceIn(0, totalRms.lastIndex)
        val hEnd = ((endFrame - 1) / HOP_FRAMES).coerceIn(hStart, totalRms.lastIndex)
        var tSum = 0.0
        var dbSum = 0.0
        var vSum = 0.0
        var count = 0
        for (h in hStart..hEnd) {
            tSum += totalRms[h].toDouble()
            dbSum += (drumRms[h] + bassRms[h]).toDouble()
            vSum += vocalsRms[h].toDouble()
            count++
        }
        val inv = 1.0 / max(1, count)
        return BlockMetrics(
            total = (tSum * inv).toFloat(),
            drumBass = (dbSum * inv).toFloat(),
            vocals = (vSum * inv).toFloat(),
        )
    }

    private fun fallbackSingleSection(totalFrames: Int, sampleRate: Int): SongStructureMap {
        val safeRate = sampleRate.coerceAtLeast(1)
        val beatFrames = ((60.0 / 120.0) * safeRate).roundToInt()
        val endMs = (totalFrames.toLong() * 1000L) / safeRate.toLong()
        return SongStructureMap(
            bpm = 120f,
            beatIntervalFrames = beatFrames,
            firstBeatFrame = 0,
            firstBarFrame = 0,
            totalFrames = totalFrames,
            sampleRate = safeRate,
            sections = listOf(
                SongSection(
                    index = 0,
                    startFrame = 0,
                    endFrame = totalFrames.coerceAtLeast(1),
                    startMs = 0L,
                    endMs = endMs,
                    energyScore = 0.5f,
                    drumBassEnergy = 0.5f,
                    zone = SongZoneType.FLOW,
                ),
            ),
        )
    }
}
