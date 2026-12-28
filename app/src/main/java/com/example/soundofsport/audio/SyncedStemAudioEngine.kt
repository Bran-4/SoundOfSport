package com.example.soundofsport.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import androidx.core.content.edit
import com.example.soundofsport.engine.DynamicSectionScheduler
import com.example.soundofsport.engine.SongStructureAnalyzer
import com.example.soundofsport.engine.TrailSoundFxSynth
import com.example.soundofsport.engine.model.AudioMixState
import com.example.soundofsport.engine.model.PlaybackStructureMode
import com.example.soundofsport.engine.model.SongStructureMap
import com.example.soundofsport.engine.model.SongZoneType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

enum class StemType(val rawName: String) {
    DRUMS("drums"),
    BASS("bass"),
    VOCALS("vocals"),
    OTHER("other"),
}

data class AudioPlayerUiState(
    val missingStems: List<String> = emptyList(),
    val availableTracks: List<LibraryTrack> = emptyList(),
    val selectedTrackId: String? = null,
    val isPreparing: Boolean = false,
    val statusMessage: String? = null,
    val isImporting: Boolean = false,
    val importProgress: Float = 0f,
    val importStatusMessage: String? = null,
    val isPrepared: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val sampleRateHz: Int = 44_100,
    val structureMode: PlaybackStructureMode = PlaybackStructureMode.DYNAMIC_REMIX,
    val structureMap: SongStructureMap? = null,
    val activeSectionIndex: Int = 0,
    val activeZone: SongZoneType? = null,
    val isDjTransitioning: Boolean = false,
    val synthFxEnabled: Boolean = true,
    val isLoopEnabled: Boolean = true,
    val remixJumpCount: Int = 0,
    val errorMessage: String? = null,
) {
    val hasAllStems: Boolean
        get() = availableTracks.isNotEmpty() && missingStems.isEmpty()
}

/**
 * Sample-accurate 4-stem PCM mixer backed by a SINGLE AudioTrack (0 ms drift forever).
 * Includes:
 * - Persistent TrackLibrary (built-in Stock track + user-converted MP3s in filesDir/tracks/)
 * - Offline TrackImportPipeline (MP3 -> 4 stems -> compact AAC .m4a) with safe deletion
 * - Local on-device SongStructureAnalyzer (BPM, beat grid, CALM / FLOW / DROP sections)
 * - Dynamic Remix DJ Engine with click-free equal-power dual-cursor crossfades
 * - Full psychoacoustic real-time DSP (LPF, weightless Airtime HPF, Hall Reverb,
 *   Mid/Side stereo width, Berm Haas/head-shadow pressure, Drop Punch, pitch-preserved Tempo)
 */
class SyncedStemAudioEngine(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val trackLibrary = TrackLibrary(appContext)
    private val importPipeline = TrackImportPipeline(appContext, trackLibrary)

    private val _uiState = MutableStateFlow(AudioPlayerUiState())
    val uiState: StateFlow<AudioPlayerUiState> = _uiState.asStateFlow()

    @Volatile
    private var targetMix = AudioMixState()

    @Volatile
    private var structureMode = PlaybackStructureMode.DYNAMIC_REMIX

    @Volatile
    private var synthFxEnabled = true

    @Volatile
    private var isLoopEnabled = true

    @Volatile
    private var isPlayingRequested = false

    @Volatile
    private var pendingPlayAfterPrepare = false

    @Volatile
    private var seekFrameRequest = -1

    @Volatile
    private var manualCrossfadeTargetFrame = -1

    @Volatile
    private var manualCrossfadeIsQuickSeek = false

    @Volatile
    private var isReleased = false

    @Volatile
    private var stopRenderLoop = false

    @Volatile
    private var loadGeneration = 0

    @Volatile
    private var isImportRunning = false

    private val engineLock = Any()
    private var availableTracks: List<LibraryTrack> = emptyList()
    private var renderThread: Thread? = null
    private var openChannels = mutableListOf<RandomAccessFile>()
    private var stemBuffers = mutableMapOf<StemType, ShortBuffer>()
    private var structureMap: SongStructureMap? = null
    private var sectionScheduler: DynamicSectionScheduler? = null
    private var sampleRate = 44_100
    private var totalFrames = 0
    private var remixJumpCount = 0

    init {
        isLoopEnabled = prefs.getBoolean(KEY_LOOP_ENABLED, true)
        availableTracks = trackLibrary.listTracks()
        if (availableTracks.isEmpty()) {
            _uiState.value = AudioPlayerUiState(
                missingStems = StemType.entries.map { it.rawName },
                isLoopEnabled = isLoopEnabled,
            )
        } else {
            val lastTrackId = prefs.getString(KEY_LAST_TRACK_ID, null)
            val initialTrack = availableTracks.firstOrNull { it.id == lastTrackId }
                ?: availableTracks.first()
            loadTrackAsync(initialTrack)
        }
    }

    fun selectTrack(trackId: String, autoPlay: Boolean = false) {
        if (isReleased) return
        if ((_uiState.value.selectedTrackId == trackId) && _uiState.value.isPrepared) {
            if (autoPlay && !isPlayingRequested) {
                isPlayingRequested = true
            }
            return
        }
        val track = availableTracks.firstOrNull { it.id == trackId } ?: return
        loadTrackAsync(track, autoPlay = autoPlay)
    }

    fun skipToNext(autoPlay: Boolean = true) {
        if (isReleased || availableTracks.isEmpty()) return
        val currentIdx = availableTracks.indexOfFirst { it.id == _uiState.value.selectedTrackId }
        val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % availableTracks.size
        val target = availableTracks[nextIdx]
        if ((target.id == _uiState.value.selectedTrackId) && _uiState.value.isPrepared) {
            restart()
            if (autoPlay) isPlayingRequested = true
        } else {
            loadTrackAsync(target, autoPlay = autoPlay)
        }
    }

    fun skipToPrevious(autoPlay: Boolean = true) {
        if (isReleased || availableTracks.isEmpty()) return
        // Spotify behavior: if > 3 seconds into track, restart current track first
        if (_uiState.value.isPrepared && (_uiState.value.positionMs > 3_000L)) {
            restart()
            if (autoPlay) isPlayingRequested = true
            return
        }
        val currentIdx = availableTracks.indexOfFirst { it.id == _uiState.value.selectedTrackId }
        val prevIdx = if (currentIdx <= 0) availableTracks.lastIndex else currentIdx - 1
        val target = availableTracks[prevIdx]
        if ((target.id == _uiState.value.selectedTrackId) && _uiState.value.isPrepared) {
            restart()
            if (autoPlay) isPlayingRequested = true
        } else {
            loadTrackAsync(target, autoPlay = autoPlay)
        }
    }

    /**
     * Imports & converts any user-selected audio/MP3 URI into 4 persistent .m4a stems in
     * filesDir/tracks/ on a background thread, then loads the new track automatically.
     */
    fun importAudioUri(uri: Uri) {
        if (isReleased || isImportRunning) return
        isImportRunning = true
        _uiState.value = _uiState.value.copy(
            isImporting = true,
            importProgress = 0.02f,
            importStatusMessage = "Spúšťam konverziu skladby…",
            errorMessage = null,
        )

        Thread(
            {
                try {
                    val newTrack = importPipeline.importFromUri(uri) { progress, message ->
                        if (!isReleased) {
                            _uiState.value = _uiState.value.copy(
                                isImporting = true,
                                importProgress = progress.coerceIn(0f, 1f),
                                importStatusMessage = message,
                            )
                        }
                    }
                    if (isReleased) return@Thread

                    availableTracks = trackLibrary.listTracks()
                    isImportRunning = false
                    _uiState.value = _uiState.value.copy(
                        availableTracks = availableTracks,
                        isImporting = false,
                        importProgress = 1f,
                        importStatusMessage = null,
                    )
                    loadTrackAsync(newTrack)
                } catch (e: Exception) {
                    isImportRunning = false
                    if (!isReleased) {
                        _uiState.value = _uiState.value.copy(
                            isImporting = false,
                            importProgress = 0f,
                            importStatusMessage = null,
                            errorMessage = "Konverzia zlyhala: ${e.message ?: e.javaClass.simpleName}",
                        )
                    }
                }
            },
            "TrackImportThread",
        ).start()
    }

    /**
     * Deletes a user-converted 4-stem track from filesDir and cacheDir.
     * Built-in stock track is protected and cannot be deleted.
     */
    fun deleteTrack(trackId: String) {
        if (isReleased || (trackId == TrackLibrary.STOCK_TRACK_ID)) return
        val wasSelected = _uiState.value.selectedTrackId == trackId
        if (wasSelected) {
            synchronized(engineLock) {
                loadGeneration++
                stopPlaybackAndCloseBuffersLocked()
            }
        }

        trackLibrary.deleteTrack(trackId)
        availableTracks = trackLibrary.listTracks()

        if (wasSelected) {
            val fallback = availableTracks.firstOrNull()
            if (fallback != null) {
                loadTrackAsync(fallback)
            } else {
                _uiState.value = AudioPlayerUiState(
                    availableTracks = emptyList(),
                    missingStems = StemType.entries.map { it.rawName },
                )
            }
        } else {
            _uiState.value = _uiState.value.copy(availableTracks = availableTracks)
        }
    }

    private fun stopPlaybackAndCloseBuffersLocked() {
        isPlayingRequested = false
        pendingPlayAfterPrepare = false
        stopRenderLoop = true
        val thread = renderThread
        renderThread = null
        thread?.interrupt()
        if ((thread != null) && (thread !== Thread.currentThread())) {
            try {
                thread.join(800L)
            } catch (_: InterruptedException) {
            }
        }
        openChannels.forEach { runCatching { it.close() } }
        openChannels.clear()
        stemBuffers.clear()
        structureMap = null
        sectionScheduler = null
        remixJumpCount = 0
    }

    private fun loadTrackAsync(track: LibraryTrack, autoPlay: Boolean = false) {
        val gen = synchronized(engineLock) {
            val nextGen = ++loadGeneration
            stopPlaybackAndCloseBuffersLocked()
            pendingPlayAfterPrepare = autoPlay
            nextGen
        }
        prefs.edit { putString(KEY_LAST_TRACK_ID, track.id) }

        _uiState.value = _uiState.value.copy(
            missingStems = emptyList(),
            availableTracks = availableTracks,
            selectedTrackId = track.id,
            isPreparing = true,
            isPrepared = false,
            isPlaying = false,
            positionMs = 0L,
            durationMs = 0L,
            structureMap = null,
            activeSectionIndex = 0,
            activeZone = null,
            isDjTransitioning = false,
            remixJumpCount = 0,
            statusMessage = "Načítavam ${track.title}…",
            structureMode = structureMode,
            synthFxEnabled = synthFxEnabled,
            isLoopEnabled = isLoopEnabled,
            errorMessage = null,
        )

        Thread(
            {
                try {
                    val decoded = StemPcmDecoder.prepareCachedPcm(
                        context = appContext,
                        track = track,
                    ) { msg ->
                        if (gen == loadGeneration) {
                            _uiState.value = _uiState.value.copy(
                                statusMessage = "${track.title}: $msg",
                            )
                        }
                    }
                    if (isReleased || (gen != loadGeneration)) return@Thread

                    val mapped = mutableMapOf<StemType, ShortBuffer>()
                    val opened = mutableListOf<RandomAccessFile>()
                    val byteLength = decoded.totalFrames.toLong() * 4L

                    for (stem in StemType.entries) {
                        val raf = RandomAccessFile(decoded.files.getValue(stem), "r")
                        opened += raf
                        val buf = raf.channel
                            .map(FileChannel.MapMode.READ_ONLY, 0L, byteLength)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .asShortBuffer()
                        mapped[stem] = buf
                    }

                    if (isReleased || (gen != loadGeneration)) {
                        opened.forEach { runCatching { it.close() } }
                        return@Thread
                    }

                    // Instant load from cached structure.txt (~2 KB), only analyze on first run!
                    val cachedStructure = StemPcmDecoder.readCachedStructure(
                        cacheDir = decoded.cacheDir,
                        totalFrames = decoded.totalFrames,
                        sampleRate = decoded.sampleRate,
                    )
                    val analyzedMap = if (cachedStructure != null) {
                        cachedStructure
                    } else {
                        _uiState.value = _uiState.value.copy(
                            statusMessage = "${track.title}: Analyzujem BPM a pasáže…",
                        )
                        val drumsBuf = mapped.getValue(StemType.DRUMS)
                        val bassBuf = mapped.getValue(StemType.BASS)
                        val vocalsBuf = mapped.getValue(StemType.VOCALS)
                        val otherBuf = mapped.getValue(StemType.OTHER)

                        val computed = SongStructureAnalyzer.analyze(
                            totalFrames = decoded.totalFrames,
                            sampleRate = decoded.sampleRate,
                            drumsSampler = { f -> monoAt(drumsBuf, f) },
                            bassSampler = { f -> monoAt(bassBuf, f) },
                            vocalsSampler = { f -> monoAt(vocalsBuf, f) },
                            otherSampler = { f -> monoAt(otherBuf, f) },
                        )
                        StemPcmDecoder.writeCachedStructure(decoded.cacheDir, computed)
                        computed
                    }

                    synchronized(engineLock) {
                        if (isReleased || (gen != loadGeneration)) {
                            opened.forEach { runCatching { it.close() } }
                            return@Thread
                        }

                        stopPlaybackAndCloseBuffersLocked()
                        sampleRate = decoded.sampleRate
                        totalFrames = decoded.totalFrames
                        openChannels = opened
                        stemBuffers = mapped
                        structureMap = analyzedMap
                        sectionScheduler = DynamicSectionScheduler(analyzedMap)
                        remixJumpCount = 0
                        stopRenderLoop = false

                        val durationMs = ((totalFrames.toLong() * 1000L) / sampleRate.toLong())
                            .coerceAtLeast(0L)
                        val firstSection = analyzedMap.sections.firstOrNull()
                        _uiState.value = _uiState.value.copy(
                            availableTracks = availableTracks,
                            selectedTrackId = track.id,
                            isPreparing = false,
                            isPrepared = true,
                            statusMessage = "Sample-accurate sync (0 ms drift)",
                            durationMs = durationMs,
                            sampleRateHz = sampleRate,
                            structureMode = structureMode,
                            structureMap = analyzedMap,
                            activeSectionIndex = firstSection?.index ?: 0,
                            activeZone = firstSection?.zone,
                            synthFxEnabled = synthFxEnabled,
                            isLoopEnabled = isLoopEnabled,
                            remixJumpCount = 0,
                            errorMessage = null,
                        )

                        startRenderThreadLocked()

                        if (pendingPlayAfterPrepare) {
                            pendingPlayAfterPrepare = false
                            isPlayingRequested = true
                        }
                    }
                } catch (e: Exception) {
                    if (gen == loadGeneration) {
                        _uiState.value = _uiState.value.copy(
                            availableTracks = availableTracks,
                            selectedTrackId = track.id,
                            isPreparing = false,
                            structureMode = structureMode,
                            errorMessage = "Chyba prípravy audia: ${e.message ?: e.javaClass.simpleName}",
                        )
                    }
                }
            },
            "StemDecodeThread-${track.id}",
        ).start()
    }

    fun setStructureMode(mode: PlaybackStructureMode) {
        structureMode = mode
        sectionScheduler?.reset()
        _uiState.value = _uiState.value.copy(structureMode = mode)
    }

    fun setSynthFxEnabled(enabled: Boolean) {
        synthFxEnabled = enabled
        _uiState.value = _uiState.value.copy(synthFxEnabled = enabled)
    }

    fun setLoopEnabled(enabled: Boolean) {
        isLoopEnabled = enabled
        prefs.edit { putBoolean(KEY_LOOP_ENABLED, enabled) }
        _uiState.value = _uiState.value.copy(isLoopEnabled = enabled)
    }

    fun jumpToSection(sectionIndex: Int) {
        val map = structureMap ?: return
        val target = map.sections.getOrNull(sectionIndex) ?: return
        if (!isPlayingRequested) {
            seekFrameRequest = target.startFrame
        } else {
            manualCrossfadeIsQuickSeek = false
            manualCrossfadeTargetFrame = target.startFrame
        }
    }

    fun seekToPositionFraction(fraction: Float) {
        if (!_uiState.value.isPrepared || isReleased || (totalFrames <= 1)) return
        val clamped = fraction.coerceIn(0f, 0.999f)
        val targetFrame = (clamped * (totalFrames - 1)).toInt().coerceIn(0, totalFrames - 1)
        if (!isPlayingRequested) {
            seekFrameRequest = targetFrame
        } else {
            manualCrossfadeIsQuickSeek = true
            manualCrossfadeTargetFrame = targetFrame
        }
    }

    fun play() {
        if (!_uiState.value.hasAllStems || isReleased) return
        if (!_uiState.value.isPrepared) {
            pendingPlayAfterPrepare = true
            return
        }
        isPlayingRequested = true
    }

    fun togglePlayPause() {
        if (!_uiState.value.hasAllStems || isReleased) return
        if (!_uiState.value.isPrepared) {
            pendingPlayAfterPrepare = !pendingPlayAfterPrepare
            return
        }
        isPlayingRequested = !isPlayingRequested
    }

    fun pause() {
        pendingPlayAfterPrepare = false
        isPlayingRequested = false
    }

    fun restart() {
        if (!_uiState.value.isPrepared || isReleased) return
        remixJumpCount = 0
        sectionScheduler?.reset()
        seekFrameRequest = 0
    }

    fun applyMix(mix: AudioMixState) {
        targetMix = mix
    }

    fun release() {
        synchronized(engineLock) {
            if (isReleased) return
            isReleased = true
            loadGeneration++
            stopPlaybackAndCloseBuffersLocked()
        }
    }

    private fun monoAt(buf: ShortBuffer, frameIndex: Int): Float {
        val idx = frameIndex * 2
        return (buf[idx].toFloat() + buf[idx + 1].toFloat()) * (0.5f * INV_SHORT_MAX)
    }

    private fun startRenderThreadLocked() {
        val thread = Thread(
            {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                runAudioRenderLoop()
            },
            "SyncedStemRenderThread",
        )
        renderThread = thread
        thread.start()
    }

    private fun runAudioRenderLoop() {
        val drumsBuf = stemBuffers[StemType.DRUMS] ?: return
        val bassBuf = stemBuffers[StemType.BASS] ?: return
        val vocalsBuf = stemBuffers[StemType.VOCALS] ?: return
        val otherBuf = stemBuffers[StemType.OTHER] ?: return
        val framesTotal = totalFrames
        if (framesTotal <= 0) return

        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)
        val trackBufferBytes = max(minBufBytes, CHUNK_FRAMES * 4 * 4)

        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setBufferSizeInBytes(trackBufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        val outChunk = ShortArray(CHUNK_FRAMES * 2)
        val reverb = StereoHallReverb(sampleRate)
        val haasLeft = HaasMicroDelay()
        val haasRight = HaasMicroDelay()
        val fxSynth = TrailSoundFxSynth(sampleRate)

        val maxHaasSamples = (sampleRate * 0.00055f).coerceIn(8f, 32f)
        val exciterSplitAlpha = onePoleLowPassAlpha(3200f, sampleRate)
        val bermWarmthAlpha = onePoleLowPassAlpha(320f, sampleRate)
        val drumSubAlpha = onePoleLowPassAlpha(145f, sampleRate)
        val drumFastEnvAlpha = onePoleLowPassAlpha(90f, sampleRate)
        val drumSlowEnvAlpha = onePoleLowPassAlpha(12f, sampleRate)

        var curDrums = targetMix.drumsVolume
        var curBass = targetMix.bassVolume
        var curVocals = targetMix.vocalsVolume
        var curOther = targetMix.otherVolume
        var curPan = targetMix.stereoPan
        var curBermPressure = targetMix.bermPressure
        var curWidth = targetMix.stereoWidth
        var curTension = targetMix.tensionDrive
        var curSpeedIntensity = targetMix.speedIntensity
        var curDropPunch = targetMix.dropPunch
        var curReverb = targetMix.reverbMix
        var curCutoff = targetMix.lowPassCutoffHz
        var curHighPass = targetMix.highPassCutoffHz

        var lp1L = 0f
        var lp2L = 0f
        var lp1R = 0f
        var lp2R = 0f

        var hp1PrevInL = 0f
        var hp1PrevOutL = 0f
        var hp2PrevInL = 0f
        var hp2PrevOutL = 0f
        var hp1PrevInR = 0f
        var hp1PrevOutR = 0f
        var hp2PrevInR = 0f
        var hp2PrevOutR = 0f

        var excLpL = 0f
        var excLpR = 0f
        var shadowLpL = 0f
        var shadowLpR = 0f
        var warmLpL = 0f
        var warmLpR = 0f
        var drumSubLpL = 0f
        var drumSubLpR = 0f
        var drumFastEnv = 0f
        var drumSlowEnv = 0f

        // Dual-cursor Stem-Staggered DJ crossfade state for Dynamic Remix transitions
        var xfActive = false
        var xfIsDropSnap = false
        var xfFromCursor = 0
        var xfToCursor = 0
        var xfStep = 0
        var xfTotal = 1
        var outOtherLpL = 0f
        var outOtherLpR = 0f
        var transitionTailFrames = 0

        var frameCursor = 0
        var trackIsPlaying = false
        var appliedSpeed = 1.0f
        var lastSpeedUpdateMs = 0L
        var lastUiUpdateMs = 0L

        val smoothCoeff = 0.003f
        val manualJumpCrossfadeFrames = (sampleRate * 0.90f).toInt().coerceAtLeast(1024)
        val quickSeekCrossfadeFrames = (sampleRate * 0.12f).toInt().coerceAtLeast(512)
        val outOtherLpAlpha = onePoleLowPassAlpha(1600f, sampleRate)

        try {
            while (!isReleased && !stopRenderLoop) {
                val seekReq = seekFrameRequest
                if (seekReq >= 0) {
                    frameCursor = seekReq.coerceIn(0, framesTotal - 1)
                    seekFrameRequest = -1
                    xfActive = false
                    xfIsDropSnap = false
                    transitionTailFrames = 0
                    outOtherLpL = 0f
                    outOtherLpR = 0f
                    reverb.clear()
                    haasLeft.clear()
                    haasRight.clear()
                    fxSynth.reset()
                    lp1L = 0f
                    lp2L = 0f
                    lp1R = 0f
                    lp2R = 0f
                    hp1PrevInL = 0f
                    hp1PrevOutL = 0f
                    hp2PrevInL = 0f
                    hp2PrevOutL = 0f
                    hp1PrevInR = 0f
                    hp1PrevOutR = 0f
                    hp2PrevInR = 0f
                    hp2PrevOutR = 0f
                    excLpL = 0f
                    excLpR = 0f
                    shadowLpL = 0f
                    shadowLpR = 0f
                    warmLpL = 0f
                    warmLpR = 0f
                    drumSubLpL = 0f
                    drumSubLpR = 0f
                    drumFastEnv = 0f
                    drumSlowEnv = 0f
                    if (trackIsPlaying) {
                        audioTrack.pause()
                        audioTrack.flush()
                        audioTrack.play()
                    }
                    updatePositionUi(frameCursor, playing = trackIsPlaying, transitioning = false)
                }

                if (!isPlayingRequested) {
                    if (trackIsPlaying) {
                        audioTrack.pause()
                        audioTrack.flush()
                        trackIsPlaying = false
                        updatePositionUi(frameCursor, playing = false, transitioning = false)
                    }
                    try {
                        Thread.sleep(20L)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }

                if (!trackIsPlaying) {
                    audioTrack.play()
                    trackIsPlaying = true
                    updatePositionUi(frameCursor, playing = true, transitioning = xfActive)
                }

                val mix = targetMix

                // Check manual section tap / timeline seek first
                val manualTarget = manualCrossfadeTargetFrame
                if (manualTarget >= 0) {
                    val isQuickSeek = manualCrossfadeIsQuickSeek
                    manualCrossfadeTargetFrame = -1
                    manualCrossfadeIsQuickSeek = false
                    xfActive = true
                    xfIsDropSnap = false
                    xfFromCursor = frameCursor
                    xfToCursor = manualTarget.coerceIn(0, framesTotal - 1)
                    xfStep = 0
                    xfTotal = if (isQuickSeek) quickSeekCrossfadeFrames else manualJumpCrossfadeFrames
                    transitionTailFrames = if (isQuickSeek) 0 else (sampleRate * 1.4f).toInt()
                    if (!isQuickSeek) {
                        remixJumpCount++
                    }
                } else if (structureMode == PlaybackStructureMode.DYNAMIC_REMIX) {
                    // Evaluate Dynamic Remix bar-quantized section transitions
                    val jumpCmd = sectionScheduler?.evaluate(
                        currentFrame = frameCursor,
                        chunkFrames = CHUNK_FRAMES,
                        ridePhase = mix.ridePhase,
                        isCrossfadeActive = xfActive,
                        allowLooping = isLoopEnabled,
                    )
                    if (jumpCmd != null) {
                        xfActive = true
                        xfIsDropSnap = jumpCmd.isLandingDropSnap
                        xfFromCursor = frameCursor
                        xfToCursor = jumpCmd.targetSection.startFrame.coerceIn(0, framesTotal - 1)
                        xfStep = 0
                        xfTotal = jumpCmd.crossfadeFrames.coerceAtLeast(256)
                        transitionTailFrames = if (xfIsDropSnap) {
                            (sampleRate * 0.5f).toInt()
                        } else {
                            (sampleRate * 1.6f).toInt()
                        }
                        remixJumpCount++
                    }
                }

                // Pitch-preserving tempo on the SINGLE mixed AudioTrack (0 ms drift!)
                val desiredSpeed = mix.tempoMultiplier.coerceIn(0.85f, 1.18f)
                val nowMs = SystemClock.elapsedRealtime()
                if ((abs(desiredSpeed - appliedSpeed) >= SPEED_HYSTERESIS) &&
                    ((nowMs - lastSpeedUpdateMs) >= MIN_SPEED_UPDATE_INTERVAL_MS)
                ) {
                    appliedSpeed = desiredSpeed
                    lastSpeedUpdateMs = nowMs
                    runCatching {
                        audioTrack.playbackParams = PlaybackParams()
                            .setSpeed(desiredSpeed)
                            .setPitch(1.0f)
                    }
                }

                val tgtDrums = mix.drumsVolume.coerceIn(0f, 1f)
                val tgtBass = mix.bassVolume.coerceIn(0f, 1f)
                val tgtVocals = mix.vocalsVolume.coerceIn(0f, 1f)
                val tgtOther = mix.otherVolume.coerceIn(0f, 1f)
                val tgtPan = mix.stereoPan.coerceIn(-0.5f, 0.5f)
                val tgtBermPressure = mix.bermPressure.coerceIn(0f, 1f)
                val tgtWidth = mix.stereoWidth.coerceIn(0.45f, 1.50f)
                val tgtTension = mix.tensionDrive.coerceIn(0f, 1f)
                val tgtSpeedIntensity = mix.speedIntensity.coerceIn(0f, 1f)
                val tgtDropPunch = mix.dropPunch.coerceIn(0f, 1f)
                val tgtReverb = mix.reverbMix.coerceIn(0f, 1f)
                val tgtCutoff = mix.lowPassCutoffHz.coerceIn(400f, 20_000f)
                val tgtHighPass = mix.highPassCutoffHz.coerceIn(20f, 500f)

                curCutoff += (tgtCutoff - curCutoff) * 0.30f
                curHighPass += (tgtHighPass - curHighPass) * 0.35f

                val lpAlpha = if (curCutoff >= 18_500f) {
                    1.0f
                } else {
                    onePoleLowPassAlpha(curCutoff, sampleRate)
                }

                val hpfActive = curHighPass > 28f
                val hpAlpha = if (hpfActive) {
                    onePoleHighPassAlpha(curHighPass, sampleRate)
                } else {
                    1.0f
                }

                if ((tgtReverb < 0.02f) && (curReverb > 0.05f) && (transitionTailFrames <= 0)) {
                    reverb.dampTail(0.84f)
                }
                val reverbActive = (curReverb > 0.005f) ||
                    (tgtReverb > 0.005f) ||
                    xfActive ||
                    (transitionTailFrames > 0)

                val shadowCutoffHz = 18_000f - (curBermPressure * 16_400f)
                val shadowAlpha = onePoleLowPassAlpha(shadowCutoffHz.coerceIn(1500f, 18_000f), sampleRate)

                var reachedTrackEnd = false

                for (i in 0 until CHUNK_FRAMES) {
                    if (reachedTrackEnd) {
                        outChunk[i * 2] = 0
                        outChunk[(i * 2) + 1] = 0
                        continue
                    }

                    val rawDL: Float
                    val rawDR: Float
                    val rawBL: Float
                    val rawBR: Float
                    val rawVL: Float
                    val rawVR: Float
                    val rawOL: Float
                    val rawOR: Float
                    var transitionEchoSendL = 0f
                    var transitionEchoSendR = 0f

                    if (!xfActive) {
                        val idxL = frameCursor * 2
                        val idxR = idxL + 1
                        frameCursor++
                        if (frameCursor >= framesTotal) {
                            if (isLoopEnabled) {
                                frameCursor = 0
                            } else {
                                frameCursor = 0
                                reachedTrackEnd = true
                            }
                        }

                        rawDL = drumsBuf[idxL] * INV_SHORT_MAX
                        rawDR = drumsBuf[idxR] * INV_SHORT_MAX
                        rawBL = bassBuf[idxL] * INV_SHORT_MAX
                        rawBR = bassBuf[idxR] * INV_SHORT_MAX
                        rawVL = vocalsBuf[idxL] * INV_SHORT_MAX
                        rawVR = vocalsBuf[idxR] * INV_SHORT_MAX
                        rawOL = otherBuf[idxL] * INV_SHORT_MAX
                        rawOR = otherBuf[idxR] * INV_SHORT_MAX
                        outOtherLpL = rawOL
                        outOtherLpR = rawOR
                    } else {
                        val progress = (xfStep.toFloat() / xfTotal.toFloat()).coerceIn(0f, 1f)
                        val fromL = xfFromCursor * 2
                        val fromR = fromL + 1
                        val toL = xfToCursor * 2
                        val toR = toL + 1

                        val fDL = drumsBuf[fromL] * INV_SHORT_MAX
                        val fDR = drumsBuf[fromR] * INV_SHORT_MAX
                        val tDL = drumsBuf[toL] * INV_SHORT_MAX
                        val tDR = drumsBuf[toR] * INV_SHORT_MAX

                        val fBL = bassBuf[fromL] * INV_SHORT_MAX
                        val fBR = bassBuf[fromR] * INV_SHORT_MAX
                        val tBL = bassBuf[toL] * INV_SHORT_MAX
                        val tBR = bassBuf[toR] * INV_SHORT_MAX

                        val fVL = vocalsBuf[fromL] * INV_SHORT_MAX
                        val fVR = vocalsBuf[fromR] * INV_SHORT_MAX
                        val tVL = vocalsBuf[toL] * INV_SHORT_MAX
                        val tVR = vocalsBuf[toR] * INV_SHORT_MAX

                        val fOL = otherBuf[fromL] * INV_SHORT_MAX
                        val fOR = otherBuf[fromR] * INV_SHORT_MAX
                        val tOL = otherBuf[toL] * INV_SHORT_MAX
                        val tOR = otherBuf[toR] * INV_SHORT_MAX

                        // Softly low-pass outgoing melody so it tucks cleanly under incoming groove
                        outOtherLpL += outOtherLpAlpha * (fOL - outOtherLpL)
                        outOtherLpR += outOtherLpAlpha * (fOR - outOtherLpR)
                        val softOutOL = fOL + ((outOtherLpL - fOL) * progress)
                        val softOutOR = fOR + ((outOtherLpR - fOR) * progress)

                        if (xfIsDropSnap) {
                            // Crisp Landing Drop Wash: incoming drums+bass punch immediately (0..22%),
                            // outgoing melody/vocals wash smoothly out with light echo tail
                            val punchIn = sin(((progress / 0.22f).coerceIn(0f, 1f)) * HALF_PI)
                            val oldOut = cos(((progress / 0.70f).coerceIn(0f, 1f)) * HALF_PI)
                            val melIn = sin((((progress - 0.08f) / 0.45f).coerceIn(0f, 1f)) * HALF_PI)

                            rawDL = (fDL * oldOut * 0.35f) + (tDL * punchIn)
                            rawDR = (fDR * oldOut * 0.35f) + (tDR * punchIn)
                            rawBL = (fBL * oldOut * 0.30f) + (tBL * punchIn)
                            rawBR = (fBR * oldOut * 0.30f) + (tBR * punchIn)
                            rawVL = (fVL * oldOut * 0.55f) + (tVL * melIn)
                            rawVR = (fVR * oldOut * 0.55f) + (tVR * melIn)
                            rawOL = (softOutOL * oldOut) + (tOL * melIn)
                            rawOR = (softOutOR * oldOut) + (tOR * melIn)

                            val echoAmt = (1f - progress) * 0.30f
                            transitionEchoSendL = (fVL + fOL) * echoAmt
                            transitionEchoSendR = (fVR + fOR) * echoAmt
                        } else {
                            // Pro 4-Beat Stem-Staggered DJ Crossfade:
                            // - Vocals: old fades out 0..42% (with silky echo-out), new enters 56..100%
                            // - Bass: clean DJ bass-swap at midpoint 42..58% (zero muddy double-bass)
                            // - Drums: beat-locked equal-power blend across 22..78%
                            // - Other: lush full-length 0..100% harmonic glide
                            val vOut = cos(((progress / 0.42f).coerceIn(0f, 1f)) * HALF_PI)
                            val vIn = sin((((progress - 0.56f) / 0.44f).coerceIn(0f, 1f)) * HALF_PI)

                            val bPhase = ((progress - 0.42f) / 0.16f).coerceIn(0f, 1f)
                            val bOut = cos(bPhase * HALF_PI)
                            val bIn = sin(bPhase * HALF_PI)

                            val dPhase = ((progress - 0.22f) / 0.56f).coerceIn(0f, 1f)
                            val dOut = cos(dPhase * HALF_PI)
                            val dIn = sin(dPhase * HALF_PI)

                            val oOut = cos(progress * HALF_PI)
                            val oIn = sin(progress * HALF_PI)

                            rawDL = (fDL * dOut) + (tDL * dIn)
                            rawDR = (fDR * dOut) + (tDR * dIn)
                            rawBL = (fBL * bOut) + (tBL * bIn)
                            rawBR = (fBR * bOut) + (tBR * bIn)
                            rawVL = (fVL * vOut) + (tVL * vIn)
                            rawVR = (fVR * vOut) + (tVR * vIn)
                            rawOL = (softOutOL * oOut) + (tOL * oIn)
                            rawOR = (softOutOR * oOut) + (tOR * oIn)

                            // Gentle vocal echo-out during first half of crossfade so old phrase floats away
                            val echoEnv = sin((((progress / 0.55f).coerceIn(0f, 1f)) * PI).toFloat()) * 0.35f
                            transitionEchoSendL = fVL * echoEnv
                            transitionEchoSendR = fVR * echoEnv
                        }

                        xfFromCursor++
                        if (xfFromCursor >= framesTotal) xfFromCursor = 0
                        xfToCursor++
                        if (xfToCursor >= framesTotal) xfToCursor = 0
                        xfStep++
                        frameCursor = xfToCursor
                        if (xfStep >= xfTotal) {
                            xfActive = false
                            xfIsDropSnap = false
                        }
                    }

                    if (transitionTailFrames > 0) {
                        transitionTailFrames--
                    }

                    // Per-sample parameter smoothing
                    curDrums += (tgtDrums - curDrums) * smoothCoeff
                    curBass += (tgtBass - curBass) * smoothCoeff
                    curVocals += (tgtVocals - curVocals) * smoothCoeff
                    curOther += (tgtOther - curOther) * smoothCoeff
                    curPan += (tgtPan - curPan) * smoothCoeff
                    curBermPressure += (tgtBermPressure - curBermPressure) * smoothCoeff
                    curWidth += (tgtWidth - curWidth) * smoothCoeff
                    curTension += (tgtTension - curTension) * smoothCoeff
                    curSpeedIntensity += (tgtSpeedIntensity - curSpeedIntensity) * smoothCoeff
                    curDropPunch += (tgtDropPunch - curDropPunch) * 0.01f
                    curReverb += (tgtReverb - curReverb) * smoothCoeff

                    // 1. Stem mixing + Progressive Real-Drum Tension Beat (40% -> 100% speed, 100% rhythm-locked, 0% noise!)
                    //    + Landing Drop transient punch
                    val speedDrive = ((curSpeedIntensity - 0.38f) / 0.62f).coerceIn(0f, 1f)

                    // Transient shaper on the song's REAL drums: makes every kick & snare snap harder as speed climbs
                    val drumAbs = (abs(rawDL) + abs(rawDR)) * 0.5f
                    drumFastEnv += drumFastEnvAlpha * (drumAbs - drumFastEnv)
                    drumSlowEnv += drumSlowEnvAlpha * (drumAbs - drumSlowEnv)
                    val drumTransient = (drumFastEnv - drumSlowEnv).coerceIn(0f, 0.5f)
                    val speedDrumBoost = 1f + (speedDrive * 0.42f) + (speedDrive * drumTransient * 1.45f)
                    val speedBassBoost = 1f + (speedDrive * 0.25f)

                    val punchGain = 1f + (curDropPunch * 0.45f)
                    var dL = rawDL * curDrums * punchGain * speedDrumBoost
                    var dR = rawDR * curDrums * punchGain * speedDrumBoost

                    // Progressive warm sub-bass weight on real drums (< 145 Hz) for unmistakable high-speed drive
                    drumSubLpL += drumSubAlpha * (dL - drumSubLpL)
                    drumSubLpR += drumSubAlpha * (dR - drumSubLpR)
                    if (speedDrive > 0.01f) {
                        val subBoost = speedDrive * 0.50f
                        dL += drumSubLpL * subBoost
                        dR += drumSubLpR * subBoost
                    }

                    val bL = rawBL * curBass * punchGain * speedBassBoost
                    val bR = rawBR * curBass * punchGain * speedBassBoost
                    val vL = rawVL * curVocals
                    val vR = rawVR * curVocals
                    val oL = rawOL * curOther
                    val oR = rawOR * curOther

                    // 2. 2-pole Low-Pass on melody + vocals
                    val melL = oL + vL
                    val melR = oR + vR
                    val filtL: Float
                    val filtR: Float
                    if (lpAlpha >= 0.999f) {
                        lp1L = melL
                        lp2L = melL
                        lp1R = melR
                        lp2R = melR
                        filtL = melL
                        filtR = melR
                    } else {
                        lp1L += lpAlpha * (melL - lp1L)
                        lp2L += lpAlpha * (lp1L - lp2L)
                        lp1R += lpAlpha * (melR - lp1R)
                        lp2R += lpAlpha * (lp1R - lp2R)
                        filtL = lp2L
                        filtR = lp2R
                    }

                    var mixL = dL + bL + filtL
                    var mixR = dR + bR + filtR

                    // 3. 2-pole High-Pass on full mix (weightless Airtime)
                    if (hpfActive) {
                        val y1L = hpAlpha * ((hp1PrevOutL + mixL) - hp1PrevInL)
                        hp1PrevInL = mixL
                        hp1PrevOutL = y1L
                        val y2L = hpAlpha * ((hp2PrevOutL + y1L) - hp2PrevInL)
                        hp2PrevInL = y1L
                        hp2PrevOutL = y2L
                        mixL = y2L

                        val y1R = hpAlpha * ((hp1PrevOutR + mixR) - hp1PrevInR)
                        hp1PrevInR = mixR
                        hp1PrevOutR = y1R
                        val y2R = hpAlpha * ((hp2PrevOutR + y1R) - hp2PrevInR)
                        hp2PrevInR = y1R
                        hp2PrevOutR = y2R
                        mixR = y2R
                    } else {
                        hp1PrevInL = mixL
                        hp1PrevOutL = mixL
                        hp2PrevInL = mixL
                        hp2PrevOutL = mixL
                        hp1PrevInR = mixR
                        hp1PrevOutR = mixR
                        hp2PrevInR = mixR
                        hp2PrevOutR = mixR
                    }

                    // 4. Speed / Takeoff Tension Exciter
                    excLpL += exciterSplitAlpha * (mixL - excLpL)
                    excLpR += exciterSplitAlpha * (mixR - excLpR)
                    if (curTension > 0.02f) {
                        val highBoost = curTension * 0.34f
                        mixL += (mixL - excLpL) * highBoost
                        mixR += (mixR - excLpR) * highBoost
                        val drive = 1f + (curTension * 0.28f)
                        mixL *= drive
                        mixR *= drive
                    }

                    // 5. Unconditionally stable Stereo Hall Reverb (Airtime cloud + DJ vocal echo-out)
                    if (reverbActive) {
                        val reverbInL = (mixL * curReverb) + transitionEchoSendL
                        val reverbInR = (mixR * curReverb) + transitionEchoSendR
                        val wetL = reverb.processLeft(reverbInL)
                        val wetR = reverb.processRight(reverbInR)
                        val dryKeep = 1f - (curReverb * 0.58f)
                        val tailGain = if (curReverb > 0.02f) 1.10f else 0.70f
                        mixL = (mixL * dryKeep) + (wetL * tailGain)
                        mixR = (mixR * dryKeep) + (wetR * tailGain)
                    }

                    // 6. Mid/Side Stereo Width
                    val mid = (mixL + mixR) * 0.5f
                    val side = (mixL - mixR) * 0.5f
                    mixL = mid + (side * curWidth)
                    mixR = mid - (side * curWidth)

                    // 7. Psychoacoustic Berm G-Force Pressure (Haas + Head-Shadow LPF + Warm Push + 75:25 Pan)
                    shadowLpL += shadowAlpha * (mixL - shadowLpL)
                    shadowLpR += shadowAlpha * (mixR - shadowLpR)
                    warmLpL += bermWarmthAlpha * (mixL - warmLpL)
                    warmLpR += bermWarmthAlpha * (mixR - warmLpR)

                    val panAbs = (abs(curPan) / 0.5f).coerceIn(0f, 1f)
                    val haasDelay = panAbs * maxHaasSamples

                    if (curPan > 0.01f) {
                        val shadowedL = mixL + ((shadowLpL - mixL) * curBermPressure * 0.85f)
                        mixL = haasLeft.process(shadowedL, haasDelay)
                        mixR = haasRight.process(mixR + (warmLpR * curBermPressure * 0.32f), 0f)
                    } else if (curPan < -0.01f) {
                        val shadowedR = mixR + ((shadowLpR - mixR) * curBermPressure * 0.85f)
                        mixL = haasLeft.process(mixL + (warmLpL * curBermPressure * 0.32f), 0f)
                        mixR = haasRight.process(shadowedR, haasDelay)
                    } else {
                        mixL = haasLeft.process(mixL, 0f)
                        mixR = haasRight.process(mixR, 0f)
                    }

                    val leftGain = (1f - curPan).coerceIn(0.50f, 1.50f)
                    val rightGain = (1f + curPan).coerceIn(0.50f, 1.50f)
                    mixL *= leftGain
                    mixR *= rightGain

                    // 8. Optional Clean Zero-Noise 808 Sub-Boom on Landing Drop
                    if (synthFxEnabled) {
                        fxSynth.processSample(ridePhase = mix.ridePhase)
                        mixL += fxSynth.outLeft
                        mixR += fxSynth.outRight
                    }

                    outChunk[i * 2] = floatToPcm16(softLimit(mixL))
                    outChunk[(i * 2) + 1] = floatToPcm16(softLimit(mixR))
                }

                audioTrack.write(outChunk, 0, outChunk.size, AudioTrack.WRITE_BLOCKING)

                if (reachedTrackEnd) {
                    val currentIdx = availableTracks.indexOfFirst { it.id == _uiState.value.selectedTrackId }
                    val nextTrack = if ((currentIdx >= 0) && ((currentIdx + 1) < availableTracks.size)) {
                        availableTracks[currentIdx + 1]
                    } else {
                        null
                    }
                    if (nextTrack != null) {
                        isPlayingRequested = false
                        trackIsPlaying = false
                        runCatching { audioTrack.pause() }
                        runCatching { audioTrack.flush() }
                        Thread({ loadTrackAsync(nextTrack, autoPlay = true) }, "AutoAdvanceThread").start()
                        break
                    } else {
                        isPlayingRequested = false
                        trackIsPlaying = false
                        runCatching { audioTrack.pause() }
                        runCatching { audioTrack.flush() }
                        sectionScheduler?.reset()
                        updatePositionUi(0, playing = false, transitioning = false)
                        continue
                    }
                }

                if ((nowMs - lastUiUpdateMs) >= 100L) {
                    lastUiUpdateMs = nowMs
                    updatePositionUi(frameCursor, playing = true, transitioning = xfActive)
                }
            }
        } finally {
            runCatching { audioTrack.pause() }
            runCatching { audioTrack.flush() }
            audioTrack.release()
        }
    }

    private fun updatePositionUi(frameCursor: Int, playing: Boolean, transitioning: Boolean) {
        val posMs = (frameCursor.toLong() * 1000L) / sampleRate.toLong()
        val currentSection = structureMap?.sectionAt(frameCursor)
        _uiState.value = _uiState.value.copy(
            isPlaying = playing,
            positionMs = posMs,
            activeSectionIndex = currentSection?.index ?: 0,
            activeZone = currentSection?.zone,
            isDjTransitioning = transitioning,
            remixJumpCount = remixJumpCount,
        )
    }

    private fun onePoleLowPassAlpha(cutoffHz: Float, sampleRate: Int): Float {
        val omega = ((2.0 * PI * cutoffHz.toDouble()) / sampleRate.toDouble()).toFloat()
        return (omega / (1f + omega)).coerceIn(0.01f, 1.0f)
    }

    private fun onePoleHighPassAlpha(cutoffHz: Float, sampleRate: Int): Float {
        val omega = ((2.0 * PI * cutoffHz.toDouble()) / sampleRate.toDouble()).toFloat()
        return (1f / (1f + omega)).coerceIn(0.05f, 0.999f)
    }

    private fun softLimit(sample: Float): Float {
        val a = abs(sample)
        return if (a <= 0.82f) {
            sample
        } else {
            sign(sample) * (0.82f + (0.18f * tanh(((a - 0.82f) / 0.18f).toDouble()).toFloat()))
        }
    }

    private fun floatToPcm16(sample: Float): Short =
        (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()

    private companion object {
        const val PREFS_NAME = "sound_of_sport_prefs"
        const val KEY_LAST_TRACK_ID = "last_selected_track_id"
        const val KEY_LOOP_ENABLED = "loop_playback_enabled"
        const val CHUNK_FRAMES = 512
        const val INV_SHORT_MAX = 1f / 32768f
        const val HALF_PI = (PI / 2.0).toFloat()
        const val SPEED_HYSTERESIS = 0.008f
        const val MIN_SPEED_UPDATE_INTERVAL_MS = 90L
    }
}

private class HaasMicroDelay {
    private val buffer = FloatArray(64)
    private var writeIdx = 0

    fun process(input: Float, delaySamples: Float): Float {
        buffer[writeIdx] = input
        val out = if (delaySamples <= 0.05f) {
            input
        } else {
            val clamped = delaySamples.coerceIn(0f, 60f)
            val intPart = clamped.toInt()
            val frac = clamped - intPart
            val idx0 = (writeIdx - intPart) and 63
            val idx1 = (idx0 - 1) and 63
            buffer[idx0] + ((buffer[idx1] - buffer[idx0]) * frac)
        }
        writeIdx = (writeIdx + 1) and 63
        return out
    }

    fun clear() {
        buffer.fill(0f)
        writeIdx = 0
    }
}

/**
 * Unconditionally stable, zero-allocation stereo Hall Reverb:
 * - 4 parallel damped comb filters (feedback strictly < 0.85, zero inter-channel feedback loop!)
 * - 3 unity-gain Schroeder all-pass diffusers (|H(e^jw)| == 1.0 at all frequencies, zero ringing!)
 */
internal class StereoHallReverb(sampleRate: Int) {

    private val scale = (sampleRate / 44_100f) * 1.45f

    private val combsL = arrayOf(
        CombFilter((1116 * scale).toInt(), feedback = 0.83f, damp = 0.42f),
        CombFilter((1188 * scale).toInt(), feedback = 0.82f, damp = 0.42f),
        CombFilter((1277 * scale).toInt(), feedback = 0.84f, damp = 0.45f),
        CombFilter((1356 * scale).toInt(), feedback = 0.81f, damp = 0.45f),
    )
    private val combsR = arrayOf(
        CombFilter(((1116 + 41) * scale).toInt(), feedback = 0.83f, damp = 0.42f),
        CombFilter(((1188 + 41) * scale).toInt(), feedback = 0.82f, damp = 0.42f),
        CombFilter(((1277 + 41) * scale).toInt(), feedback = 0.84f, damp = 0.45f),
        CombFilter(((1356 + 41) * scale).toInt(), feedback = 0.81f, damp = 0.45f),
    )
    private val allpassL = arrayOf(
        UnityAllPassFilter((556 * scale).toInt(), gain = 0.5f),
        UnityAllPassFilter((441 * scale).toInt(), gain = 0.5f),
        UnityAllPassFilter((341 * scale).toInt(), gain = 0.45f),
    )
    private val allpassR = arrayOf(
        UnityAllPassFilter(((556 + 31) * scale).toInt(), gain = 0.5f),
        UnityAllPassFilter(((441 + 31) * scale).toInt(), gain = 0.5f),
        UnityAllPassFilter(((341 + 31) * scale).toInt(), gain = 0.45f),
    )

    fun processLeft(input: Float): Float {
        val fed = input * INPUT_GAIN
        var acc = 0f
        for (c in combsL) acc += c.process(fed)
        var out = acc * 0.5f
        for (a in allpassL) out = a.process(out)
        return out
    }

    fun processRight(input: Float): Float {
        val fed = input * INPUT_GAIN
        var acc = 0f
        for (c in combsR) acc += c.process(fed)
        var out = acc * 0.5f
        for (a in allpassR) out = a.process(out)
        return out
    }

    fun dampTail(factor: Float) {
        combsL.forEach { it.scaleState(factor) }
        combsR.forEach { it.scaleState(factor) }
    }

    fun clear() {
        combsL.forEach { it.clear() }
        combsR.forEach { it.clear() }
        allpassL.forEach { it.clear() }
        allpassR.forEach { it.clear() }
    }

    private class CombFilter(size: Int, private val feedback: Float, private val damp: Float) {
        private val buffer = FloatArray(size.coerceAtLeast(16))
        private var index = 0
        private var filterStore = 0f

        fun process(input: Float): Float {
            val output = buffer[index]
            filterStore = (output * (1f - damp)) + (filterStore * damp)
            buffer[index] = input + (filterStore * feedback)
            index++
            if (index >= buffer.size) index = 0
            return output
        }

        fun scaleState(factor: Float) {
            for (i in buffer.indices) {
                buffer[i] *= factor
            }
            filterStore *= factor
        }

        fun clear() {
            buffer.fill(0f)
            filterStore = 0f
            index = 0
        }
    }

    private class UnityAllPassFilter(size: Int, private val gain: Float) {
        private val buffer = FloatArray(size.coerceAtLeast(16))
        private var index = 0

        fun process(input: Float): Float {
            val delayed = buffer[index]
            val v = input - (gain * delayed)
            val output = (gain * v) + delayed
            buffer[index] = v
            index++
            if (index >= buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
            index = 0
        }
    }

    private companion object {
        const val INPUT_GAIN = 0.22f
    }
}
