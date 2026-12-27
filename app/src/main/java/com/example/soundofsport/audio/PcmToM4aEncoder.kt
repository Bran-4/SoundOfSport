package com.example.soundofsport.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import kotlin.math.min

/**
 * Encodes a raw 16-bit Stereo PCM file into a compact AAC-LC (.m4a) file using Android's
 * built-in MediaCodec + MediaMuxer.
 * Uses tight non-blocking input/output drain loops (0 us dequeue + 1 ms idle backoff only when
 * stalled) so a 3.5-minute stem encodes in ~1-2 seconds instead of stalling on 10 ms timeouts.
 */
internal object PcmToM4aEncoder {

    private const val IDLE_WAIT_US = 1_000L
    private const val BITRATE_BPS = 128_000

    fun encode(
        pcmFile: File,
        sampleRate: Int,
        outputM4aFile: File,
    ) {
        val tempFile = File(outputM4aFile.parentFile, "${outputM4aFile.name}.tmp")
        if (tempFile.exists()) tempFile.delete()

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE_BPS)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32_768)
        }

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val bufferInfo = MediaCodec.BufferInfo()
            var trackIndex = -1
            var inputDone = false
            var outputDone = false
            var framesFed = 0L

            BufferedInputStream(FileInputStream(pcmFile), 131_072).use { input ->
                val scratch = ByteArray(32_768)

                while (!outputDone) {
                    var madeProgress = false

                    // 1. Feed as many input buffers as the encoder accepts without blocking
                    while (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(0L)
                        if (inIdx < 0) break
                        madeProgress = true
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        val maxRead = min(inBuf.capacity(), scratch.size)
                        val alignedMax = maxRead - (maxRead % 4)
                        val bytesRead = readAligned(input, scratch, alignedMax)
                        if (bytesRead <= 0) {
                            codec.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                (framesFed * 1_000_000L) / sampleRate.toLong(),
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            inBuf.put(scratch, 0, bytesRead)
                            val ptsUs = (framesFed * 1_000_000L) / sampleRate.toLong()
                            framesFed += (bytesRead / 4).toLong()
                            codec.queueInputBuffer(inIdx, 0, bytesRead, ptsUs, 0)
                        }
                    }

                    // 2. Drain ALL ready output buffers without blocking
                    while (!outputDone) {
                        val timeoutUs = if (madeProgress) 0L else IDLE_WAIT_US
                        val outIdx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                        when {
                            outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break

                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                madeProgress = true
                                if (!muxerStarted) {
                                    trackIndex = muxer.addTrack(codec.outputFormat)
                                    muxer.start()
                                    muxerStarted = true
                                }
                            }

                            outIdx >= 0 -> {
                                madeProgress = true
                                val outBuf = codec.getOutputBuffer(outIdx)
                                val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                                if ((outBuf != null) && !isConfig && (bufferInfo.size > 0) && muxerStarted) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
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

            if (muxerStarted) {
                muxer.stop()
                muxerStarted = false
            }
            muxer.release()
            muxer = null

            if (outputM4aFile.exists()) outputM4aFile.delete()
            if (!tempFile.renameTo(outputM4aFile)) {
                tempFile.copyTo(outputM4aFile, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }
    }

    private fun readAligned(input: BufferedInputStream, buf: ByteArray, maxBytes: Int): Int {
        var total = 0
        while (total < maxBytes) {
            val n = input.read(buf, total, maxBytes - total)
            if (n <= 0) break
            total += n
        }
        return total - (total % 4)
    }
}
