package com.example.soundofsport

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.soundofsport.service.TrailSessionManager
import com.example.soundofsport.ui.SoundOfSportScreen
import com.example.soundofsport.ui.theme.SoundOfSportTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            SoundOfSportTheme {
                val session = remember { TrailSessionManager.getInstance(applicationContext) }

                val sensorState by session.sensorState.collectAsState()
                val audioState by session.audioState.collectAsState()
                val controlMode by session.controlMode.collectAsState()
                val effectiveMix by session.effectiveMix.collectAsState()
                val manualState by session.manualState.collectAsState()
                val isListeningEnabled by session.isListeningEnabled.collectAsState()
                val isBackgroundServiceRunning by session.isBackgroundServiceRunning.collectAsState()

                val lifecycleOwner = LocalLifecycleOwner.current

                // Request POST_NOTIFICATIONS on Android 13+ so background controls show in notification shade
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { _ -> }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            applicationContext,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                // System audio file picker (no storage permissions needed via OpenDocument)
                val pickAudioLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) {
                        session.importAudioUri(uri)
                    }
                }

                // Notify session manager when UI enters/leaves foreground (service keeps running if active!)
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> session.onUiForegroundChanged(true)
                            Lifecycle.Event.ON_PAUSE -> session.onUiForegroundChanged(false)
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        session.onUiForegroundChanged(true)
                    }
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        session.onUiForegroundChanged(false)
                    }
                }

                SoundOfSportScreen(
                    output = sensorState,
                    audioState = audioState,
                    controlMode = controlMode,
                    effectiveMix = effectiveMix,
                    manualState = manualState,
                    isListening = isListeningEnabled,
                    isBackgroundServiceRunning = isBackgroundServiceRunning,
                    onToggleListening = { session.toggleListening() },
                    onResetPeaks = { session.resetPeaks() },
                    onStopBackgroundService = { session.stopBackgroundSession() },
                    onTogglePlayPause = { session.togglePlayPause() },
                    onRestartAudio = { session.restartAudio() },
                    onSkipNext = { session.skipToNext() },
                    onSkipPrevious = { session.skipToPrevious() },
                    onSelectTrack = { trackId, autoPlay -> session.selectTrack(trackId, autoPlay) },
                    onAddTrackClick = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                    onDeleteTrack = { trackId -> session.deleteTrack(trackId) },
                    onStructureModeChange = { mode -> session.setStructureMode(mode) },
                    onLoopToggle = { enabled -> session.setLoopEnabled(enabled) },
                    onSynthFxToggle = { enabled -> session.setSynthFxEnabled(enabled) },
                    onSeekPositionFraction = { fraction -> session.seekToPositionFraction(fraction) },
                    onControlModeChange = { mode -> session.setControlMode(mode) },
                    onManualGForceChange = { value -> session.setManualGForce(value) },
                    onManualAccelerateChanged = { pressed -> session.setManualAccelerating(pressed) },
                    onManualBrakeChanged = { pressed -> session.setManualBraking(pressed) },
                    onManualJumpPress = { session.onManualJumpPress() },
                    onManualJumpRelease = { session.onManualJumpRelease() },
                )
            }
        }
    }
}
