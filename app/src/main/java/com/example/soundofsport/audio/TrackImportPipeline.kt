package com.example.soundofsport.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * End-to-end offline converter taking any MP3 / audio URI picked from the phone,
 * splitting it into 4 synchronized stems via [StemSeparator], and persisting compact
 * AAC (.m4a) stems in parallel into private app storage (filesDir/tracks/<id>/).
 */
class TrackImportPipeline(
    private val context: Context,
    private val library: TrackLibrary,
    private val separator: StemSeparator = DspFourBandStemSeparator(),
) {
    fun importFromUri(
        uri: Uri,
        onProgress: (Float, String) -> Unit,
    ): LibraryTrack {
        val title = resolveDisplayName(uri)
        val trackId = "user_${UUID.randomUUID().toString().take(8)}"
        val workDir = File(context.cacheDir, "import_work_$trackId").apply { mkdirs() }
        val finalDir = library.getTrackDir(trackId)

        try {
            onProgress(0.04f, "Načítavam „$title“…")
            val localSource = File(workDir, "source.audio")
            context.contentResolver.openInputStream(uri)?.use { input ->
                localSource.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 65_536)
                }
            } ?: error("Nepodarilo sa otvoriť vybraný audio súbor.")
            require(localSource.length() > 1024L) {
                "Vybraný audio súbor je prázdny alebo poškodený."
            }

            onProgress(0.10f, "Dekódujem „$title“…")
            val inputPcm = File(workDir, "input.pcm")
            val decoded = StemPcmDecoder.decodeFileToStereoPcm(localSource, inputPcm)
            localSource.delete()
            require(decoded.frameCount > (decoded.sampleRate * 2)) {
                "Audio súbor je príliš krátky alebo poškodený."
            }

            onProgress(0.22f, "Rozdeľujem „$title“ na 4 stopy…")
            val stemPcmFiles = StemType.entries.associateWith { stem ->
                File(workDir, "${stem.rawName}.pcm")
            }
            separator.separate(
                inputPcmFile = inputPcm,
                totalFrames = decoded.frameCount,
                sampleRate = decoded.sampleRate,
                outputPcmFiles = stemPcmFiles,
            ) { frac, msg ->
                onProgress(0.22f + (frac * 0.43f), msg)
            }

            // Free source PCM immediately before encoding the 4 stems
            inputPcm.delete()

            finalDir.mkdirs()
            onProgress(0.68f, "Ukladám 4 stopy paralelne (.m4a)…")

            // Encode all 4 stems concurrently (much faster on multi-core phones!)
            val completed = AtomicInteger(0)
            val executor = Executors.newFixedThreadPool(StemType.entries.size)
            try {
                val futures = StemType.entries.map { stem ->
                    executor.submit {
                        val pcmFile = stemPcmFiles.getValue(stem)
                        val outM4a = File(finalDir, "${stem.rawName}.m4a")
                        PcmToM4aEncoder.encode(
                            pcmFile = pcmFile,
                            sampleRate = decoded.sampleRate,
                            outputM4aFile = outM4a,
                        )
                        pcmFile.delete()
                        val doneCount = completed.incrementAndGet()
                        val pct = 0.68f + ((doneCount.toFloat() / StemType.entries.size.toFloat()) * 0.30f)
                        onProgress(pct, "Uložené stopy: $doneCount/4 (.m4a)…")
                    }
                }
                for (f in futures) {
                    f.get()
                }
            } finally {
                executor.shutdownNow()
            }

            library.writeTrackMetadata(
                trackDir = finalDir,
                title = title,
                separatorTag = separator.tag,
            )
            onProgress(1.0f, "Hotovo!")

            return library.listTracks().first { it.id == trackId }
        } catch (e: Exception) {
            if (finalDir.exists()) finalDir.deleteRecursively()
            throw e
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        var rawName: String? = null
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0) {
                        rawName = cursor.getString(col)
                    }
                }
            }

        val fallback = uri.lastPathSegment?.substringAfterLast('/') ?: "Moja skladba"
        val cleaned = (rawName ?: fallback)
            .substringBeforeLast('.')
            .replace('_', ' ')
            .trim()
        return cleaned.ifEmpty { "Moja skladba" }
    }
}
