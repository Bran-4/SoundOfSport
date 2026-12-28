package com.example.soundofsport.service

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.example.soundofsport.audio.AudioPlayerUiState
import com.example.soundofsport.audio.SyncedStemAudioEngine
import com.example.soundofsport.engine.ManualSimulatorState
import com.example.soundofsport.engine.ManualTrailSimulator
import com.example.soundofsport.engine.model.AudioMixState
import com.example.soundofsport.engine.model.PlaybackStructureMode
import com.example.soundofsport.engine.model.TrailEngineOutput
import com.example.soundofsport.sensors.AndroidSensorSource
import com.example.soundofsport.ui.AudioControlMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * Process-scoped session controller shared between MainActivity and TrailPlaybackService.
 * Keeps sensors, TrailEngineCoordinator, and SyncedStemAudioEngine seamlessly wired even when
 * the screen turns off in a pocket/backpack while TrailPlaybackService runs in the foreground.
 */
class TrailSessionManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val sensorSource = AndroidSensorSource(appContext)
    private val audioEngine = SyncedStemAudioEngine(appContext)
    private val manualSimulator = ManualTrailSimulator()

    val sensorState: StateFlow<TrailEngineOutput> = sensorSource.state
    val audioState: StateFlow<AudioPlayerUiState> = audioEngine.uiState

    private val _controlMode = MutableStateFlow(AudioControlMode.MANUAL)
    val controlMode: StateFlow<AudioControlMode> = _controlMode.asStateFlow()

    private val _isListeningEnabled = MutableStateFlow(true)
    val isListeningEnabled: StateFlow<Boolean> = _isListeningEnabled.asStateFlow()

    private val _manualState = MutableStateFlow(ManualSimulatorState())
    val manualState: StateFlow<ManualSimulatorState> = _manualState.asStateFlow()

    private val _isBackgroundServiceRunning = MutableStateFlow(false)
    val isBackgroundServiceRunning: StateFlow<Boolean> = _isBackgroundServiceRunning.asStateFlow()

    private var isUiInForeground = false
    private var manualTickJob: Job? = null

    val effectiveMix: StateFlow<AudioMixState> = combine(
        _controlMode,
        sensorState,
        _manualState,
    ) { mode, sensors, manual ->
        when (mode) {
            AudioControlMode.SENSORS -> sensors.audioMix
            AudioControlMode.MANUAL -> manual.audioMix
        }
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = AudioMixState(),
    )

    init {
        // Continuously pipe effectiveMix into the PCM audio engine regardless of UI visibility
        scope.launch {
            effectiveMix.collect { mix ->
                audioEngine.applyMix(mix)
            }
        }
        startManualTickerIfNeeded()
    }

    fun onUiForegroundChanged(inForeground: Boolean) {
        isUiInForeground = inForeground
        updateSensorRegistration()
    }

    internal fun onServiceRunningChanged(running: Boolean) {
        _isBackgroundServiceRunning.value = running
        updateSensorRegistration()
    }

    fun toggleListening() {
        _isListeningEnabled.value = !_isListeningEnabled.value
        updateSensorRegistration()
    }

    fun resetPeaks() {
        sensorSource.resetPeaks()
    }

    fun playPlayback() {
        if (!audioState.value.hasAllStems) return
        TrailPlaybackService.start(appContext)
        audioEngine.play()
        updateSensorRegistration()
    }

    fun togglePlayPause() {
        val current = audioState.value
        if (!current.hasAllStems) return

        val willPlay = !current.isPlaying
        if (willPlay) {
            TrailPlaybackService.start(appContext)
        }
        audioEngine.togglePlayPause()
        if (willPlay) {
            updateSensorRegistration()
        }
    }

    fun pausePlayback() {
        audioEngine.pause()
        updateSensorRegistration()
    }

    fun stopBackgroundSession() {
        audioEngine.pause()
        TrailPlaybackService.stop(appContext)
        updateSensorRegistration()
    }

    fun restartAudio() {
        audioEngine.restart()
    }

    fun selectTrack(trackId: String, autoPlay: Boolean = false) {
        if (autoPlay && audioState.value.hasAllStems) {
            TrailPlaybackService.start(appContext)
        }
        audioEngine.selectTrack(trackId, autoPlay = autoPlay)
        if (autoPlay) {
            updateSensorRegistration()
        }
    }

    fun skipToNext() {
        val shouldPlay = audioState.value.isPlaying
        if (shouldPlay) {
            TrailPlaybackService.start(appContext)
        }
        audioEngine.skipToNext(autoPlay = shouldPlay)
    }

    fun skipToPrevious() {
        val shouldPlay = audioState.value.isPlaying
        if (shouldPlay) {
            TrailPlaybackService.start(appContext)
        }
        audioEngine.skipToPrevious(autoPlay = shouldPlay)
    }

    fun importAudioUri(uri: Uri) {
        audioEngine.importAudioUri(uri)
    }

    fun deleteTrack(trackId: String) {
        audioEngine.deleteTrack(trackId)
    }

    fun setStructureMode(mode: PlaybackStructureMode) {
        audioEngine.setStructureMode(mode)
    }

    fun setSynthFxEnabled(enabled: Boolean) {
        audioEngine.setSynthFxEnabled(enabled)
    }

    fun setLoopEnabled(enabled: Boolean) {
        audioEngine.setLoopEnabled(enabled)
    }

    fun jumpToSection(sectionIndex: Int) {
        audioEngine.jumpToSection(sectionIndex)
    }

    fun seekToPositionFraction(fraction: Float) {
        audioEngine.seekToPositionFraction(fraction)
    }

    fun setControlMode(mode: AudioControlMode) {
        _controlMode.value = mode
        startManualTickerIfNeeded()
        updateSensorRegistration()
    }

    fun setManualGForce(value: Float) {
        manualSimulator.setGForce(value)
        _manualState.value = manualSimulator.tick(SystemClock.elapsedRealtime())
    }

    fun setManualAccelerating(pressed: Boolean) {
        manualSimulator.setAccelerating(pressed)
        _manualState.value = manualSimulator.tick(SystemClock.elapsedRealtime())
    }

    fun setManualBraking(pressed: Boolean) {
        manualSimulator.setBraking(pressed)
        _manualState.value = manualSimulator.tick(SystemClock.elapsedRealtime())
    }

    fun onManualJumpPress() {
        manualSimulator.onJumpButtonPress(SystemClock.elapsedRealtime())
        _manualState.value = manualSimulator.tick(SystemClock.elapsedRealtime())
    }

    fun onManualJumpRelease() {
        manualSimulator.onJumpButtonRelease(SystemClock.elapsedRealtime())
        _manualState.value = manualSimulator.tick(SystemClock.elapsedRealtime())
    }

    fun activeTrackTitle(): String {
        val state = audioState.value
        return state.availableTracks
            .firstOrNull { it.id == state.selectedTrackId }
            ?.title
            ?: "Sound of Sport"
    }

    private fun updateSensorRegistration() {
        val shouldListen = _isListeningEnabled.value &&
            (isUiInForeground || _isBackgroundServiceRunning.value)
        if (shouldListen) {
            sensorSource.start()
        } else {
            sensorSource.stop()
        }
    }

    private fun startManualTickerIfNeeded() {
        if (_controlMode.value == AudioControlMode.MANUAL) {
            if (manualTickJob?.isActive == true) return
            manualTickJob = scope.launch {
                while (_controlMode.value == AudioControlMode.MANUAL) {
                    _manualState.value = manualSimulator.tick(SystemClock.elapsedRealtime())
                    delay(20.milliseconds)
                }
            }
        } else {
            manualTickJob?.cancel()
            manualTickJob = null
        }
    }

    companion object {
        @Volatile
        private var instance: TrailSessionManager? = null

        fun getInstance(context: Context): TrailSessionManager =
            instance ?: synchronized(this) {
                instance ?: TrailSessionManager(context.applicationContext).also { instance = it }
            }
    }
}
