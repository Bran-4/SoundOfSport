package com.example.soundofsport.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.soundofsport.audio.AudioPlayerUiState
import com.example.soundofsport.audio.LibraryTrack
import com.example.soundofsport.engine.model.PlaybackStructureMode
import com.example.soundofsport.engine.model.SongStructureMap
import com.example.soundofsport.engine.model.SongZoneType
import com.example.soundofsport.engine.model.TrailRidePhase
import com.example.soundofsport.ui.theme.PhaseAirtimeCyan
import com.example.soundofsport.ui.theme.PhaseBermPurple
import com.example.soundofsport.ui.theme.PhaseBrakingAmber
import com.example.soundofsport.ui.theme.SpotifyBlack
import com.example.soundofsport.ui.theme.SpotifyCard
import com.example.soundofsport.ui.theme.SpotifyCardElevated
import com.example.soundofsport.ui.theme.SpotifyGreen
import com.example.soundofsport.ui.theme.SpotifyGreenBright
import com.example.soundofsport.ui.theme.SpotifyOutline
import com.example.soundofsport.ui.theme.SpotifySurface
import com.example.soundofsport.ui.theme.SpotifyTextMuted
import com.example.soundofsport.ui.theme.SpotifyTextPrimary
import com.example.soundofsport.ui.theme.SpotifyTextSecondary
import com.example.soundofsport.ui.theme.ZoneCalmGreen
import com.example.soundofsport.ui.theme.ZoneDropRed
import com.example.soundofsport.ui.theme.ZoneFlowOrange
import java.util.Locale
import kotlin.math.abs

/**
 * Deterministic vibrant gradient artwork for each track in the Spotify-style library.
 */
@Composable
fun TrackArtworkTile(
    track: LibraryTrack?,
    isPlaying: Boolean,
    isSelected: Boolean,
    size: Dp = 52.dp,
    cornerRadius: Dp = 8.dp,
    modifier: Modifier = Modifier,
) {
    val palette = remember(track?.id) {
        val hash = abs((track?.id ?: "stock").hashCode())
        val palettes = listOf(
            listOf(Color(0xFF1DB954), Color(0xFF0A3D20)),
            listOf(Color(0xFFFF6B35), Color(0xFF4A151B)),
            listOf(Color(0xFF3B82F6), Color(0xFF1E1B4B)),
            listOf(Color(0xFFA855F7), Color(0xFF2E1065)),
            listOf(Color(0xFFF59E0B), Color(0xFF451A03)),
            listOf(Color(0xFF06B6D4), Color(0xFF083344)),
        )
        if (track?.isBuiltIn == true) {
            listOf(Color(0xFF1DB954), Color(0xFF0E3B22), Color(0xFF121212))
        } else {
            palettes[hash % palettes.size]
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(palette))
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = 1.5.dp,
                        color = SpotifyGreenBright.copy(alpha = if (isPlaying) 0.95f else 0.55f),
                        shape = RoundedCornerShape(cornerRadius),
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        WaveformGlyph(
            tint = Color.White.copy(alpha = if (isPlaying) 1f else 0.85f),
            size = size * 0.48f,
        )
    }
}

/**
 * Spotify-style interactive Song Structure Timeline showing green (CALM), orange (FLOW),
 * and red (DROP) zones with a live white playhead.
 * Tapping or dragging anywhere on the bar jumps smoothly to that exact spot in the song!
 */
@Composable
fun InteractiveSongTimeline(
    map: SongStructureMap?,
    positionMs: Long,
    durationMs: Long,
    activeSectionIndex: Int,
    activeZone: SongZoneType?,
    isDjTransitioning: Boolean,
    remixJumpCount: Int,
    onSeekFraction: (Float) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val liveFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayFraction = if (isDragging) dragFraction else liveFraction
    val displayMs = if (isDragging) (dragFraction * durationMs).toLong() else positionMs

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
    ) {
        // Header info: BPM, active zone badge, DJ transition status
        if (map != null && !compact) {
            val activeSection = map.sections.getOrNull(activeSectionIndex)
            val zoneColor = zoneColorFor(activeZone)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = zoneColor.copy(alpha = 0.20f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.border(
                            1.dp,
                            zoneColor.copy(alpha = 0.7f),
                            RoundedCornerShape(50),
                        ),
                    ) {
                        Text(
                            text = if (isDjTransitioning) {
                                "DJ MIX…"
                            } else {
                                "${activeZone?.label ?: "--"} · #${activeSectionIndex + 1}"
                            },
                            color = zoneColor,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        text = "${formatDecimal1(map.bpm)} BPM",
                        style = MaterialTheme.typography.labelMedium,
                        color = SpotifyTextSecondary,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                Text(
                    text = activeSection?.let {
                        "${formatTrackTime(it.startMs)}–${formatTrackTime(it.endMs)} · ${remixJumpCount}×"
                    } ?: "${remixJumpCount}×",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotifyTextSecondary,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        // Interactive Colored Timeline Bar (Tap or Drag anywhere!)
        val barHeight = if (compact) 18.dp else 30.dp
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 28.dp else 44.dp)
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (size.width > 0) {
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onSeekFraction(frac)
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (size.width > 0) {
                                isDragging = true
                                dragFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            if (size.width > 0) {
                                dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            }
                        },
                        onDragEnd = {
                            if (isDragging) {
                                onSeekFraction(dragFraction)
                                isDragging = false
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                        },
                    )
                },
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight),
            ) {
                val w = size.width
                val h = size.height
                val corner = CornerRadius(h * 0.35f, h * 0.35f)
                val playX = (w * displayFraction).coerceIn(0f, w)

                if (map != null && map.sections.isNotEmpty() && map.totalFrames > 0) {
                    val gapPx = 2.dp.toPx()
                    map.sections.forEach { section ->
                        val startFrac = (section.startFrame.toFloat() / map.totalFrames.toFloat()).coerceIn(0f, 1f)
                        val endFrac = (section.endFrame.toFloat() / map.totalFrames.toFloat()).coerceIn(startFrac, 1f)
                        val left = (w * startFrac) + (gapPx * 0.5f)
                        val segW = ((w * (endFrac - startFrac)) - gapPx).coerceAtLeast(2f)
                        val baseColor = zoneColorFor(section.zone)
                        val isActive = section.index == activeSectionIndex

                        // Dim sections ahead slightly, brighten active & played zones
                        val alpha = when {
                            isActive -> 1.0f
                            (left + segW) <= playX -> 0.80f
                            else -> 0.45f
                        }

                        drawRoundRect(
                            color = baseColor.copy(alpha = alpha),
                            topLeft = Offset(left, 0f),
                            size = Size(segW, h),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        )

                        if (isActive && !compact) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.85f),
                                topLeft = Offset(left, 0f),
                                size = Size(segW, h),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
                            )
                        }
                    }
                } else {
                    // Fallback bar before structure map finishes
                    drawRoundRect(
                        color = SpotifyCardElevated,
                        topLeft = Offset.Zero,
                        size = Size(w, h),
                        cornerRadius = corner,
                    )
                    drawRoundRect(
                        color = SpotifyGreen,
                        topLeft = Offset.Zero,
                        size = Size(playX, h),
                        cornerRadius = corner,
                    )
                }

                // Crisp white playhead needle + thumb
                val needleW = if (compact) 2.5.dp.toPx() else 3.dp.toPx()
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset((playX - (needleW * 0.5f)).coerceIn(0f, w - needleW), -2.dp.toPx()),
                    size = Size(needleW, h + 4.dp.toPx()),
                    cornerRadius = CornerRadius(needleW, needleW),
                )
                if (!compact) {
                    drawCircle(
                        color = Color.White,
                        radius = if (isDragging) 8.dp.toPx() else 6.dp.toPx(),
                        center = Offset(playX.coerceIn(6.dp.toPx(), w - 6.dp.toPx()), h * 0.5f),
                    )
                }
            }
        }

        // Time stamps row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatTrackTime(displayMs),
                style = MaterialTheme.typography.labelSmall,
                color = SpotifyTextSecondary,
                fontFamily = FontFamily.Monospace,
            )

            if (!compact && map != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ZoneLegendChip(ZoneCalmGreen, "Pomalá")
                    ZoneLegendChip(ZoneFlowOrange, "Flow")
                    ZoneLegendChip(ZoneDropRed, "Drop")
                }
            }

            Text(
                text = formatTrackTime(durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = SpotifyTextSecondary,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun ZoneLegendChip(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SpotifyTextSecondary,
        )
    }
}

/**
 * Floating Spotify-style Mini-Player bar docked above the bottom navigation bar.
 */
@Composable
fun SpotifyMiniPlayerBar(
    track: LibraryTrack?,
    audioState: AudioPlayerUiState,
    ridePhase: TrailRidePhase,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zoneColor = zoneColorFor(audioState.activeZone)
    val progress = if (audioState.durationMs > 0L) {
        (audioState.positionMs.toFloat() / audioState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        color = SpotifyCardElevated,
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clickable(onClick = onOpenNowPlaying),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TrackArtworkTile(
                    track = track,
                    isPlaying = audioState.isPlaying,
                    isSelected = true,
                    size = 42.dp,
                    cornerRadius = 6.dp,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = track?.title ?: "Žiadna skladba",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = SpotifyTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(phaseAccentColor(ridePhase)),
                        )
                        Text(
                            text = if (audioState.isPreparing) {
                                audioState.statusMessage ?: "Načítavam…"
                            } else {
                                "${ridePhaseLabel(ridePhase)} · ${if (audioState.isLoopEnabled) "Loop ∞" else "Normálny"}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = SpotifyTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    color = SpotifyGreen,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(38.dp)
                        .clickable(enabled = audioState.isPrepared, onClick = onTogglePlayPause),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (audioState.isPlaying) {
                            PauseGlyph(tint = Color.Black, size = 18.dp)
                        } else {
                            PlayGlyph(tint = Color.Black, size = 18.dp)
                        }
                    }
                }
            }

            // Thin Spotify progress strip at bottom of mini player (colored by active song zone!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(SpotifyOutline),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(zoneColor),
                )
            }
        }
    }
}

/**
 * Top bar Mode Pill that opens the Mode & Quick Settings Menu from any screen.
 */
@Composable
fun ModeMenuPill(
    controlMode: AudioControlMode,
    isBackgroundServiceRunning: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (controlMode == AudioControlMode.SENSORS) SpotifyGreen else ZoneFlowOrange
    val label = if (controlMode == AudioControlMode.SENSORS) {
        "Živé senzory"
    } else {
        "Simulátor"
    }

    Surface(
        color = SpotifyCard,
        shape = RoundedCornerShape(50),
        modifier = modifier
            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(50))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Text(
                text = if (isBackgroundServiceRunning) "$label · BG" else label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = SpotifyTextPrimary,
            )
            ChevronDownGlyph(tint = SpotifyTextSecondary, size = 14.dp)
        }
    }
}

/**
 * Spotify-style Bottom Sheet Menu to switch between Final Sensor Mode and Manual Simulator,
 * plus quick access to Loop / Normal, Dynamic Remix / Linear, Drop Boom, and Background Service.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeAndSettingsSheet(
    controlMode: AudioControlMode,
    audioState: AudioPlayerUiState,
    isListening: Boolean,
    isBackgroundServiceRunning: Boolean,
    onDismiss: () -> Unit,
    onSelectControlMode: (AudioControlMode) -> Unit,
    onStructureModeChange: (PlaybackStructureMode) -> Unit,
    onLoopToggle: (Boolean) -> Unit,
    onSynthFxToggle: (Boolean) -> Unit,
    onToggleListening: () -> Unit,
    onStopBackgroundService: () -> Unit,
    onOpenSimulatorTab: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifySurface,
        contentColor = SpotifyTextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Režim jazdy & Nastavenia",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = SpotifyTextPrimary,
            )

            // Mode 1: Final Live Sensors Mode
            ModeOptionCard(
                title = "Živé senzory (Finálny režim)",
                subtitle = "Reálne senzory mobilu (akcelerometer, gyroskop, barometer) riadia hudbu na traile.",
                accent = SpotifyGreen,
                isSelected = controlMode == AudioControlMode.SENSORS,
                onClick = {
                    onSelectControlMode(AudioControlMode.SENSORS)
                    onDismiss()
                },
            )

            // Mode 2: Manual Simulator Mode
            ModeOptionCard(
                title = "Manuálny simulátor (Test doma)",
                subtitle = "Interaktívne tlačidlá pre klopky (G-Force), zrýchlenie, brzdu a 3-fázový skok so slúchadlami.",
                accent = ZoneFlowOrange,
                isSelected = controlMode == AudioControlMode.MANUAL,
                onClick = {
                    onSelectControlMode(AudioControlMode.MANUAL)
                    onOpenSimulatorTab()
                    onDismiss()
                },
            )

            HorizontalDivider(color = SpotifyOutline)

            // Quick Audio & Playback Toggles
            SheetSwitchRow(
                title = "Loop režim (nekonečné prehrávanie)",
                subtitle = if (audioState.isLoopEnabled) {
                    "Skladba hrá stále dookola (∞)"
                } else {
                    "Normálny režim: dohrá do konca a prejde na ďalšiu"
                },
                checked = audioState.isLoopEnabled,
                onCheckedChange = onLoopToggle,
            )

            SheetSwitchRow(
                title = "Dynamic Remix (DJ prechody)",
                subtitle = if (audioState.structureMode == PlaybackStructureMode.DYNAMIC_REMIX) {
                    "4-dobové DJ prechody medzi Pomalou / Flow / Drop zónou"
                } else {
                    "Lineárny režim: skladba ide rad za radom bez skokov"
                },
                checked = audioState.structureMode == PlaybackStructureMode.DYNAMIC_REMIX,
                onCheckedChange = { dynamic ->
                    onStructureModeChange(
                        if (dynamic) PlaybackStructureMode.DYNAMIC_REMIX else PlaybackStructureMode.LINEAR,
                    )
                },
            )

            SheetSwitchRow(
                title = "Drop Boom (808 dopad)",
                subtitle = "Čistý sub-basový úder pri dopade zo skoku (0 % šumu)",
                checked = audioState.synthFxEnabled,
                onCheckedChange = onSynthFxToggle,
            )

            SheetSwitchRow(
                title = "Snímanie senzorov",
                subtitle = if (isListening) "Aktívne (~50 Hz)" else "Pozastavené",
                checked = isListening,
                onCheckedChange = { onToggleListening() },
            )

            if (isBackgroundServiceRunning) {
                HorizontalDivider(color = SpotifyOutline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Služba na pozadí aktívna",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = SpotifyGreenBright,
                        )
                        Text(
                            text = "Hudba a senzory bežia aj so zhasnutým displejom",
                            style = MaterialTheme.typography.labelSmall,
                            color = SpotifyTextSecondary,
                        )
                    }
                    TextButton(
                        onClick = {
                            onStopBackgroundService()
                            onDismiss()
                        },
                    ) {
                        Text("Ukončiť", color = ZoneDropRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeOptionCard(
    title: String,
    subtitle: String,
    accent: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (isSelected) accent.copy(alpha = 0.14f) else SpotifyCard,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) accent else SpotifyOutline,
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .border(2.dp, if (isSelected) accent else SpotifyTextMuted, CircleShape),
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) accent else SpotifyTextPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotifyTextSecondary,
                )
            }
        }
    }
}

@Composable
private fun SheetSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = SpotifyTextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = SpotifyTextSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = SpotifyGreen,
                uncheckedThumbColor = SpotifyTextSecondary,
                uncheckedTrackColor = SpotifyCardElevated,
            ),
        )
    }
}

fun zoneColorFor(zone: SongZoneType?): Color = when (zone) {
    SongZoneType.CALM -> ZoneCalmGreen
    SongZoneType.FLOW -> ZoneFlowOrange
    SongZoneType.DROP -> ZoneDropRed
    null -> SpotifyGreen
}

fun phaseAccentColor(phase: TrailRidePhase): Color = when (phase) {
    TrailRidePhase.AIRTIME -> PhaseAirtimeCyan
    TrailRidePhase.LANDING_DROP -> ZoneDropRed
    TrailRidePhase.TAKEOFF_LIP -> PhaseBermPurple
    TrailRidePhase.FULL_GAS -> SpotifyGreenBright
    TrailRidePhase.BERM -> PhaseBermPurple
    TrailRidePhase.TECH_BRAKING -> PhaseBrakingAmber
    TrailRidePhase.FLOW -> ZoneFlowOrange
    TrailRidePhase.IDLE -> SpotifyTextSecondary
}

fun ridePhaseLabel(phase: TrailRidePhase): String = when (phase) {
    TrailRidePhase.AIRTIME -> "SKOK / AIRTIME"
    TrailRidePhase.LANDING_DROP -> "DOPAD / DROP!"
    TrailRidePhase.TAKEOFF_LIP -> "ODRAZ (KLOPKA SKOKU)"
    TrailRidePhase.FULL_GAS -> "FULL GAS"
    TrailRidePhase.BERM -> "KLOPKA (BERM)"
    TrailRidePhase.TECH_BRAKING -> "TECH / BRZDENIE"
    TrailRidePhase.FLOW -> "FLOW JAZDA"
    TrailRidePhase.IDLE -> "ŠTART / STÁTIE"
}

fun formatTrackTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}

fun formatDecimal1(value: Float): String = String.format(Locale.US, "%.1f", value)
fun formatDecimal2(value: Float): String = String.format(Locale.US, "%.2f", value)
fun formatSigned2(value: Float): String = String.format(Locale.US, "%+.2f", value)
fun formatSigned1(value: Float): String = String.format(Locale.US, "%+.1f", value)
fun formatFileSizeMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
