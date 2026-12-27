package com.example.soundofsport.audio

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs

/**
 * Pluggable interface for splitting a single stereo 16-bit PCM track into 4 stems
 * (drums, bass, vocals, other).
 * Krok 1 uses [DspFourBandStemSeparator]; Krok 2 will drop in an ONNX AI implementation
 * (Spleeter / Demucs) behind this exact interface without touching storage, UI, or playback.
 */
interface StemSeparator {
    val tag: String

    fun separate(
        inputPcmFile: File,
        totalFrames: Int,
        sampleRate: Int,
        outputPcmFiles: Map<StemType, File>,
        onProgress: (Float, String) -> Unit,
    )
}

/**
 * Fast, zero-dependency DSP 4-stem separator:
 * - BASS: 2-pole low-pass (< 170 Hz) mono-focused sub & bassline
 * - DRUMS: transient-shaped kick punch (70..230 Hz) + high percussive transients (> 4.5 kHz)
 * - VOCALS: Mid-channel centered vocal band (300 Hz .. 3.8 kHz)
 * - OTHER: exact residual (original - bass - drums - vocals) so 100% mix reconstructs the
 *   original song cleanly with zero tonal loss!
 */
class DspFourBandStemSeparator : StemSeparator {

    override val tag: String = "DSP 4-band"

    override fun separate(
        inputPcmFile: File,
        totalFrames: Int,
        sampleRate: Int,
        outputPcmFiles: Map<StemType, File>,
        onProgress: (Float, String) -> Unit,
    ) {
        val bassAlpha = onePoleLowPassAlpha(170f, sampleRate)
        val vocalLpAlpha = onePoleLowPassAlpha(3800f, sampleRate)
        val vocalHpAlpha = onePoleHighPassAlpha(300f, sampleRate)
        val kickLpAlpha = onePoleLowPassAlpha(240f, sampleRate)
        val kickHpAlpha = onePoleHighPassAlpha(65f, sampleRate)
        val hatHpAlpha = onePoleHighPassAlpha(4600f, sampleRate)
        val fastEnvAlpha = onePoleLowPassAlpha(80f, sampleRate)
        val slowEnvAlpha = onePoleLowPassAlpha(9f, sampleRate)

        // Filter states
        var bass1L = 0f
        var bass2L = 0f
        var bass1R = 0f
        var bass2R = 0f

        var vocLp = 0f
        var vocHpIn = 0f
        var vocHpOut = 0f

        var kickLpL = 0f
        var kickLpR = 0f
        var kickHpInL = 0f
        var kickHpOutL = 0f
        var kickHpInR = 0f
        var kickHpOutR = 0f
        var kickFastEnv = 0f
        var kickSlowEnv = 0f

        var hatHpInL = 0f
        var hatHpOutL = 0f
        var hatHpInR = 0f
        var hatHpOutR = 0f
        var hatFastEnv = 0f
        var hatSlowEnv = 0f

        val chunkFrames = 4096
        val inBytes = ByteArray(chunkFrames * 4)
        val outDrumsBytes = ByteArray(chunkFrames * 4)
        val outBassBytes = ByteArray(chunkFrames * 4)
        val outVocalsBytes = ByteArray(chunkFrames * 4)
        val outOtherBytes = ByteArray(chunkFrames * 4)

        BufferedInputStream(FileInputStream(inputPcmFile), 65_536).use { input ->
            BufferedOutputStream(FileOutputStream(outputPcmFiles.getValue(StemType.DRUMS)), 65_536).use { drumsOut ->
                BufferedOutputStream(FileOutputStream(outputPcmFiles.getValue(StemType.BASS)), 65_536).use { bassOut ->
                    BufferedOutputStream(FileOutputStream(outputPcmFiles.getValue(StemType.VOCALS)), 65_536).use { vocalsOut ->
                        BufferedOutputStream(FileOutputStream(outputPcmFiles.getValue(StemType.OTHER)), 65_536).use { otherOut ->
                            var processedFrames = 0
                            var lastReportedPercent = -1

                            while (true) {
                                val read = readExactUpTo(input, inBytes)
                                if (read < 4) break
                                val frames = read / 4

                                for (i in 0 until frames) {
                                    val bOff = i * 4
                                    val inL = readPcm16(inBytes, bOff)
                                    val inR = readPcm16(inBytes, bOff + 2)

                                    // 1. BASS: 2-pole LPF (< 170 Hz)
                                    bass1L += bassAlpha * (inL - bass1L)
                                    bass2L += bassAlpha * (bass1L - bass2L)
                                    bass1R += bassAlpha * (inR - bass1R)
                                    bass2R += bassAlpha * (bass1R - bass2R)
                                    val bassL = bass2L
                                    val bassR = bass2R

                                    // 2. DRUMS: transient-gated kick punch + high percussive transients
                                    kickLpL += kickLpAlpha * (inL - kickLpL)
                                    kickLpR += kickLpAlpha * (inR - kickLpR)
                                    val kBandL = kickHpAlpha * ((kickHpOutL + kickLpL) - kickHpInL)
                                    kickHpInL = kickLpL
                                    kickHpOutL = kBandL
                                    val kBandR = kickHpAlpha * ((kickHpOutR + kickLpR) - kickHpInR)
                                    kickHpInR = kickLpR
                                    kickHpOutR = kBandR

                                    val kAbs = (abs(kBandL) + abs(kBandR)) * 0.5f
                                    kickFastEnv += fastEnvAlpha * (kAbs - kickFastEnv)
                                    kickSlowEnv += slowEnvAlpha * (kAbs - kickSlowEnv)
                                    val kickGate = ((kickFastEnv - (kickSlowEnv * 0.65f)) * 6.5f).coerceIn(0f, 1f)

                                    val hBandL = hatHpAlpha * ((hatHpOutL + inL) - hatHpInL)
                                    hatHpInL = inL
                                    hatHpOutL = hBandL
                                    val hBandR = hatHpAlpha * ((hatHpOutR + inR) - hatHpInR)
                                    hatHpInR = inR
                                    hatHpOutR = hBandR

                                    val hAbs = (abs(hBandL) + abs(hBandR)) * 0.5f
                                    hatFastEnv += fastEnvAlpha * (hAbs - hatFastEnv)
                                    hatSlowEnv += slowEnvAlpha * (hAbs - hatSlowEnv)
                                    val hatGate = ((hatFastEnv - (hatSlowEnv * 0.70f)) * 8.0f).coerceIn(0f, 1f)

                                    val drumsL = (kBandL * kickGate * 0.75f) + (hBandL * hatGate * 0.85f)
                                    val drumsR = (kBandR * kickGate * 0.75f) + (hBandR * hatGate * 0.85f)

                                    // 3. VOCALS: center-panned mid vocal band (300..3800 Hz)
                                    val remL = inL - bassL - drumsL
                                    val remR = inR - bassR - drumsR
                                    val mid = (remL + remR) * 0.5f
                                    vocLp += vocalLpAlpha * (mid - vocLp)
                                    val vocBand = vocalHpAlpha * ((vocHpOut + vocLp) - vocHpIn)
                                    vocHpIn = vocLp
                                    vocHpOut = vocBand
                                    val vocalsL = vocBand * 0.85f
                                    val vocalsR = vocBand * 0.85f

                                    // 4. OTHER: exact residual (drums + bass + vocals + other == original!)
                                    val otherL = remL - vocalsL
                                    val otherR = remR - vocalsR

                                    writePcm16(outDrumsBytes, bOff, drumsL)
                                    writePcm16(outDrumsBytes, bOff + 2, drumsR)
                                    writePcm16(outBassBytes, bOff, bassL)
                                    writePcm16(outBassBytes, bOff + 2, bassR)
                                    writePcm16(outVocalsBytes, bOff, vocalsL)
                                    writePcm16(outVocalsBytes, bOff + 2, vocalsR)
                                    writePcm16(outOtherBytes, bOff, otherL)
                                    writePcm16(outOtherBytes, bOff + 2, otherR)
                                }

                                val validBytes = frames * 4
                                drumsOut.write(outDrumsBytes, 0, validBytes)
                                bassOut.write(outBassBytes, 0, validBytes)
                                vocalsOut.write(outVocalsBytes, 0, validBytes)
                                otherOut.write(outOtherBytes, 0, validBytes)

                                processedFrames += frames
                                if (totalFrames > 0) {
                                    val pct = ((processedFrames.toLong() * 100L) / totalFrames.toLong())
                                        .toInt()
                                        .coerceIn(0, 100)
                                    if ((pct - lastReportedPercent) >= 4) {
                                        lastReportedPercent = pct
                                        onProgress(pct / 100f, "Rozdeľujem na 4 stopy ($pct %)…")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun readExactUpTo(input: BufferedInputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n <= 0) break
            total += n
        }
        return total - (total % 4)
    }

    private fun readPcm16(buf: ByteArray, offset: Int): Float {
        val lo = buf[offset].toInt() and 0xFF
        val hi = buf[offset + 1].toInt()
        val s = ((hi shl 8) or lo).toShort()
        return s.toFloat() * INV_SHORT_MAX
    }

    private fun writePcm16(buf: ByteArray, offset: Int, sample: Float) {
        val s = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort().toInt()
        buf[offset] = (s and 0xFF).toByte()
        buf[offset + 1] = ((s shr 8) and 0xFF).toByte()
    }

    private fun onePoleLowPassAlpha(cutoffHz: Float, sr: Int): Float {
        val omega = ((2.0 * PI * cutoffHz.toDouble()) / sr.toDouble()).toFloat()
        return (omega / (1f + omega)).coerceIn(0.005f, 1.0f)
    }

    private fun onePoleHighPassAlpha(cutoffHz: Float, sr: Int): Float {
        val omega = ((2.0 * PI * cutoffHz.toDouble()) / sr.toDouble()).toFloat()
        return (1f / (1f + omega)).coerceIn(0.05f, 0.999f)
    }

    private companion object {
        const val INV_SHORT_MAX = 1f / 32768f
    }
}
