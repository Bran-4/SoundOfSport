package com.example.soundofsport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.soundofsport.audio.AudioPlayerUiState
import com.example.soundofsport.audio.LibraryTrack
import com.example.soundofsport.audio.TrackSource
import com.example.soundofsport.engine.ManualJumpPhase
import com.example.soundofsport.engine.ManualSimulatorState
import com.example.soundofsport.engine.model.AudioMixState
import com.example.soundofsport.engine.model.GForceState
import com.example.soundofsport.engine.model.GravityState
import com.example.soundofsport.engine.model.PlaybackStructureMode
import com.example.soundofsport.engine.model.RhythmState
import com.example.soundofsport.engine.model.SensorAvailability
import com.example.soundofsport.engine.model.SensorSnapshot
import com.example.soundofsport.engine.model.SongSection
import com.example.soundofsport.engine.model.SongStructureMap
import com.example.soundofsport.engine.model.SongZoneType
import com.example.soundofsport.engine.model.TrailEngineOutput
import com.example.soundofsport.engine.model.TrailRidePhase
import com.example.soundofsport.engine.model.Vec3
import com.example.soundofsport.ui.theme.PhaseAirtimeCyan
import com.example.soundofsport.ui.theme.PhaseBermPurple
import com.example.soundofsport.ui.theme.PhaseBrakingAmber
import com.example.soundofsport.ui.theme.PhaseErrorRed
import com.example.soundofsport.ui.theme.SoundOfSportTheme
import com.example.soundofsport.ui.theme.SpotifyBlack
import com.example.soundofsport.ui.theme.SpotifyCard
import com.example.soundofsport.ui.theme.SpotifyCardElevated
import com.example.soundofsport.ui.theme.SpotifyGreen
import com.example.soundofsport.ui.theme.SpotifyGreenBright
import com.example.soundofsport.ui.theme.SpotifyGreenDark
import com.example.soundofsport.ui.theme.SpotifyOutline
import com.example.soundofsport.ui.theme.SpotifySurface
import com.example.soundofsport.ui.theme.SpotifyTextMuted
import com.example.soundofsport.ui.theme.SpotifyTextPrimary
import com.example.soundofsport.ui.theme.SpotifyTextSecondary
import com.example.soundofsport.ui.theme.ZoneDropRed
import com.example.soundofsport.ui.theme.ZoneFlowOrange
import kotlin.math.ln
import kotlin.math.roundToInt

enum class AudioControlMode {
    SENSORS,
    MANUAL,
}

private enum class AppTab(val label: String) {
    LIBRARY("Knižnica"),
    NOW_PLAYING("Prehrávač"),
    CONTROLS("Ovládanie"),
}

@Composable
fun SoundOfSportScreen(
    output: TrailEngineOutput,
    audioState: AudioPlayerUiState,
    controlMode: AudioControlMode,
    effectiveMix: AudioMixState,
    manualState: ManualSimulatorState,
    isListening: Boolean,
    isBackgroundServiceRunning: Boolean,
    onToggleListening: () -> Unit,
    onResetPeaks: () -> Unit,
    onStopBackgroundService: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onRestartAudio: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSelectTrack: (String, Boolean) -> Unit,
    onAddTrackClick: () -> Unit,
    onDeleteTrack: (String) -> Unit,
    onStructureModeChange: (PlaybackStructureMode) -> Unit,
    onLoopToggle: (Boolean) -> Unit,
    onSynthFxToggle: (Boolean) -> Unit,
    onSeekPositionFraction: (Float) -> Unit,
    onControlModeChange: (AudioControlMode) -> Unit,
    onManualGForceChange: (Float) -> Unit,
    onManualAccelerateChanged: (Boolean) -> Unit,
    onManualBrakeChanged: (Boolean) -> Unit,
    onManualJumpPress: () -> Unit,
    onManualJumpRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeTab by rememberSaveable { mutableStateOf(AppTab.LIBRARY) }
    var showModeSheet by remember { mutableStateOf(false) }
    var trackPendingDelete by remember { mutableStateOf<LibraryTrack?>(null) }

    val activeTrack = remember(audioState.availableTracks, audioState.selectedTrackId) {
        audioState.availableTracks.firstOrNull { it.id == audioState.selectedTrackId }
            ?: audioState.availableTracks.firstOrNull()
    }

    if (showModeSheet) {
        ModeAndSettingsSheet(
            controlMode = controlMode,
            audioState = audioState,
            isListening = isListening,
            isBackgroundServiceRunning = isBackgroundServiceRunning,
            onDismiss = { showModeSheet = false },
            onSelectControlMode = onControlModeChange,
            onStructureModeChange = onStructureModeChange,
            onLoopToggle = onLoopToggle,
            onSynthFxToggle = onSynthFxToggle,
            onToggleListening = onToggleListening,
            onStopBackgroundService = onStopBackgroundService,
            onOpenSimulatorTab = { activeTab = AppTab.CONTROLS },
        )
    }

    trackPendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { trackPendingDelete = null },
            containerColor = SpotifySurface,
            titleContentColor = SpotifyTextPrimary,
            textContentColor = SpotifyTextSecondary,
            title = { Text("Zmazať skladbu?") },
            text = {
                Text(
                    "Skladba „${pending.title}“ a jej 4 skonvertované stopy sa natrvalo vymažú z pamäte aplikácie.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteTrack(pending.id)
                        trackPendingDelete = null
                    },
                ) {
                    Text("Zmazať", color = ZoneDropRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { trackPendingDelete = null }) {
                    Text("Zrušiť", color = SpotifyTextSecondary)
                }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = SpotifyBlack,
        contentColor = SpotifyTextPrimary,
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                SpotifyBlack.copy(alpha = 0.94f),
                                SpotifyBlack,
                            ),
                        ),
                    ),
            ) {
                if (activeTab != AppTab.NOW_PLAYING && audioState.hasAllStems) {
                    SpotifyMiniPlayerBar(
                        track = activeTrack,
                        audioState = audioState,
                        ridePhase = effectiveMix.ridePhase,
                        onOpenNowPlaying = { activeTab = AppTab.NOW_PLAYING },
                        onTogglePlayPause = onTogglePlayPause,
                    )
                }

                SpotifyBottomNavBar(
                    activeTab = activeTab,
                    onSelectTab = { activeTab = it },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            when (activeTab) {
                AppTab.LIBRARY -> LibraryTabContent(
                    audioState = audioState,
                    controlMode = controlMode,
                    isBackgroundServiceRunning = isBackgroundServiceRunning,
                    onOpenModeMenu = { showModeSheet = true },
                    onAddTrackClick = onAddTrackClick,
                    onSelectTrackAndOpenPlayer = { track ->
                        val isSameTrack = track.id == audioState.selectedTrackId
                        if (!isSameTrack) {
                            onSelectTrack(track.id, true)
                        } else if (!audioState.isPlaying && audioState.isPrepared) {
                            onTogglePlayPause()
                        }
                        activeTab = AppTab.NOW_PLAYING
                    },
                    onDeleteTrackClick = { trackPendingDelete = it },
                )

                AppTab.NOW_PLAYING -> NowPlayingTabContent(
                    track = activeTrack,
                    audioState = audioState,
                    controlMode = controlMode,
                    effectiveMix = effectiveMix,
                    isBackgroundServiceRunning = isBackgroundServiceRunning,
                    onBackToLibrary = { activeTab = AppTab.LIBRARY },
                    onOpenModeMenu = { showModeSheet = true },
                    onOpenControlsTab = { activeTab = AppTab.CONTROLS },
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onRestartAudio = onRestartAudio,
                    onLoopToggle = onLoopToggle,
                    onStructureModeChange = onStructureModeChange,
                    onSynthFxToggle = onSynthFxToggle,
                    onSeekPositionFraction = onSeekPositionFraction,
                    onStopBackgroundService = onStopBackgroundService,
                )

                AppTab.CONTROLS -> ControlsAndTelemetryTabContent(
                    output = output,
                    audioState = audioState,
                    controlMode = controlMode,
                    effectiveMix = effectiveMix,
                    manualState = manualState,
                    isListening = isListening,
                    isBackgroundServiceRunning = isBackgroundServiceRunning,
                    onOpenModeMenu = { showModeSheet = true },
                    onControlModeChange = onControlModeChange,
                    onSeekPositionFraction = onSeekPositionFraction,
                    onToggleListening = onToggleListening,
                    onResetPeaks = onResetPeaks,
                    onStopBackgroundService = onStopBackgroundService,
                    onManualGForceChange = onManualGForceChange,
                    onManualAccelerateChanged = onManualAccelerateChanged,
                    onManualBrakeChanged = onManualBrakeChanged,
                    onManualJumpPress = onManualJumpPress,
                    onManualJumpRelease = onManualJumpRelease,
                )
            }
        }
    }
}

@Composable
private fun SpotifyBottomNavBar(
    activeTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0E0E0E))
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(color = SpotifyOutline.copy(alpha = 0.65f), thickness = 0.5.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTab.entries.forEach { tab ->
                val selected = tab == activeTab
                val tint = if (selected) SpotifyGreenBright else SpotifyTextSecondary
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectTab(tab) },
                ) {
                    when (tab) {
                        AppTab.LIBRARY -> LibraryGlyph(tint = tint, size = 21.dp)
                        AppTab.NOW_PLAYING -> WaveformGlyph(tint = tint, size = 21.dp)
                        AppTab.CONTROLS -> SlidersGlyph(tint = tint, size = 21.dp)
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = tint,
                    )
                }
            }
        }
    }
}

// =================================================================================================
// TAB 1: SPOTIFY-STYLE LIBRARY
// =================================================================================================

@Composable
private fun LibraryTabContent(
    audioState: AudioPlayerUiState,
    controlMode: AudioControlMode,
    isBackgroundServiceRunning: Boolean,
    onOpenModeMenu: () -> Unit,
    onAddTrackClick: () -> Unit,
    onSelectTrackAndOpenPlayer: (LibraryTrack) -> Unit,
    onDeleteTrackClick: (LibraryTrack) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF162C1E),
                        SpotifyBlack,
                        SpotifyBlack,
                    ),
                ),
            )
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Spotify-style Header + Mode Switcher Menu Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Sound of Sport",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = SpotifyTextPrimary,
                )
                Text(
                    text = "Tvoja trail knižnica · 4-stopové audio",
                    style = MaterialTheme.typography.labelMedium,
                    color = SpotifyTextSecondary,
                )
            }
            ModeMenuPill(
                controlMode = controlMode,
                isBackgroundServiceRunning = isBackgroundServiceRunning,
                onClick = onOpenModeMenu,
            )
        }

        // Action row: Spotify Green "+ Pridať MP3" pill + library summary
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onAddTrackClick,
                enabled = !audioState.isImporting,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SpotifyGreen,
                    contentColor = Color.Black,
                    disabledContainerColor = SpotifyGreenDark,
                    disabledContentColor = SpotifyTextSecondary,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) {
                PlusGlyph(tint = Color.Black, size = 16.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Pridať MP3",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Surface(
                color = SpotifyCard,
                shape = RoundedCornerShape(50),
            ) {
                Text(
                    text = "${audioState.availableTracks.size} skladieb · ${if (audioState.isLoopEnabled) "Loop ∞" else "Normálny"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotifyTextSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }

        // Live MP3 conversion progress banner
        if (audioState.isImporting) {
            Surface(
                color = SpotifyGreenDark.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SpotifyGreen.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = audioState.importStatusMessage ?: "Konvertujem MP3 na 4 stopy…",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SpotifyTextPrimary,
                    )
                    LinearProgressIndicator(
                        progress = { audioState.importProgress.coerceIn(0f, 1f) },
                        color = SpotifyGreenBright,
                        trackColor = SpotifyCard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                    )
                }
            }
        }

        // Missing stems or error alert
        if (!audioState.hasAllStems) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Chýbajú audio stopy v app/src/main/res/raw/:",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = audioState.missingStems.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        audioState.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Spotify Track Rows
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "SKLADBY",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = SpotifyTextSecondary,
                modifier = Modifier.padding(start = 4.dp),
            )

            audioState.availableTracks.forEach { track ->
                val isSelected = track.id == audioState.selectedTrackId
                SpotifyTrackRow(
                    track = track,
                    isSelected = isSelected,
                    isPlaying = isSelected && audioState.isPlaying,
                    isPreparing = isSelected && audioState.isPreparing,
                    bpm = if (isSelected) audioState.structureMap?.bpm else null,
                    onClick = { onSelectTrackAndOpenPlayer(track) },
                    onDeleteClick = { onDeleteTrackClick(track) },
                )
            }
        }

        Text(
            text = "Ťuknutím na skladbu otvoríš prehrávač s farebnou líniou (zelená · oranžová · červená). Posledné 3 skladby a ich BPM mapa ostávajú v cache.",
            style = MaterialTheme.typography.labelSmall,
            color = SpotifyTextMuted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SpotifyTrackRow(
    track: LibraryTrack,
    isSelected: Boolean,
    isPlaying: Boolean,
    isPreparing: Boolean,
    bpm: Float?,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    Surface(
        color = if (isSelected) SpotifyCardElevated else SpotifySurface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) {
                    Modifier.border(
                        1.dp,
                        SpotifyGreen.copy(alpha = 0.45f),
                        RoundedCornerShape(12.dp),
                    )
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TrackArtworkTile(
                track = track,
                isPlaying = isPlaying,
                isSelected = isSelected,
                size = 54.dp,
                cornerRadius = 8.dp,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isSelected) SpotifyGreenBright else SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val metaParts = buildList {
                    add(if (track.isBuiltIn) "Vstavaná" else formatFileSizeMb(track.sizeBytes))
                    add(track.separatorTag)
                    if (isPreparing) {
                        add("Načítavam…")
                    } else if (bpm != null) {
                        add("${formatDecimal1(bpm)} BPM")
                    }
                }
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotifyTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (track.isBuiltIn) {
                Surface(
                    color = SpotifyCard,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = "STOCK",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = SpotifyTextSecondary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDeleteClick),
                ) {
                    TrashGlyph(tint = SpotifyTextSecondary, size = 19.dp)
                }
            }
        }
    }
}

// =================================================================================================
// TAB 2: SPOTIFY-STYLE NOW PLAYING SCREEN
// =================================================================================================

@Composable
private fun NowPlayingTabContent(
    track: LibraryTrack?,
    audioState: AudioPlayerUiState,
    controlMode: AudioControlMode,
    effectiveMix: AudioMixState,
    isBackgroundServiceRunning: Boolean,
    onBackToLibrary: () -> Unit,
    onOpenModeMenu: () -> Unit,
    onOpenControlsTab: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onRestartAudio: () -> Unit,
    onLoopToggle: (Boolean) -> Unit,
    onStructureModeChange: (PlaybackStructureMode) -> Unit,
    onSynthFxToggle: (Boolean) -> Unit,
    onSeekPositionFraction: (Float) -> Unit,
    onStopBackgroundService: () -> Unit,
) {
    val phaseAccent = phaseAccentColor(effectiveMix.ridePhase)
    val zoneAccent = zoneColorFor(audioState.activeZone)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        phaseAccent.copy(alpha = 0.28f),
                        zoneAccent.copy(alpha = 0.12f),
                        SpotifyBlack,
                        SpotifyBlack,
                    ),
                ),
            )
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Top Bar: Back chevron, Now Playing label, Mode Switcher Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(SpotifyCard.copy(alpha = 0.7f))
                    .clickable(onClick = onBackToLibrary),
            ) {
                ChevronDownGlyph(tint = SpotifyTextPrimary, size = 20.dp)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "PREHRÁVA SA",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = SpotifyTextSecondary,
                )
                Text(
                    text = if (audioState.structureMode == PlaybackStructureMode.DYNAMIC_REMIX) {
                        "Dynamic Remix"
                    } else {
                        "Lineárny režim"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = zoneAccent,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            ModeMenuPill(
                controlMode = controlMode,
                isBackgroundServiceRunning = isBackgroundServiceRunning,
                onClick = onOpenModeMenu,
            )
        }

        // Dynamic Ride Cover & Live 4-Stem Visualizer Card
        Surface(
            color = SpotifySurface.copy(alpha = 0.88f),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.5.dp,
                    color = phaseAccent.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(20.dp),
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackArtworkTile(
                        track = track,
                        isPlaying = audioState.isPlaying,
                        isSelected = true,
                        size = 86.dp,
                        cornerRadius = 14.dp,
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            color = phaseAccent.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                text = ridePhaseLabel(effectiveMix.ridePhase),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = phaseAccent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }

                        val tempoPct = (effectiveMix.tempoMultiplier - 1f) * 100f
                        Text(
                            text = "Tempo ${formatDecimal2(effectiveMix.tempoMultiplier)}x (${formatSigned1(tempoPct)} %)",
                            style = MaterialTheme.typography.labelMedium,
                            color = SpotifyTextPrimary,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text(
                            text = "Reverb ${(effectiveMix.reverbMix * 100f).roundToInt()} % · Pan ${formatSigned2(effectiveMix.stereoPan)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SpotifyTextSecondary,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }

                // Live 4-Stem Mini Equalizer Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MiniStemMeter("DRUMS", effectiveMix.drumsVolume, ZoneDropRed, Modifier.weight(1f))
                    MiniStemMeter("BASS", effectiveMix.bassVolume, ZoneFlowOrange, Modifier.weight(1f))
                    MiniStemMeter("VOCALS", effectiveMix.vocalsVolume, SpotifyGreenBright, Modifier.weight(1f))
                    MiniStemMeter("OTHER", effectiveMix.otherVolume, PhaseAirtimeCyan, Modifier.weight(1f))
                }
            }
        }

        // Spotify Left-Aligned Track Title & Status
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = track?.title ?: "Žiadna skladba",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = SpotifyTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (audioState.isPreparing) {
                    audioState.statusMessage ?: "Načítavam skladbu…"
                } else {
                    val loopLabel = if (audioState.isLoopEnabled) "Loop ∞" else "Normálny režim"
                    "0 ms drift · $loopLabel · ${if (controlMode == AudioControlMode.SENSORS) "Živé senzory" else "Manuálny simulátor"}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = SpotifyTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (audioState.isPreparing) {
            LinearProgressIndicator(
                color = SpotifyGreenBright,
                trackColor = SpotifyCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50)),
            )
        } else {
            // Interactive Green / Orange / Red Song Structure Timeline (Tap or Drag!)
            InteractiveSongTimeline(
                map = audioState.structureMap,
                positionMs = audioState.positionMs,
                durationMs = audioState.durationMs,
                activeSectionIndex = audioState.activeSectionIndex,
                activeZone = audioState.activeZone,
                isDjTransitioning = audioState.isDjTransitioning,
                remixJumpCount = audioState.remixJumpCount,
                onSeekFraction = onSeekPositionFraction,
            )
        }

        // Spotify Transport Controls Row: Loop | Prev | PLAY/PAUSE | Next | Restart
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Loop ∞ vs Normal toggle
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onLoopToggle(!audioState.isLoopEnabled) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                RepeatLoopGlyph(
                    tint = if (audioState.isLoopEnabled) SpotifyGreenBright else SpotifyTextSecondary,
                    isLoopActive = audioState.isLoopEnabled,
                    size = 24.dp,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (audioState.isLoopEnabled) "Loop ∞" else "Normál",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (audioState.isLoopEnabled) SpotifyGreenBright else SpotifyTextMuted,
                    fontWeight = if (audioState.isLoopEnabled) FontWeight.Bold else FontWeight.Normal,
                )
            }

            // Previous / Restart
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = audioState.hasAllStems, onClick = onSkipPrevious),
            ) {
                SkipPrevGlyph(
                    tint = if (audioState.hasAllStems) SpotifyTextPrimary else SpotifyTextMuted,
                    size = 28.dp,
                )
            }

            // Big Circular Spotify Play/Pause Button
            Surface(
                color = if (audioState.isPrepared) Color.White else SpotifyCardElevated,
                shape = CircleShape,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .size(68.dp)
                    .clickable(enabled = audioState.isPrepared, onClick = onTogglePlayPause),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (audioState.isPlaying) {
                        PauseGlyph(tint = Color.Black, size = 30.dp)
                    } else {
                        PlayGlyph(tint = Color.Black, size = 30.dp)
                    }
                }
            }

            // Next Track
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = audioState.hasAllStems, onClick = onSkipNext),
            ) {
                SkipNextGlyph(
                    tint = if (audioState.hasAllStems) SpotifyTextPrimary else SpotifyTextMuted,
                    size = 28.dp,
                )
            }

            // Quick Restart to 0:00
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = audioState.isPrepared, onClick = onRestartAudio)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                RestartGlyph(
                    tint = if (audioState.isPrepared) SpotifyTextSecondary else SpotifyTextMuted,
                    size = 22.dp,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "0:00",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotifyTextMuted,
                )
            }
        }

        // Quick Audio & Mode Chips directly accessible on Now Playing
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SpotifyToggleChip(
                label = "Dynamic Remix",
                selected = audioState.structureMode == PlaybackStructureMode.DYNAMIC_REMIX,
                onClick = { onStructureModeChange(PlaybackStructureMode.DYNAMIC_REMIX) },
            )
            SpotifyToggleChip(
                label = "Lineárny",
                selected = audioState.structureMode == PlaybackStructureMode.LINEAR,
                onClick = { onStructureModeChange(PlaybackStructureMode.LINEAR) },
            )
            SpotifyToggleChip(
                label = if (audioState.synthFxEnabled) "Drop Boom: ZAP" else "Drop Boom: VYP",
                selected = audioState.synthFxEnabled,
                onClick = { onSynthFxToggle(!audioState.synthFxEnabled) },
            )
            SpotifyToggleChip(
                label = if (controlMode == AudioControlMode.MANUAL) "Simulátor →" else "Senzory →",
                selected = false,
                onClick = onOpenControlsTab,
            )
        }

        if (isBackgroundServiceRunning) {
            BackgroundServiceBanner(onStopBackgroundService = onStopBackgroundService)
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun MiniStemMeter(
    label: String,
    level: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SpotifyCard)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = SpotifyTextSecondary,
            )
            Text(
                text = "${(level * 100f).roundToInt()}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = color,
            )
        }
        LinearProgressIndicator(
            progress = { level.coerceIn(0f, 1f) },
            color = color,
            trackColor = SpotifyOutline,
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(50)),
        )
    }
}

@Composable
private fun SpotifyToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = SpotifyCard,
            labelColor = SpotifyTextSecondary,
            selectedContainerColor = SpotifyGreenDark,
            selectedLabelColor = SpotifyGreenBright,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = SpotifyOutline,
            selectedBorderColor = SpotifyGreen,
        ),
    )
}

// =================================================================================================
// TAB 3: CONTROLS, MANUAL SIMULATOR & FULL TELEMETRY
// =================================================================================================

@Composable
private fun ControlsAndTelemetryTabContent(
    output: TrailEngineOutput,
    audioState: AudioPlayerUiState,
    controlMode: AudioControlMode,
    effectiveMix: AudioMixState,
    manualState: ManualSimulatorState,
    isListening: Boolean,
    isBackgroundServiceRunning: Boolean,
    onOpenModeMenu: () -> Unit,
    onControlModeChange: (AudioControlMode) -> Unit,
    onSeekPositionFraction: (Float) -> Unit,
    onToggleListening: () -> Unit,
    onResetPeaks: () -> Unit,
    onStopBackgroundService: () -> Unit,
    onManualGForceChange: (Float) -> Unit,
    onManualAccelerateChanged: (Boolean) -> Unit,
    onManualBrakeChanged: (Boolean) -> Unit,
    onManualJumpPress: () -> Unit,
    onManualJumpRelease: () -> Unit,
) {
    var showRawSensors by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header + Mode Menu Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Ovládanie & Telemetria",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = SpotifyTextPrimary,
                )
                Text(
                    text = if (controlMode == AudioControlMode.SENSORS) {
                        "Finálny režim · Živé senzory mobilu"
                    } else {
                        "Testovací režim · Manuálny simulátor"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = SpotifyTextSecondary,
                )
            }
            ModeMenuPill(
                controlMode = controlMode,
                isBackgroundServiceRunning = isBackgroundServiceRunning,
                onClick = onOpenModeMenu,
            )
        }

        // Mode Switcher Segmented Bar (Final Live Sensors vs Manual Simulator)
        Surface(
            color = SpotifySurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, SpotifyOutline, RoundedCornerShape(14.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ModeSegmentButton(
                    label = "Živé senzory",
                    subtitle = "Finálny režim",
                    selected = controlMode == AudioControlMode.SENSORS,
                    accent = SpotifyGreen,
                    onClick = { onControlModeChange(AudioControlMode.SENSORS) },
                    modifier = Modifier.weight(1f),
                )
                ModeSegmentButton(
                    label = "Manuálny simulátor",
                    subtitle = "Test so slúchadlami",
                    selected = controlMode == AudioControlMode.MANUAL,
                    accent = ZoneFlowOrange,
                    onClick = { onControlModeChange(AudioControlMode.MANUAL) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Compact Interactive Colored Timeline right here so you see jumps react live while testing!
        if (audioState.isPrepared) {
            Surface(
                color = SpotifySurface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "ŽIVÁ LÍNIA SKLADBY",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = SpotifyTextSecondary,
                        )
                        Text(
                            text = if (audioState.isDjTransitioning) {
                                "DJ MIX…"
                            } else {
                                "${audioState.activeZone?.label ?: "--"} · ${ridePhaseLabel(effectiveMix.ridePhase)}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = phaseAccentColor(effectiveMix.ridePhase),
                        )
                    }
                    InteractiveSongTimeline(
                        map = audioState.structureMap,
                        positionMs = audioState.positionMs,
                        durationMs = audioState.durationMs,
                        activeSectionIndex = audioState.activeSectionIndex,
                        activeZone = audioState.activeZone,
                        isDjTransitioning = audioState.isDjTransitioning,
                        remixJumpCount = audioState.remixJumpCount,
                        onSeekFraction = onSeekPositionFraction,
                        compact = true,
                    )
                }
            }
        }

        // Primary Mode Control Card
        if (controlMode == AudioControlMode.MANUAL) {
            Surface(
                color = SpotifySurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ZoneFlowOrange.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "MANUÁLNY TRAIL SIMULÁTOR",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = ZoneFlowOrange,
                    )
                    ManualTrailControls(
                        state = manualState,
                        onGForceChange = onManualGForceChange,
                        onAccelerateChanged = onManualAccelerateChanged,
                        onBrakeChanged = onManualBrakeChanged,
                        onJumpPress = onManualJumpPress,
                        onJumpRelease = onManualJumpRelease,
                    )
                }
            }
        } else {
            Surface(
                color = SpotifySurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SpotifyGreen.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SensorPulseGlyph(tint = SpotifyGreenBright, size = 18.dp)
                            Text(
                                text = "ŽIVÉ SENZORY · FINÁLNY REŽIM",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = SpotifyGreenBright,
                            )
                        }
                        Text(
                            text = if (isListening) "AKTÍVNE" else "PAUZA",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isListening) SpotifyGreenBright else SpotifyTextMuted,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onToggleListening,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isListening) SpotifyCardElevated else SpotifyGreen,
                                contentColor = if (isListening) SpotifyTextPrimary else Color.Black,
                            ),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (isListening) "Pozastaviť senzory" else "Spustiť senzory")
                        }
                        OutlinedButton(
                            onClick = onResetPeaks,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(0.8f),
                        ) {
                            Text("Reset max", color = SpotifyTextPrimary)
                        }
                    }

                    Text(
                        text = if (output.snapshot.availability.hasBarometer) {
                            "Akcelerometer + Gyroskop + Barometer aktívne (nezávislé od polohy vo vrecku)."
                        } else {
                            "Akcelerometer + Gyroskop aktívne (barometer chýba → bezpečný RMS fallback)."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = SpotifyTextSecondary,
                    )
                }
            }
        }

        if (isBackgroundServiceRunning) {
            BackgroundServiceBanner(onStopBackgroundService = onStopBackgroundService)
        }

        // Complete DSP Audio Mix Telemetry Card
        AudioMixTelemetryCard(mix = effectiveMix, controlMode = controlMode)

        // All 3 Pure-Kotlin Engine Telemetry Cards
        GravityEngineCard(
            gravity = output.gravity,
            hasBarometer = output.snapshot.availability.hasBarometer,
            pressureHpa = output.snapshot.pressureHpa,
        )
        GForceEngineCard(gForce = output.gForce)
        RhythmEngineCard(rhythm = output.rhythm)

        // Collapsible Raw Sensor Axes Card
        Surface(
            color = SpotifySurface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showRawSensors = !showRawSensors },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "SUROVÉ OSI SENZOROV",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = SpotifyTextSecondary,
                    )
                    Text(
                        text = if (showRawSensors) "Skryť ▲" else "Zobraziť ▼",
                        style = MaterialTheme.typography.labelSmall,
                        color = SpotifyGreenBright,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (showRawSensors) {
                    HorizontalDivider(color = SpotifyOutline)
                    RawSensorValues(snapshot = output.snapshot)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = if (selected) accent.copy(alpha = 0.20f) else Color.Transparent,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .then(
                if (selected) {
                    Modifier.border(1.dp, accent, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else SpotifyTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = SpotifyTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BackgroundServiceBanner(onStopBackgroundService: () -> Unit) {
    Surface(
        color = SpotifyGreenDark.copy(alpha = 0.55f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SpotifyGreen.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Beh na pozadí aktívny",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = SpotifyGreenBright,
                )
                Text(
                    text = "Hudba & senzory bežia aj so zhasnutým displejom",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotifyTextSecondary,
                )
            }
            TextButton(onClick = onStopBackgroundService) {
                Text("Ukončiť", color = ZoneDropRed, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ManualTrailControls(
    state: ManualSimulatorState,
    onGForceChange: (Float) -> Unit,
    onAccelerateChanged: (Boolean) -> Unit,
    onBrakeChanged: (Boolean) -> Unit,
    onJumpPress: () -> Unit,
    onJumpRelease: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. G-Force Left / Right (Klopka)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dirLabel = when {
                state.gForceInput < -0.1f -> "Vľavo (${formatSigned2(state.gForceInput)} G)"
                state.gForceInput > 0.1f -> "Vpravo (${formatSigned2(state.gForceInput)} G)"
                else -> "Rovno (0.00 G)"
            }
            Text(
                text = "Klopka (G-Force): $dirLabel",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = SpotifyTextPrimary,
            )
            TextButton(onClick = { onGForceChange(0f) }) {
                Text("Stred", color = SpotifyGreenBright, fontWeight = FontWeight.Bold)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("L", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = PhaseBermPurple)
            Slider(
                value = state.gForceInput,
                onValueChange = onGForceChange,
                valueRange = -1f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = SpotifyGreenBright,
                    activeTrackColor = PhaseBermPurple,
                    inactiveTrackColor = SpotifyCardElevated,
                ),
                modifier = Modifier.weight(1f),
            )
            Text("R", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = PhaseBermPurple)
        }

        // 2. Speed meter + Brake / Accelerate press-and-hold pads
        MetricRow(
            label = "Simulovaná rýchlosť",
            value = "${(state.speedIndex * 100f).roundToInt()} %",
        )
        LinearProgressIndicator(
            progress = { state.speedIndex.coerceIn(0f, 1f) },
            color = SpotifyGreenBright,
            trackColor = SpotifyCardElevated,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50)),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HoldActionPad(
                title = "BRZDIŤ",
                subtitle = if (state.isBraking) "Brzdím…" else "Podrž / ťukni",
                containerColor = if (state.isBraking) PhaseErrorRed else Color(0xFF3E1616),
                contentColor = if (state.isBraking) Color.White else Color(0xFFFFB4AB),
                onPress = { onBrakeChanged(true) },
                onRelease = { onBrakeChanged(false) },
                modifier = Modifier.weight(1f),
            )
            HoldActionPad(
                title = "ZRÝCHLIŤ",
                subtitle = if (state.isAccelerating) "Pridávam…" else "Podrž / ťukni",
                containerColor = if (state.isAccelerating) SpotifyGreen else SpotifyGreenDark,
                contentColor = if (state.isAccelerating) Color.Black else SpotifyGreenBright,
                onPress = { onAccelerateChanged(true) },
                onRelease = { onAccelerateChanged(false) },
                modifier = Modifier.weight(1f),
            )
        }

        // 3. 3-stage Jump pad: Hold = Takeoff Lip -> Release = Airtime -> Press = Landing Drop
        val (jumpTitle, jumpSubtitle, jumpBg, jumpFg) = when (state.jumpPhase) {
            ManualJumpPhase.GROUND -> JumpPadStyle(
                "SKOK",
                "Podrž = nájazd na odraz · Pusti = let",
                SpotifyCardElevated,
                SpotifyTextPrimary,
            )

            ManualJumpPhase.TAKEOFF_LIP -> JumpPadStyle(
                "NA ODRAZE (KLOPKA SKOKU)",
                "PUSTI prst pre odraz do vzduchu!",
                PhaseBermPurple,
                Color.White,
            )

            ManualJumpPhase.AIRTIME -> JumpPadStyle(
                "LETÍŠ VO VZDUCHU (${state.airtimeMs} ms)",
                "STLAČ pre DOPAD (Drop)!",
                PhaseAirtimeCyan,
                Color.Black,
            )

            ManualJumpPhase.LANDING_DROP -> JumpPadStyle(
                "DOPAD / DROP!",
                "Bicie a basa na 100 %!",
                ZoneDropRed,
                Color.White,
            )
        }

        HoldActionPad(
            title = jumpTitle,
            subtitle = jumpSubtitle,
            containerColor = jumpBg,
            contentColor = jumpFg,
            onPress = onJumpPress,
            onRelease = onJumpRelease,
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp),
        )
    }
}

private data class JumpPadStyle(
    val title: String,
    val subtitle: String,
    val bg: Color,
    val fg: Color,
)

@Composable
private fun HoldActionPad(
    title: String,
    subtitle: String,
    containerColor: Color,
    contentColor: Color,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnPress by rememberUpdatedState(onPress)
    val currentOnRelease by rememberUpdatedState(onRelease)

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(64.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    currentOnPress()
                    waitForUpOrCancellation()
                    currentOnRelease()
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AudioMixTelemetryCard(
    mix: AudioMixState,
    controlMode: AudioControlMode,
) {
    val accent = phaseAccentColor(mix.ridePhase)
    Surface(
        color = SpotifySurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "LIVE DSP AUDIO MIX",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
                Text(
                    text = if (controlMode == AudioControlMode.MANUAL) "SIMULÁTOR" else "SENZORY",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotifyTextSecondary,
                )
            }

            StemBar("Drums", mix.drumsVolume, ZoneDropRed)
            StemBar("Bass", mix.bassVolume, ZoneFlowOrange)
            StemBar("Vocals", mix.vocalsVolume, SpotifyGreenBright)
            StemBar("Other", mix.otherVolume, PhaseAirtimeCyan)

            HorizontalDivider(color = SpotifyOutline)

            val lpfLog = ((ln(mix.lowPassCutoffHz.coerceIn(500f, 20_000f)) - ln(500f)) /
                (ln(20_000f) - ln(500f))).coerceIn(0f, 1f)
            MetricRow(
                label = "Low-Pass / High-Pass",
                value = "${mix.lowPassCutoffHz.roundToInt()} Hz · HPF ${mix.highPassCutoffHz.roundToInt()} Hz",
            )
            LinearProgressIndicator(
                progress = { lpfLog },
                color = SpotifyGreenBright,
                trackColor = SpotifyCardElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
            )

            MetricRow(
                label = "Stereo Pan · Klopka tlak",
                value = "${formatSigned2(mix.stereoPan)} · ${(mix.bermPressure * 100f).roundToInt()} %",
            )
            PanIndicatorBar(pan = mix.stereoPan, accentColor = PhaseBermPurple)

            val tempoPct = (mix.tempoMultiplier - 1f) * 100f
            MetricRow(
                label = "Tempo (BPM · pitch OK)",
                value = "${formatDecimal2(mix.tempoMultiplier)}x (${formatSigned1(tempoPct)} %)",
            )
            MetricRow(
                label = "Hall Reverb · Šírka sterea",
                value = "${(mix.reverbMix * 100f).roundToInt()} % · ${(mix.stereoWidth * 100f).roundToInt()} %",
            )
            MetricRow(
                label = "Napätie (Drive) · Drop Punch",
                value = "${(mix.tensionDrive * 100f).roundToInt()} % · ${(mix.dropPunch * 100f).roundToInt()} %",
            )
        }
    }
}

@Composable
private fun StemBar(label: String, level: Float, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = SpotifyTextSecondary,
            modifier = Modifier.width(52.dp),
        )
        LinearProgressIndicator(
            progress = { level.coerceIn(0f, 1f) },
            color = color,
            trackColor = SpotifyCardElevated,
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(50)),
        )
        Text(
            text = "${(level * 100f).roundToInt()}%",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = SpotifyTextPrimary,
            modifier = Modifier.width(38.dp),
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun PanIndicatorBar(pan: Float, accentColor: Color) {
    val normalized = (((pan / 0.5f) * 0.5f) + 0.5f).coerceIn(0f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("L", style = MaterialTheme.typography.labelSmall, color = accentColor, fontWeight = FontWeight.Bold)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(SpotifyCardElevated),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(SpotifyOutline),
            )
            Row(modifier = Modifier.fillMaxSize()) {
                val leftWeight = normalized.coerceIn(0.01f, 0.99f)
                val rightWeight = (1f - leftWeight).coerceIn(0.01f, 0.99f)
                Spacer(modifier = Modifier.weight(leftWeight))
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                        .background(accentColor),
                )
                Spacer(modifier = Modifier.weight(rightWeight))
            }
        }
        Text("R", style = MaterialTheme.typography.labelSmall, color = accentColor, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GravityEngineCard(
    gravity: GravityState,
    hasBarometer: Boolean,
    pressureHpa: Float?,
) {
    Surface(
        color = SpotifySurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "1. GRAVITY ENGINE · SKOK, DOPAD & KLESANIE",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = PhaseAirtimeCyan,
            )
            MetricRow(
                label = "Surové |a|",
                value = "${formatDecimal2(gravity.totalAccelMps2)} m/s² (${formatDecimal2(gravity.totalAccelMps2 / 9.81f)} G)",
            )
            MetricRow(
                label = "Min / Max |a|",
                value = "${gravity.minAccelSinceReset?.let(::formatDecimal2) ?: "--"} / ${gravity.maxAccelSinceReset?.let(::formatDecimal2) ?: "--"} m/s²",
            )
            MetricRow(
                label = "Free-fall max / Posledný skok",
                value = "${gravity.longestFreeFallMsSinceReset} ms / ${gravity.lastJumpDurationMs} ms",
            )
            MetricRow(
                label = "Posledný dopad",
                value = if (gravity.lastLandingImpactMps2 > 0f) {
                    "${formatDecimal1(gravity.lastLandingImpactMps2)} m/s²"
                } else {
                    "--"
                },
            )
            if (hasBarometer) {
                MetricRow(
                    label = "Barometer / Klesanie",
                    value = "${pressureHpa?.let(::formatDecimal1) ?: "--"} hPa · ${gravity.verticalSpeedMps?.let(::formatDecimal2) ?: "--"} m/s",
                )
            } else {
                Text(
                    text = "Barometer chýba – používa sa bezpečný fallback (akcelerometer + RMS).",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotifyTextSecondary,
                )
            }
        }
    }
}

@Composable
private fun GForceEngineCard(gForce: GForceState) {
    Surface(
        color = SpotifySurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "2. G-FORCE ENGINE · KLOPKY & BRZDENIE",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = PhaseBermPurple,
            )
            MetricRow(
                label = "Otáčanie (yaw okolo gravitácie)",
                value = "${formatSigned2(gForce.verticalYawRateRadPerSec)} rad/s",
            )
            MetricRow(
                label = "Extra preťaženie (+G)",
                value = "+${formatDecimal2(gForce.excessG)} G",
            )
            MetricRow(
                label = "Klopka aktívna / Pan",
                value = "${if (gForce.isBermActive) "ÁNO" else "nie"} (${formatSigned2(gForce.bermPan)})",
            )
            MetricRow(
                label = "Nárazy / Brzdenie (Tech)",
                value = "${(gForce.shockIntensity * 100f).roundToInt()} %${if (gForce.isTechBraking) " · TECH" else ""}",
            )
            LinearProgressIndicator(
                progress = { gForce.shockIntensity.coerceIn(0f, 1f) },
                color = PhaseBrakingAmber,
                trackColor = SpotifyCardElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
            )
        }
    }
}

@Composable
private fun RhythmEngineCard(rhythm: RhythmState) {
    Surface(
        color = SpotifySurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "3. RHYTHM ENGINE · VIBRÁCIE & RÝCHLOSŤ",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = SpotifyGreenBright,
            )
            MetricRow(
                label = "RMS vibrácií (0,5 s)",
                value = "${formatDecimal2(rhythm.vibrationRms)} m/s²",
            )
            MetricRow(
                label = "Speed Index",
                value = "${(rhythm.speedIndex * 100f).roundToInt()} %${if (rhythm.isFullGas) " · FULL GAS" else ""}",
            )
            LinearProgressIndicator(
                progress = { rhythm.speedIndex.coerceIn(0f, 1f) },
                color = SpotifyGreenBright,
                trackColor = SpotifyCardElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
            )
        }
    }
}

@Composable
private fun RawSensorValues(snapshot: SensorSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MetricRow(
            label = "ACCELEROMETER (m/s²)",
            value = formatVec3(snapshot.accelerometer),
        )
        MetricRow(
            label = "LINEAR_ACCEL (m/s²)",
            value = formatVec3(snapshot.linearAcceleration),
        )
        MetricRow(
            label = "GYROSCOPE (rad/s)",
            value = formatVec3(snapshot.gyroscope),
        )
        MetricRow(
            label = "BAROMETER",
            value = snapshot.pressureHpa?.let { "${formatDecimal1(it)} hPa" } ?: "nedostupný",
        )
    }
}

@Composable
private fun MetricRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SpotifyTextSecondary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = SpotifyTextPrimary,
        )
    }
}

private fun formatVec3(v: Vec3): String =
    "x=${formatSigned2(v.x)} y=${formatSigned2(v.y)} z=${formatSigned2(v.z)}"

@Preview(showSystemUi = true, name = "Sound of Sport Spotify UI")
@Composable
private fun SoundOfSportScreenPreview() {
    val sampleTrack = LibraryTrack(
        id = "stock",
        title = "Trail Anthem (Stock)",
        isBuiltIn = true,
        separatorTag = "4 stopy",
        sizeBytes = 25_000_000L,
        source = TrackSource.BuiltInRaw(emptyMap()),
    )
    val sampleMap = SongStructureMap(
        sampleRate = 44_100,
        totalFrames = 44_100 * 180,
        bpm = 132.4f,
        beatIntervalFrames = 20_000,
        firstBeatFrame = 0,
        sections = listOf(
            SongSection(0, 0, 44_100 * 35, 0L, 35_000L, 0.25f, 0.15f, SongZoneType.CALM),
            SongSection(1, 44_100 * 35, 44_100 * 80, 35_000L, 80_000L, 0.60f, 0.55f, SongZoneType.FLOW),
            SongSection(2, 44_100 * 80, 44_100 * 135, 80_000L, 135_000L, 0.95f, 0.92f, SongZoneType.DROP),
            SongSection(3, 44_100 * 135, 44_100 * 180, 135_000L, 180_000L, 0.30f, 0.20f, SongZoneType.CALM),
        ),
    )

    SoundOfSportTheme {
        SoundOfSportScreen(
            output = TrailEngineOutput(
                snapshot = SensorSnapshot(
                    timestampMs = 1_000L,
                    accelerometer = Vec3(0.2f, 9.7f, 0.4f),
                    linearAcceleration = Vec3(0.4f, 0.2f, 1.8f),
                    gyroscope = Vec3(0.0f, 0.4f, 0.1f),
                    pressureHpa = 1012.4f,
                    availability = SensorAvailability(
                        hasAccelerometer = true,
                        hasLinearAcceleration = true,
                        hasGyroscope = true,
                        hasBarometer = true,
                    ),
                ),
                gravity = GravityState(totalAccelMps2 = 9.75f),
                gForce = GForceState(),
                rhythm = RhythmState(vibrationRms = 2.4f, speedIndex = 0.68f, isMoving = true),
                audioMix = AudioMixState(
                    drumsVolume = 0.95f,
                    bassVolume = 0.90f,
                    vocalsVolume = 0.85f,
                    otherVolume = 0.92f,
                    ridePhase = TrailRidePhase.FLOW,
                ),
            ),
            audioState = AudioPlayerUiState(
                availableTracks = listOf(sampleTrack),
                selectedTrackId = "stock",
                isPrepared = true,
                isPlaying = true,
                positionMs = 92_000L,
                durationMs = 180_000L,
                structureMode = PlaybackStructureMode.DYNAMIC_REMIX,
                structureMap = sampleMap,
                activeSectionIndex = 2,
                activeZone = SongZoneType.DROP,
                isLoopEnabled = true,
            ),
            controlMode = AudioControlMode.MANUAL,
            effectiveMix = AudioMixState(
                drumsVolume = 0.95f,
                bassVolume = 0.90f,
                vocalsVolume = 0.85f,
                otherVolume = 0.92f,
                tempoMultiplier = 1.05f,
                ridePhase = TrailRidePhase.FULL_GAS,
            ),
            manualState = ManualSimulatorState(speedIndex = 0.72f),
            isListening = true,
            isBackgroundServiceRunning = true,
            onToggleListening = {},
            onResetPeaks = {},
            onStopBackgroundService = {},
            onTogglePlayPause = {},
            onRestartAudio = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onSelectTrack = { _, _ -> },
            onAddTrackClick = {},
            onDeleteTrack = {},
            onStructureModeChange = {},
            onLoopToggle = {},
            onSynthFxToggle = {},
            onSeekPositionFraction = {},
            onControlModeChange = {},
            onManualGForceChange = {},
            onManualAccelerateChanged = {},
            onManualBrakeChanged = {},
            onManualJumpPress = {},
            onManualJumpRelease = {},
        )
    }
}
