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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.soundofsport.engine.ManualJumpPhase
import com.example.soundofsport.engine.ManualSimulatorState
import com.example.soundofsport.engine.model.AudioMixState
import com.example.soundofsport.engine.model.GForceState
import com.example.soundofsport.engine.model.GravityState
import com.example.soundofsport.engine.model.PlaybackStructureMode
import com.example.soundofsport.engine.model.RhythmState
import com.example.soundofsport.engine.model.SensorAvailability
import com.example.soundofsport.engine.model.SensorSnapshot
import com.example.soundofsport.engine.model.SongStructureMap
import com.example.soundofsport.engine.model.SongZoneType
import com.example.soundofsport.engine.model.TrailEngineOutput
import com.example.soundofsport.engine.model.TrailRidePhase
import com.example.soundofsport.engine.model.Vec3
import com.example.soundofsport.ui.theme.SoundOfSportTheme
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

enum class AudioControlMode {
    SENSORS,
    MANUAL,
}

@Composable
fun SensorDebugScreen(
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
    onSelectTrack: (String) -> Unit,
    onAddTrackClick: () -> Unit,
    onDeleteTrack: (String) -> Unit,
    onStructureModeChange: (PlaybackStructureMode) -> Unit,
    onSynthFxToggle: (Boolean) -> Unit,
    onJumpToSection: (Int) -> Unit,
    onControlModeChange: (AudioControlMode) -> Unit,
    onManualGForceChange: (Float) -> Unit,
    onManualAccelerateChanged: (Boolean) -> Unit,
    onManualBrakeChanged: (Boolean) -> Unit,
    onManualJumpPress: () -> Unit,
    onManualJumpRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeaderSection(
                sampleRateHz = output.sampleRateHz,
                isListening = isListening,
                isBackgroundServiceRunning = isBackgroundServiceRunning,
                onToggleListening = onToggleListening,
                onResetPeaks = onResetPeaks,
                onStopBackgroundService = onStopBackgroundService,
            )

            SensorAvailabilityRow(availability = output.snapshot.availability)

            AudioPlayerCard(
                audioState = audioState,
                controlMode = controlMode,
                manualState = manualState,
                onTogglePlayPause = onTogglePlayPause,
                onRestartAudio = onRestartAudio,
                onSelectTrack = onSelectTrack,
                onAddTrackClick = onAddTrackClick,
                onDeleteTrack = onDeleteTrack,
                onStructureModeChange = onStructureModeChange,
                onSynthFxToggle = onSynthFxToggle,
                onJumpToSection = onJumpToSection,
                onControlModeChange = onControlModeChange,
                onManualGForceChange = onManualGForceChange,
                onManualAccelerateChanged = onManualAccelerateChanged,
                onManualBrakeChanged = onManualBrakeChanged,
                onManualJumpPress = onManualJumpPress,
                onManualJumpRelease = onManualJumpRelease,
            )

            AudioMixPreviewCard(mix = effectiveMix)

            GravityEngineCard(
                gravity = output.gravity,
                hasBarometer = output.snapshot.availability.hasBarometer,
                pressureHpa = output.snapshot.pressureHpa,
            )

            GForceEngineCard(gForce = output.gForce)

            RhythmEngineCard(rhythm = output.rhythm)

            RawAxesCard(snapshot = output.snapshot)
        }
    }
}

@Composable
private fun HeaderSection(
    sampleRateHz: Float,
    isListening: Boolean,
    isBackgroundServiceRunning: Boolean,
    onToggleListening: () -> Unit,
    onResetPeaks: () -> Unit,
    onStopBackgroundService: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Sound of Sport",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "PCM Sync Audio + DSP (LPF / Pan / Reverb) · ${format1(sampleRateHz)} Hz",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (isBackgroundServiceRunning) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Režim vrecko / pozadie: AKTÍVNY",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = onStopBackgroundService) {
                        Text("Ukončiť")
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onToggleListening,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (isListening) "Pozastaviť senzory" else "Spustiť senzory")
            }
            OutlinedButton(
                onClick = onResetPeaks,
                modifier = Modifier.weight(1f),
            ) {
                Text("Reset max/min")
            }
        }
    }
}

@Composable
private fun AudioPlayerCard(
    audioState: AudioPlayerUiState,
    controlMode: AudioControlMode,
    manualState: ManualSimulatorState,
    onTogglePlayPause: () -> Unit,
    onRestartAudio: () -> Unit,
    onSelectTrack: (String) -> Unit,
    onAddTrackClick: () -> Unit,
    onDeleteTrack: (String) -> Unit,
    onStructureModeChange: (PlaybackStructureMode) -> Unit,
    onSynthFxToggle: (Boolean) -> Unit,
    onJumpToSection: (Int) -> Unit,
    onControlModeChange: (AudioControlMode) -> Unit,
    onManualGForceChange: (Float) -> Unit,
    onManualAccelerateChanged: (Boolean) -> Unit,
    onManualBrakeChanged: (Boolean) -> Unit,
    onManualJumpPress: () -> Unit,
    onManualJumpRelease: () -> Unit,
) {
    var trackPendingDelete by remember { mutableStateOf<LibraryTrack?>(null) }

    trackPendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { trackPendingDelete = null },
            title = { Text("Zmazať skladbu?") },
            text = {
                Text(
                    "Naozaj chceš natrvalo zmazať „${pending.title}“ a všetky jej 4 skonvertované stopy (${formatSizeMb(pending.sizeBytes)})?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteTrack(pending.id)
                        trackPendingDelete = null
                    },
                ) {
                    Text("Zmazať", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { trackPendingDelete = null }) {
                    Text("Zrušiť")
                }
            },
        )
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "KNIŽNICA & AUDIO ENGINE",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedButton(
                    onClick = onAddTrackClick,
                    enabled = !audioState.isImporting,
                ) {
                    Text("+ Pridať MP3")
                }
            }

            if (audioState.isImporting) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = audioState.importStatusMessage ?: "Konvertujem MP3 na 4 stopy…",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        LinearProgressIndicator(
                            progress = { audioState.importProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Track Library List: Built-in Stock track + user-converted tracks with Delete button
            if (audioState.availableTracks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    audioState.availableTracks.forEach { track ->
                        val isSelected = audioState.selectedTrackId == track.id
                        TrackLibraryRow(
                            track = track,
                            isSelected = isSelected,
                            onSelect = { onSelectTrack(track.id) },
                            onDeleteClick = { trackPendingDelete = track },
                        )
                    }
                }
                HorizontalDivider()
            }

            if (!audioState.hasAllStems) {
                Text(
                    text = "Chýbajú audio stopy v app/src/main/res/raw/:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    text = audioState.missingStems.joinToString(", ") { "$it (.ogg / .wav / .mp3)" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.error,
                )
                return@Column
            }

            if (audioState.isPreparing) {
                Text(
                    text = audioState.statusMessage ?: "Načítavam skladbu…",
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = "Posledné 3 skladby aj ich BPM mapa ostávajú v cache pre okamžité prepínanie.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            audioState.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onTogglePlayPause,
                    enabled = audioState.isPrepared,
                    modifier = Modifier.weight(1.3f),
                ) {
                    Text(if (audioState.isPlaying) "Pauza" else "Prehrať")
                }
                OutlinedButton(
                    onClick = onRestartAudio,
                    enabled = audioState.isPrepared,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Od začiatku")
                }
            }

            // Playback Structure Mode + Synth FX toggle
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = audioState.structureMode == PlaybackStructureMode.DYNAMIC_REMIX,
                    onClick = { onStructureModeChange(PlaybackStructureMode.DYNAMIC_REMIX) },
                    label = { Text("Dynamic Remix") },
                )
                FilterChip(
                    selected = audioState.structureMode == PlaybackStructureMode.LINEAR,
                    onClick = { onStructureModeChange(PlaybackStructureMode.LINEAR) },
                    label = { Text("Lineárny") },
                )
                FilterChip(
                    selected = audioState.synthFxEnabled,
                    onClick = { onSynthFxToggle(!audioState.synthFxEnabled) },
                    label = { Text(if (audioState.synthFxEnabled) "Drop Boom: ZAP" else "Drop Boom: VYP") },
                )
            }

            // Visual Song Structure Timeline (analyzed BPM + Calm / Flow / Drop blocks)
            audioState.structureMap?.let { map ->
                SongStructureTimeline(
                    map = map,
                    positionMs = audioState.positionMs,
                    durationMs = audioState.durationMs,
                    activeSectionIndex = audioState.activeSectionIndex,
                    activeZone = audioState.activeZone,
                    isDjTransitioning = audioState.isDjTransitioning,
                    remixJumpCount = audioState.remixJumpCount,
                    onJumpToSection = onJumpToSection,
                )
            } ?: run {
                val progress = if (audioState.durationMs > 0L) {
                    (audioState.positionMs.toFloat() / audioState.durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            MetricRow(
                label = "Čas · Sync",
                value = "${formatTime(audioState.positionMs)} / ${formatTime(audioState.durationMs)} · 0 ms drift",
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = controlMode == AudioControlMode.MANUAL,
                    onClick = { onControlModeChange(AudioControlMode.MANUAL) },
                    label = { Text("Trail simulátor") },
                )
                FilterChip(
                    selected = controlMode == AudioControlMode.SENSORS,
                    onClick = { onControlModeChange(AudioControlMode.SENSORS) },
                    label = { Text("Živé senzory") },
                )
            }

            if (controlMode == AudioControlMode.MANUAL) {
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
    }
}

@Composable
private fun TrackLibraryRow(
    track: LibraryTrack,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val bg = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    }
    val fg = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (isSelected) "▶ ${track.title}" else track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = if (track.isBuiltIn) {
                    track.separatorTag
                } else {
                    "${formatSizeMb(track.sizeBytes)} · ${track.separatorTag}"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = fg.copy(alpha = 0.8f),
                )
            }

            if (!track.isBuiltIn) {
                TextButton(onClick = onDeleteClick) {
                    Text(
                        text = "Zmazať",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

private fun formatSizeMb(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

@Composable
private fun SongStructureTimeline(
    map: SongStructureMap,
    positionMs: Long,
    durationMs: Long,
    activeSectionIndex: Int,
    activeZone: SongZoneType?,
    isDjTransitioning: Boolean,
    remixJumpCount: Int,
    onJumpToSection: (Int) -> Unit,
) {
    val calmColor = Color(0xFF2E7D6F)
    val flowColor = Color(0xFFD98A2B)
    val dropColor = Color(0xFFD84339)
    val activeSection = map.sections.getOrNull(activeSectionIndex)
    val sectionRange = activeSection?.let {
        "${formatTime(it.startMs)}–${formatTime(it.endMs)}"
    } ?: "--"

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MetricRow(
            label = "Analýza (${format1(map.bpm)} BPM · ${map.sections.size} sekcií)",
            value = if (isDjTransitioning) {
                "DJ MIX… · $remixJumpCount×"
            } else {
                "${activeZone?.label ?: "--"} (#${activeSectionIndex + 1}) · $remixJumpCount×"
            },
        )
        Text(
            text = "Aktuálna sekcia: $sectionRange (4-dobový DJ prechod)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(8.dp)),
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                map.sections.forEach { section ->
                    val baseColor = when (section.zone) {
                        SongZoneType.CALM -> calmColor
                        SongZoneType.FLOW -> flowColor
                        SongZoneType.DROP -> dropColor
                    }
                    val isActive = section.index == activeSectionIndex
                    val sectionWeight = section.frameLength.toFloat().coerceAtLeast(1f)
                    Box(
                        modifier = Modifier
                            .weight(sectionWeight)
                            .fillMaxHeight()
                            .background(if (isActive) baseColor else baseColor.copy(alpha = 0.55f))
                            .then(
                                if (isActive) {
                                    Modifier.border(2.dp, Color.White, RoundedCornerShape(3.dp))
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { onJumpToSection(section.index) },
                    )
                }
            }

            // Live playhead cursor across the entire song timeline
            if (durationMs > 0L) {
                val frac = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0.005f, 0.995f)
                Row(modifier = Modifier.fillMaxSize()) {
                    Spacer(modifier = Modifier.weight(frac))
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(Color.White),
                    )
                    Spacer(modifier = Modifier.weight((1f - frac).coerceAtLeast(0.005f)))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZoneLegendDot(calmColor, "Pomalá")
                ZoneLegendDot(flowColor, "Flow")
                ZoneLegendDot(dropColor, "Drop")
            }
            Text(
                text = "Ťukni na blok = skok",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ZoneLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. G-Force Left / Right (Klopka)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dirLabel = when {
                state.gForceInput < -0.1f -> "Vľavo (${formatSigned(state.gForceInput)} G)"
                state.gForceInput > 0.1f -> "Vpravo (${formatSigned(state.gForceInput)} G)"
                else -> "Rovno (0.00 G)"
            }
            Text(
                text = "G-Force (Klopka): $dirLabel",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedButton(onClick = { onGForceChange(0f) }) {
                Text("Stred")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("L", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Slider(
                value = state.gForceInput,
                onValueChange = onGForceChange,
                valueRange = -1f..1f,
                modifier = Modifier.weight(1f),
            )
            Text("R", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }

        // 2. Speed meter + Brake / Accelerate press-and-hold buttons
        MetricRow(
            label = "Simulovaná rýchlosť",
            value = "${(state.speedIndex * 100f).roundToInt()} %",
        )
        LinearProgressIndicator(
            progress = { state.speedIndex.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HoldActionPad(
                title = "BRZDIŤ",
                subtitle = if (state.isBraking) "Brzdím…" else "Podrž / ťukni",
                containerColor = if (state.isBraking) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.errorContainer
                },
                contentColor = if (state.isBraking) {
                    MaterialTheme.colorScheme.onError
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
                onPress = { onBrakeChanged(true) },
                onRelease = { onBrakeChanged(false) },
                modifier = Modifier.weight(1f),
            )
            HoldActionPad(
                title = "ZRÝCHLIŤ",
                subtitle = if (state.isAccelerating) "Pridávam…" else "Podrž / ťukni",
                containerColor = if (state.isAccelerating) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (state.isAccelerating) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                onPress = { onAccelerateChanged(true) },
                onRelease = { onAccelerateChanged(false) },
                modifier = Modifier.weight(1f),
            )
        }

        // 3. 3-stage Jump button: Hold = Takeoff Lip -> Release = Airtime -> Press = Landing Drop
        val (jumpTitle, jumpSubtitle, jumpBg, jumpFg) = when (state.jumpPhase) {
            ManualJumpPhase.GROUND -> Quadruple(
                "SKOK",
                "Podrž = nájazd na odraz · Pusti = let",
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.onSecondaryContainer,
            )

            ManualJumpPhase.TAKEOFF_LIP -> Quadruple(
                "NA ODRAZE (KLOPKA SKOKU)",
                "PUSTI prst pre odraz do vzduchu!",
                MaterialTheme.colorScheme.secondary,
                MaterialTheme.colorScheme.onSecondary,
            )

            ManualJumpPhase.AIRTIME -> Quadruple(
                "LETÍŠ VO VZDUCHU (${state.airtimeMs} ms)",
                "STLAČ pre DOPAD (Drop)!",
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.onPrimary,
            )

            ManualJumpPhase.LANDING_DROP -> Quadruple(
                "DOPAD / DROP!",
                "Bicie a basa na 100 %!",
                MaterialTheme.colorScheme.tertiary,
                MaterialTheme.colorScheme.onTertiary,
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

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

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
        tonalElevation = 2.dp,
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
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SensorAvailabilityRow(availability: SensorAvailability) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SensorChip("Accel", availability.hasAccelerometer)
        SensorChip("Linear", availability.hasLinearAcceleration, fallbackLabel = "Linear (fallback)")
        SensorChip("Gyro", availability.hasGyroscope)
        SensorChip("Barometer", availability.hasBarometer, fallbackLabel = "Barometer (chýba)")
    }
}

@Composable
private fun SensorChip(
    label: String,
    available: Boolean,
    fallbackLabel: String? = null,
) {
    val text = if (available) "$label OK" else (fallbackLabel ?: "$label chýba")
    val containerColor = if (available) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val labelColor = if (available) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    AssistChip(
        onClick = {},
        label = { Text(text, style = MaterialTheme.typography.labelMedium) },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = containerColor,
            labelColor = labelColor,
        ),
    )
}

@Composable
private fun AudioMixPreviewCard(mix: AudioMixState) {
    val (containerColor, contentColor) = when (mix.ridePhase) {
        TrailRidePhase.AIRTIME ->
            MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary

        TrailRidePhase.LANDING_DROP ->
            MaterialTheme.colorScheme.tertiary to MaterialTheme.colorScheme.onTertiary

        TrailRidePhase.FULL_GAS ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer

        TrailRidePhase.BERM, TrailRidePhase.TECH_BRAKING, TrailRidePhase.TAKEOFF_LIP ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer

        TrailRidePhase.FLOW, TrailRidePhase.IDLE ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "AKTÍVNY AUDIO MIX (PSYCHOAKUSTICKÉ DSP)",
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
            )
            Text(
                text = mix.ridePhase.label,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor,
            )

            StemBar("Drums", mix.drumsVolume, contentColor)
            StemBar("Bass", mix.bassVolume, contentColor)
            StemBar("Vocals", mix.vocalsVolume, contentColor)
            StemBar("Other", mix.otherVolume, contentColor)

            Spacer(modifier = Modifier.height(2.dp))
            HorizontalDivider(color = contentColor.copy(alpha = 0.25f))
            Spacer(modifier = Modifier.height(2.dp))

            val logProgress = (
                (ln(mix.lowPassCutoffHz.coerceIn(500f, 20000f)) - ln(500f)) /
                    (ln(20000f) - ln(500f))
                ).coerceIn(0f, 1f)
            val cutoffLabel = if (mix.lowPassCutoffHz >= 1000f) {
                "${format1(mix.lowPassCutoffHz / 1000f)} kHz"
            } else {
                "${mix.lowPassCutoffHz.roundToInt()} Hz"
            }
            MetricRow("Low-Pass / High-Pass", "$cutoffLabel · HP ${mix.highPassCutoffHz.roundToInt()} Hz", contentColor)
            LinearProgressIndicator(
                progress = { logProgress },
                modifier = Modifier.fillMaxWidth(),
            )

            val leftPct = ((0.5f - (mix.stereoPan * 0.5f)) * 100f).roundToInt()
            val rightPct = 100 - leftPct
            MetricRow(
                label = "Klopka (Pan · Tlak/Haas)",
                value = "L $leftPct% / R $rightPct% · ${(mix.bermPressure * 100f).roundToInt()}%",
                color = contentColor,
            )
            PanIndicatorBar(pan = mix.stereoPan, accentColor = contentColor)

            val tempoPct = (mix.tempoMultiplier - 1f) * 100f
            MetricRow(
                label = "Tempo (BPM · pitch OK)",
                value = "${format2(mix.tempoMultiplier)}x (${formatSigned1(tempoPct)} %)",
                color = contentColor,
            )
            MetricRow(
                label = "Hall Reverb · Šírka sterea",
                value = "${(mix.reverbMix * 100f).roundToInt()} % · ${(mix.stereoWidth * 100f).roundToInt()} %",
                color = contentColor,
            )
            MetricRow(
                label = "Napätie (Drive) · Drop Punch",
                value = "${(mix.tensionDrive * 100f).roundToInt()} % · ${(mix.dropPunch * 100f).roundToInt()} %",
                color = contentColor,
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
            color = color,
            modifier = Modifier.width(56.dp),
        )
        LinearProgressIndicator(
            progress = { level.coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${(level * 100f).roundToInt()}%",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = color,
            modifier = Modifier.width(40.dp),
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
        Text("L", style = MaterialTheme.typography.labelSmall, color = accentColor)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(accentColor.copy(alpha = 0.2f)),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(accentColor.copy(alpha = 0.5f)),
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
        Text("R", style = MaterialTheme.typography.labelSmall, color = accentColor)
    }
}

@Composable
private fun GravityEngineCard(
    gravity: GravityState,
    hasBarometer: Boolean,
    pressureHpa: Float?,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "1. GRAVITY ENGINE · SKOK, DOPAD & KLESANIE",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            MetricRow(
                label = "Surové |a|",
                value = "${format2(gravity.totalAccelMps2)} m/s² (${format2(gravity.totalAccelMps2 / 9.81f)} G)",
            )
            MetricRow(
                label = "Min / Max |a|",
                value = "${gravity.minAccelSinceReset?.let(::format2) ?: "--"} / ${gravity.maxAccelSinceReset?.let(::format2) ?: "--"} m/s²",
            )
            MetricRow(
                label = "Free-fall max / Posledný skok",
                value = "${gravity.longestFreeFallMsSinceReset} ms / ${gravity.lastJumpDurationMs} ms",
            )
            MetricRow(
                label = "Posledný dopad",
                value = if (gravity.lastLandingImpactMps2 > 0f) {
                    "${format1(gravity.lastLandingImpactMps2)} m/s²"
                } else {
                    "--"
                },
            )
            if (hasBarometer) {
                MetricRow(
                    label = "Barometer / Klesanie",
                    value = "${pressureHpa?.let(::format1) ?: "--"} hPa · ${gravity.verticalSpeedMps?.let(::format2) ?: "--"} m/s",
                )
            } else {
                Text(
                    text = "Barometer chýba – používa sa bezpečný fallback (akcelerometer + RMS).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GForceEngineCard(gForce: GForceState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "2. G-FORCE ENGINE · KLOPKY & BRZDENIE",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            MetricRow(
                label = "Otáčanie (yaw okolo gravitácie)",
                value = "${formatSigned(gForce.verticalYawRateRadPerSec)} rad/s",
            )
            MetricRow(
                label = "Extra preťaženie (+G)",
                value = "+${format2(gForce.excessG)} G",
            )
            MetricRow(
                label = "Klopka aktívna / Pan",
                value = "${if (gForce.isBermActive) "ÁNO" else "nie"} (${formatSigned(gForce.bermPan)})",
            )
            MetricRow(
                label = "Nárazy / Brzdenie (Tech)",
                value = "${(gForce.shockIntensity * 100f).roundToInt()} %${if (gForce.isTechBraking) " · TECH" else ""}",
            )
            LinearProgressIndicator(
                progress = { gForce.shockIntensity.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RhythmEngineCard(rhythm: RhythmState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "3. RHYTHM ENGINE · VIBRÁCIE & RÝCHLOSŤ",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            MetricRow(
                label = "RMS vibrácií (0,5 s)",
                value = "${format2(rhythm.vibrationRms)} m/s²",
            )
            MetricRow(
                label = "Speed Index",
                value = "${(rhythm.speedIndex * 100f).roundToInt()} %${if (rhythm.isFullGas) " · FULL GAS" else ""}",
            )
            LinearProgressIndicator(
                progress = { rhythm.speedIndex.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RawAxesCard(snapshot: SensorSnapshot) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "SUROVÉ OSI SENZOROV",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            AxisBlock("Accelerometer (m/s²)", snapshot.accelerometer)
            HorizontalDivider()
            AxisBlock(
                if (snapshot.availability.hasLinearAcceleration) {
                    "Linear Acceleration (m/s²)"
                } else {
                    "Linear Acceleration – fallback (m/s²)"
                },
                snapshot.linearAcceleration,
            )
            HorizontalDivider()
            AxisBlock("Gyroscope (rad/s)", snapshot.gyroscope)
        }
    }
}

@Composable
private fun AxisBlock(title: String, vec: Vec3) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "X: ${formatSigned(vec.x)}   Y: ${formatSigned(vec.y)}   Z: ${formatSigned(vec.z)}   |v|: ${format2(vec.magnitude)}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun MetricRow(
    label: String,
    value: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = color,
        )
    }
}

private fun format1(value: Float): String = String.format(Locale.US, "%.1f", value)
private fun format2(value: Float): String = String.format(Locale.US, "%.2f", value)
private fun formatSigned(value: Float): String = String.format(Locale.US, "%+6.2f", value)
private fun formatSigned1(value: Float): String = String.format(Locale.US, "%+.1f", value)

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}

@Preview(showBackground = true)
@Composable
private fun SensorDebugScreenPreview() {
    val previewMix = AudioMixState(
        drumsVolume = 0.78f,
        bassVolume = 0.85f,
        vocalsVolume = 0.94f,
        otherVolume = 0.88f,
        lowPassCutoffHz = 9600f,
        stereoPan = 0.34f,
        tempoMultiplier = 1.02f,
        reverbMix = 0f,
        ridePhase = TrailRidePhase.BERM,
    )
    SoundOfSportTheme {
        SensorDebugScreen(
            output = TrailEngineOutput(
                snapshot = SensorSnapshot(
                    accelerometer = Vec3(0.12f, 11.8f, 0.45f),
                    linearAcceleration = Vec3(2.1f, -0.8f, 1.4f),
                    gyroscope = Vec3(0.05f, -1.2f, 0.11f),
                    pressureHpa = 992.45f,
                    availability = SensorAvailability(
                        hasAccelerometer = true,
                        hasLinearAcceleration = true,
                        hasGyroscope = true,
                        hasBarometer = true,
                    ),
                ),
                sampleRateHz = 50.0f,
                gravity = GravityState(totalAccelMps2 = 11.82f),
                gForce = GForceState(bermPan = 0.34f, isBermActive = true),
                rhythm = RhythmState(vibrationRms = 4.6f, speedIndex = 0.56f, isMoving = true),
                audioMix = previewMix,
            ),
            audioState = AudioPlayerUiState(
                isPrepared = true,
                isPlaying = true,
                positionMs = 42_000L,
                durationMs = 195_000L,
            ),
            controlMode = AudioControlMode.MANUAL,
            effectiveMix = previewMix,
            manualState = ManualSimulatorState(
                gForceInput = 0.65f,
                speedIndex = 0.56f,
                jumpPhase = ManualJumpPhase.GROUND,
                audioMix = previewMix,
            ),
            isListening = true,
            isBackgroundServiceRunning = true,
            onToggleListening = {},
            onResetPeaks = {},
            onStopBackgroundService = {},
            onTogglePlayPause = {},
            onRestartAudio = {},
            onSelectTrack = {},
            onAddTrackClick = {},
            onDeleteTrack = {},
            onStructureModeChange = {},
            onSynthFxToggle = {},
            onJumpToSection = {},
            onControlModeChange = {},
            onManualGForceChange = {},
            onManualAccelerateChanged = {},
            onManualBrakeChanged = {},
            onManualJumpPress = {},
            onManualJumpRelease = {},
        )
    }
}
