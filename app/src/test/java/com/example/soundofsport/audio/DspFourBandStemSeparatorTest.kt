package com.example.soundofsport.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class DspFourBandStemSeparatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun separatesStereoPcmIntoFourExactLengthStemsWhoseSumReconstructsOriginal() {
        val sampleRate = 44_100
        val totalFrames = 4410 // 0.1s stereo PCM
        val inputFile = tempFolder.newFile("input.pcm")

        // Synthetic stereo signal with sub-bass (80 Hz), center vocal (1000 Hz), and stereo lead
        val inBytes = ByteArray(totalFrames * 4)
        val bb = ByteBuffer.wrap(inBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until totalFrames) {
            val t = i.toDouble() / sampleRate.toDouble()
            val bass = 0.30 * sin(2.0 * PI * 80.0 * t)
            val vocal = 0.25 * sin(2.0 * PI * 1000.0 * t)
            val sideL = 0.15 * sin(2.0 * PI * 420.0 * t)
            val sideR = -0.15 * sin(2.0 * PI * 420.0 * t)
            val sL = ((bass + vocal + sideL).coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
            val sR = ((bass + vocal + sideR).coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
            bb.putShort(sL)
            bb.putShort(sR)
        }
        inputFile.writeBytes(inBytes)

        val outputs = StemType.entries.associateWith { stem ->
            File(tempFolder.root, "${stem.rawName}.pcm")
        }

        val separator = DspFourBandStemSeparator()
        separator.separate(
            inputPcmFile = inputFile,
            totalFrames = totalFrames,
            sampleRate = sampleRate,
            outputPcmFiles = outputs,
        ) { _, _ -> }

        // All 4 stem files must match input byte length exactly
        val expectedBytes = totalFrames * 4L
        for (stem in StemType.entries) {
            assertEquals("Stem $stem length mismatch", expectedBytes, outputs.getValue(stem).length())
        }

        val dBuf = ByteBuffer.wrap(outputs.getValue(StemType.DRUMS).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val bBuf = ByteBuffer.wrap(outputs.getValue(StemType.BASS).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val vBuf = ByteBuffer.wrap(outputs.getValue(StemType.VOCALS).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val oBuf = ByteBuffer.wrap(outputs.getValue(StemType.OTHER).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val origBuf = ByteBuffer.wrap(inBytes).order(ByteOrder.LITTLE_ENDIAN)

        var maxReconErr = 0
        var bassEnergy = 0.0
        var vocalEnergy = 0.0

        repeat(totalFrames * 2) {
            val orig = origBuf.short.toInt()
            val d = dBuf.short.toInt()
            val b = bBuf.short.toInt()
            val v = vBuf.short.toInt()
            val o = oBuf.short.toInt()
            val sum = d + b + v + o
            maxReconErr = maxOf(maxReconErr, abs(orig - sum))
            bassEnergy += abs(b)
            vocalEnergy += abs(v)
        }

        // Exact residual guarantees near-bit-exact reconstruction (only +/- 3 LSB rounding!)
        assertTrue("Max reconstruction error too high: $maxReconErr", maxReconErr <= 4)
        assertTrue("Bass stem should capture low-frequency energy", bassEnergy > 100_000.0)
        assertTrue("Vocals stem should capture center mid-band energy", vocalEnergy > 100_000.0)
    }
}
