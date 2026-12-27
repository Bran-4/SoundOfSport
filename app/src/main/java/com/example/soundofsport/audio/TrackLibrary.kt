package com.example.soundofsport.audio

import android.annotation.SuppressLint
import android.content.Context
import java.io.File

sealed interface TrackSource {
    data class BuiltInRaw(val stemResIds: Map<StemType, Int>) : TrackSource
    data class ImportedFiles(
        val trackDir: File,
        val stemFiles: Map<StemType, File>,
    ) : TrackSource
}

data class LibraryTrack(
    val id: String,
    val title: String,
    val source: TrackSource,
    val isBuiltIn: Boolean,
    val sizeBytes: Long = 0L,
    val separatorTag: String = "",
    val createdAtMs: Long = 0L,
)

/**
 * Manages the built-in stock track (res/raw) and persistent user-converted 4-stem tracks
 * stored privately in context.filesDir/tracks/<trackId>/.
 */
class TrackLibrary(context: Context) {

    private val appContext = context.applicationContext
    private val tracksRootDir = File(appContext.filesDir, TRACKS_DIR_NAME).apply { mkdirs() }

    @SuppressLint("DiscouragedApi")
    fun listTracks(): List<LibraryTrack> {
        val result = mutableListOf<LibraryTrack>()

        // 1. Always include built-in stock track from res/raw first (not deletable)
        resolveBuiltInStockTrack()?.let { result += it }

        // 2. Discover all valid imported 4-stem tracks in filesDir/tracks/ (newest first)
        val imported = tracksRootDir.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { readImportedTrack(it) }
            ?.sortedByDescending { it.createdAtMs }
            .orEmpty()

        result += imported
        return result
    }

    fun getTrackDir(trackId: String): File = File(tracksRootDir, trackId)

    fun writeTrackMetadata(
        trackDir: File,
        title: String,
        separatorTag: String,
        createdAtMs: Long = System.currentTimeMillis(),
    ) {
        val safeTitle = title.replace("\n", " ").replace("\r", " ").trim().ifEmpty { "Skladba" }
        val safeTag = separatorTag.replace("\n", " ").trim()
        File(trackDir, META_FILE_NAME).writeText("$safeTitle\n$safeTag\n$createdAtMs\n")
    }

    /**
     * Permanently deletes a converted user track (both its 4 stems in filesDir and its PCM cache).
     * Built-in stock track cannot be deleted.
     */
    fun deleteTrack(trackId: String): Boolean {
        if (trackId == STOCK_TRACK_ID) return false
        val dir = File(tracksRootDir, trackId)
        val deletedMain = if (dir.exists()) dir.deleteRecursively() else false
        StemPcmDecoder.deleteTrackCache(appContext, trackId)
        return deletedMain
    }

    @SuppressLint("DiscouragedApi")
    private fun resolveBuiltInStockTrack(): LibraryTrack? {
        val map = mutableMapOf<StemType, Int>()
        for (stem in StemType.entries) {
            val resId = appContext.resources.getIdentifier(
                stem.rawName,
                "raw",
                appContext.packageName,
            )
            if (resId == 0) return null
            map[stem] = resId
        }
        return LibraryTrack(
            id = STOCK_TRACK_ID,
            title = "Stock skladba",
            source = TrackSource.BuiltInRaw(map),
            isBuiltIn = true,
            separatorTag = "Vstavaná (4 stopy)",
        )
    }

    private fun readImportedTrack(dir: File): LibraryTrack? {
        val metaFile = File(dir, META_FILE_NAME)
        if (!metaFile.exists()) return null

        val stemFiles = mutableMapOf<StemType, File>()
        var totalSize = 0L
        for (stem in StemType.entries) {
            val file = File(dir, "${stem.rawName}.m4a")
            if (!file.exists() || (file.length() <= 0L)) return null
            stemFiles[stem] = file
            totalSize += file.length()
        }

        val lines = runCatching { metaFile.readLines() }.getOrNull() ?: return null
        val title = lines.getOrNull(0)?.trim().takeUnless { it.isNullOrEmpty() } ?: dir.name
        val tag = lines.getOrNull(1)?.trim().orEmpty().ifEmpty { "Konvertovaná" }
        val createdAt = lines.getOrNull(2)?.trim()?.toLongOrNull() ?: dir.lastModified()

        return LibraryTrack(
            id = dir.name,
            title = title,
            source = TrackSource.ImportedFiles(trackDir = dir, stemFiles = stemFiles),
            isBuiltIn = false,
            sizeBytes = totalSize,
            separatorTag = tag,
            createdAtMs = createdAt,
        )
    }

    companion object {
        const val STOCK_TRACK_ID = "stock"
        private const val TRACKS_DIR_NAME = "tracks"
        private const val META_FILE_NAME = "meta.txt"
    }
}
