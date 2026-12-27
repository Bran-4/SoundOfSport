package com.example.soundofsport.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.example.soundofsport.engine.model.SongStructureMap
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

data class DecodedStemSet(
    val sampleRate: Int,
    val totalFrames: Int,
    val files: Map<StemType, File>,
    val cacheDir: File,
    val fromCache: Boolean,
)

data class DecodedAudioFileInfo(
    val sampleRate: Int,
    val frameCount: Int,
)

/**
 * Decodes 4 audio stems (from either res/raw or imported files in filesDir) into cached
 * 16-bit Stereo PCM files in cacheDir (keeping the 3 most recently used tracks via LRU),
 * alongside a ~2 KB cached structure.txt containing the analyzed BPM & Calm/Flow/Drop sections.
 */
internal object StemPcmDecoder {

    private const val CACHE_DIR_NAME = "stems_pcm_v1"
    private const val META_FILE_NAME = "meta.txt"
    private const val STRUCTURE_FILE_NAME = "structure.txt"
    private const val MAX_CACHED_TRACKS = 3

    fun deleteTrackCache(context: Context, trackId: String) {
        val dir = File(File(context.cacheDir, CACHE_DIR_NAME), trackId)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    /**
     * Keeps up to [MAX_CACHED_TRACKS] (3) most recently used tracks in cacheDir and prunes
     * older ones automatically.
     */
    fun pruneLruCaches(context: Context, activeTrackId: String) {
        val root = File(context.cacheDir, CACHE_DIR_NAME)
        val dirs = root.listFiles()?.filter { it.isDirectory } ?: return
        if (dirs.size <= MAX_CACHED_TRACKS) return

        val ordered = dirs.sortedByDescending { dir ->
            if (dir.name == activeTrackId) {
                Long.MAX_VALUE
            } else {
                val meta = File(dir, META_FILE_NAME)
                if (meta.exists()) meta.lastModified() else dir.lastModified()
            }
        }
        ordered.drop(MAX_CACHED_TRACKS).forEach { staleDir ->
            staleDir.deleteRecursively()
        }
    }

    fun readCachedStructure(cacheDir: File, totalFrames: Int, sampleRate: Int): SongStructureMap? {
        val file = File(cacheDir, STRUCTURE_FILE_NAME)
        if (!file.exists()) return null
        val parsed = runCatching { SongStructureMap.deserialize(file.readText()) }.getOrNull()
            ?: return null
        return if ((parsed.totalFrames == totalFrames) && (parsed.sampleRate == sampleRate)) {
            parsed
        } else {
            null
        }
    }

    fun writeCachedStructure(cacheDir: File, map: SongStructureMap) {
        runCatching {
            File(cacheDir, STRUCTURE_FILE_NAME).writeText(map.serialize())
        }
    }

    fun prepareCachedPcm(
        context: Context,
        track: LibraryTrack,
        onProgress: (String) -> Unit,
    ): DecodedStemSet {
        val cacheDir = File(File(context.cacheDir, CACHE_DIR_NAME), track.id).apply { mkdirs() }
        val signature = buildSignature(context, track.source)

        readValidCache(cacheDir, signature)?.let { cached ->
            // Touch LRU timestamp so this track stays among the 3 most recently used
            File(cacheDir, META_FILE_NAME).setLastModified(System.currentTimeMillis())
            pruneLruCaches(context, activeTrackId = track.id)
            return cached
        }

        // Clear stale structure.txt when source changed
        File(cacheDir, STRUCTURE_FILE_NAME).delete()
        onProgress("Dekódujem 4 stopy paralelne…")

        val decodedFiles = ConcurrentHashMap<StemType, File>()
        val decodedInfos = ConcurrentHashMap<StemType, DecodedAudioFileInfo>()
        val doneCounter = AtomicInteger(0)
        val executor = Executors.newFixedThreadPool(StemType.entries.size)

        try {
            val futures = StemType.entries.map { stem ->
                executor.submit {
                    val targetFile = File(cacheDir, "${stem.rawName}.pcm")
                    val tempFile = File(cacheDir, "${stem.rawName}.pcm.tmp")

                    val info = when (val src = track.source) {
                        is TrackSource.BuiltInRaw -> {
                            val resId = src.stemResIds.getValue(stem)
                            decodeToStereoPcm(tempFile) { extractor ->
                                context.resources.openRawResourceFd(resId).use { afd ->
                                    extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                                }
                            }
                        }

                        is TrackSource.ImportedFiles -> {
                            val file = src.stemFiles.getValue(stem)
                            decodeToStereoPcm(tempFile) { extractor ->
                                extractor.setDataSource(file.absolutePath)
                            }
                        }
                    }

                    if (targetFile.exists()) targetFile.delete()
                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }

                    decodedFiles[stem] = targetFile
                    decodedInfos[stem] = info
                    val done = doneCounter.incrementAndGet()
                    onProgress("Dekódované stopy: $done/4…")
                }
            }
            for (f in futures) {
                f.get()
            }
        } finally {
            executor.shutdownNow()
        }

        val sampleRate = decodedInfos[StemType.DRUMS]?.sampleRate ?: 44_100
        var minFrames = Int.MAX_VALUE
        for (stem in StemType.entries) {
            minFrames = min(minFrames, decodedInfos.getValue(stem).frameCount)
        }

        val totalFrames = if (minFrames == Int.MAX_VALUE) 0 else minFrames
        writeMeta(cacheDir, signature, sampleRate, totalFrames)
        pruneLruCaches(context, activeTrackId = track.id)

        return DecodedStemSet(
            sampleRate = sampleRate,
            totalFrames = totalFrames,
            files = decodedFiles,
            cacheDir = cacheDir,
            fromCache = false,
        )
    }

    fun decodeFileToStereoPcm(
        sourceFile: File,
        outputFile: File,
    ): DecodedAudioFileInfo = decodeToStereoPcm(outputFile) { extractor ->
        extractor.setDataSource(sourceFile.absolutePath)
    }

    private fun buildSignature(context: Context, source: TrackSource): String = when (source) {
        is TrackSource.BuiltInRaw -> StemType.entries.joinToString("|") { stem ->
            val resId = source.stemResIds.getValue(stem)
            val length = context.resources.openRawResourceFd(resId).use { it.length }
            "raw:${stem.rawName}:$length"
        }

        is TrackSource.ImportedFiles -> StemType.entries.joinToString("|") { stem ->
            val file = source.stemFiles.getValue(stem)
            "file:${stem.rawName}:${file.length()}:${file.lastModified()}"
        }
    }

    private fun readValidCache(cacheDir: File, expectedSignature: String): DecodedStemSet? {
        val metaFile = File(cacheDir, META_FILE_NAME)
        if (!metaFile.exists()) return null

        val lines = metaFile.readLines()
        if (lines.size < 3) return null
        if (lines[0] != expectedSignature) return null

        val sampleRate = lines[1].toIntOrNull() ?: return null
        val totalFrames = lines[2].toIntOrNull() ?: return null
        if ((sampleRate <= 0) || (totalFrames <= 0)) return null

        val files = mutableMapOf<StemType, File>()
        val minRequiredBytes = totalFrames.toLong() * 4L
        for (stem in StemType.entries) {
            val file = File(cacheDir, "${stem.rawName}.pcm")
            if (!file.exists() || (file.length() < minRequiredBytes)) {
                return null
            }
            files[stem] = file
        }
        return DecodedStemSet(
            sampleRate = sampleRate,
            totalFrames = totalFrames,
            files = files,
            cacheDir = cacheDir,
            fromCache = true,
        )
    }

    private fun writeMeta(cacheDir: File, signature: String, sampleRate: Int, totalFrames: Int) {
        val metaFile = File(cacheDir, META_FILE_NAME)
        metaFile.writeText("$signature\n$sampleRate\n$totalFrames\n")
        metaFile.setLastModified(System.currentTimeMillis())
    }

    private fun decodeToStereoPcm(
        outputFile: File,
        configureExtractor: (MediaExtractor) -> Unit,
    ): DecodedAudioFileInfo {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            configureExtractor(extractor)

            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = format
                    break
                }
            }
            require((audioTrackIndex >= 0) && (trackFormat != null)) {
                "Súbor neobsahuje podporovanú audio stopu."
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)!!
            var outputSampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var outputChannels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(trackFormat, null, null, 0)
                start()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var totalStereoBytes = 0L

            BufferedOutputStream(FileOutputStream(outputFile), 131_072).use { out ->
                var scratch = ByteArray(32_768)

                while (!outputDone) {
                    var madeProgress = false

                    while (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(0L)
                        if (inIdx < 0) break
                        madeProgress = true
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inIdx,
                                0,
                                sampleSize,
                                extractor.sampleTime,
                                0,
                            )
                            extractor.advance()
                        }
                    }

                    while (!outputDone) {
                        val timeoutUs = if (madeProgress) 0L else 1_000L
                        val outIdx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                        when {
                            outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break

                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                madeProgress = true
                                val newFormat = codec.outputFormat
                                if (newFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    outputSampleRate = newFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                }
                                if (newFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    outputChannels = newFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                }
                            }

                            outIdx >= 0 -> {
                                madeProgress = true
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if ((outBuf != null) && (bufferInfo.size > 0)) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    val written = writeAsStereo16Bit(
                                        buffer = outBuf,
                                        byteCount = bufferInfo.size,
                                        channelCount = outputChannels,
                                        out = out,
                                        scratch = scratch,
                                        onGrowScratch = { scratch = it },
                                    )
                                    totalStereoBytes += written
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }

                            else -> break
                        }
                    }
                }
            }

            return DecodedAudioFileInfo(
                sampleRate = outputSampleRate,
                frameCount = (totalStereoBytes / 4L).toInt(),
            )
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            extractor.release()
        }
    }

    private fun writeAsStereo16Bit(
        buffer: ByteBuffer,
        byteCount: Int,
        channelCount: Int,
        out: BufferedOutputStream,
        scratch: ByteArray,
        onGrowScratch: (ByteArray) -> Unit,
    ): Int {
        if (channelCount == 2) {
            var buf = scratch
            if (buf.size < byteCount) {
                buf = ByteArray(byteCount)
                onGrowScratch(buf)
            }
            buffer.get(buf, 0, byteCount)
            out.write(buf, 0, byteCount)
            return byteCount
        }

        val srcOrder = buffer.order(ByteOrder.LITTLE_ENDIAN)
        val sampleCount = byteCount / 2
        val frames = sampleCount / channelCount.coerceAtLeast(1)
        val stereoBytes = frames * 4
        var buf = scratch
        if (buf.size < stereoBytes) {
            buf = ByteArray(stereoBytes)
            onGrowScratch(buf)
        }

        var writePos = 0
        repeat(frames) {
            val left: Short
            val right: Short
            if (channelCount == 1) {
                val sample = srcOrder.short
                left = sample
                right = sample
            } else {
                left = srcOrder.short
                right = srcOrder.short
                repeat(channelCount - 2) {
                    srcOrder.short
                }
            }
            buf[writePos++] = (left.toInt() and 0xFF).toByte()
            buf[writePos++] = ((left.toInt() shr 8) and 0xFF).toByte()
            buf[writePos++] = (right.toInt() and 0xFF).toByte()
            buf[writePos++] = ((right.toInt() shr 8) and 0xFF).toByte()
        }
        out.write(buf, 0, stereoBytes)
        return stereoBytes
    }
}
