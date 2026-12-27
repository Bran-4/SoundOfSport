package com.example.soundofsport.engine.model

/**
 * Musical energy classification of a structural section inside a song.
 */
enum class SongZoneType(val label: String) {
    CALM("Pomalá / Pokoj"),
    FLOW("Jazda / Flow"),
    DROP("Energia / Drop"),
}

/**
 * Playback structure mode selectable by the rider.
 */
enum class PlaybackStructureMode(val label: String) {
    LINEAR("Lineárny"),
    DYNAMIC_REMIX("Dynamic Remix"),
}

/**
 * Single bar-aligned musical section detected at real structural energy boundaries.
 */
data class SongSection(
    val index: Int,
    val startFrame: Int,
    val endFrame: Int,
    val startMs: Long,
    val endMs: Long,
    val energyScore: Float,
    val drumBassEnergy: Float,
    val zone: SongZoneType,
) {
    val frameLength: Int
        get() = (endFrame - startFrame).coerceAtLeast(1)
}

/**
 * Analyzed beat/bar grid and structural zone map of a track (pure Kotlin, iOS-portable).
 */
data class SongStructureMap(
    val bpm: Float,
    val beatIntervalFrames: Int,
    val firstBeatFrame: Int,
    val firstBarFrame: Int = firstBeatFrame,
    val totalFrames: Int,
    val sampleRate: Int,
    val sections: List<SongSection>,
) {
    val barIntervalFrames: Int
        get() = (beatIntervalFrames * 4).coerceAtLeast(1)

    fun sectionAt(frame: Int): SongSection? {
        if (sections.isEmpty()) return null
        val clamped = frame.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
        return sections.firstOrNull { (clamped >= it.startFrame) && (clamped < it.endFrame) }
            ?: sections.last()
    }

    fun sectionsOf(zone: SongZoneType): List<SongSection> =
        sections.filter { it.zone == zone }

    fun nextBarFrameAfter(frame: Int): Int {
        val barLen = barIntervalFrames
        if (frame <= firstBarFrame) return firstBarFrame
        val barsPassed = ((frame - firstBarFrame) / barLen) + 1
        return (firstBarFrame + (barsPassed * barLen))
            .coerceAtMost((totalFrames - 1).coerceAtLeast(0))
    }

    fun serialize(): String = buildString {
        appendLine("v2|$bpm|$beatIntervalFrames|$firstBeatFrame|$firstBarFrame|$totalFrames|$sampleRate")
        for (s in sections) {
            appendLine(
                "${s.index}|${s.startFrame}|${s.endFrame}|${s.startMs}|${s.endMs}|" +
                    "${s.energyScore}|${s.drumBassEnergy}|${s.zone.name}",
            )
        }
    }

    companion object {
        fun deserialize(text: String): SongStructureMap? {
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            if (lines.size < 2) return null

            val header = lines[0].split('|')
            if ((header.size != 7) || (header[0] != "v2")) return null

            val bpm = header[1].toFloatOrNull() ?: return null
            val beatInterval = header[2].toIntOrNull() ?: return null
            val firstBeat = header[3].toIntOrNull() ?: return null
            val firstBar = header[4].toIntOrNull() ?: return null
            val totalFrames = header[5].toIntOrNull() ?: return null
            val sampleRate = header[6].toIntOrNull() ?: return null
            if ((beatInterval <= 0) || (totalFrames <= 0) || (sampleRate <= 0)) return null

            val sections = mutableListOf<SongSection>()
            for (i in 1 until lines.size) {
                val parts = lines[i].split('|')
                if (parts.size != 8) return null
                val zone = runCatching { SongZoneType.valueOf(parts[7]) }.getOrNull() ?: return null
                sections += SongSection(
                    index = parts[0].toIntOrNull() ?: return null,
                    startFrame = parts[1].toIntOrNull() ?: return null,
                    endFrame = parts[2].toIntOrNull() ?: return null,
                    startMs = parts[3].toLongOrNull() ?: return null,
                    endMs = parts[4].toLongOrNull() ?: return null,
                    energyScore = parts[5].toFloatOrNull() ?: return null,
                    drumBassEnergy = parts[6].toFloatOrNull() ?: return null,
                    zone = zone,
                )
            }

            return SongStructureMap(
                bpm = bpm,
                beatIntervalFrames = beatInterval,
                firstBeatFrame = firstBeat,
                firstBarFrame = firstBar,
                totalFrames = totalFrames,
                sampleRate = sampleRate,
                sections = sections,
            )
        }
    }
}
