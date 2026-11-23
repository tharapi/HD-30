package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.audio.TunerMeasurement
import com.example.audio.TunerPitchAnalyzer
import com.example.audio.TunerPitchReadout
import com.example.model.PitchTheory
import com.example.model.TemperamentMode
import com.example.model.TranspositionKey
import com.example.ui.HarmonyUiState
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceBright
import com.example.ui.theme.CrispOffWhite
import com.example.ui.theme.DownbeatCrimson
import com.example.ui.theme.ElectricSky
import com.example.ui.theme.ElectricSkyContainer
import com.example.ui.theme.HardwareBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LcdBorder
import com.example.ui.theme.LcdMidnight
import com.example.ui.theme.MutedSlateText
import com.example.ui.theme.PitchEmerald
import com.example.ui.theme.StudioCharcoal
import com.example.ui.theme.WarmAmber
import com.example.ui.theme.WarmAmberContainer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class ReferenceDronePreset(
    val label: String,
    val concertMidi: Int
)

private val ORCHESTRA_TUNING_DRONES = listOf(
    ReferenceDronePreset("Concert Bb", 58),
    ReferenceDronePreset("Concert A", 69),
    ReferenceDronePreset("Concert F", 65),
    ReferenceDronePreset("Concert C", 60)
)

@Composable
fun TunerPanel(
    harmonyState: HarmonyUiState,
    tunerState: TunerMeasurement,
    onStartTuner: () -> Unit,
    onStopTuner: () -> Unit,
    onReferencePitchChanged: (Double) -> Unit,
    onAdjustPitch: (Double) -> Unit,
    onTranspositionSelected: (TranspositionKey) -> Unit,
    onTemperamentSelected: (TemperamentMode) -> Unit,
    onToggleReferenceConcertMidi: (Int) -> Unit,
    onStopReferenceTone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var permissionDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionDenied = false
            onStartTuner()
        } else {
            permissionDenied = true
        }
    }

    // Automatically release microphone when navigating away from the Tuner screen
    DisposableEffect(Unit) {
        onDispose {
            onStopTuner()
        }
    }

    val readout: TunerPitchReadout? = remember(
        tunerState.isSignalDetected,
        tunerState.frequencyHz,
        harmonyState.referencePitchHz,
        harmonyState.transposition,
        harmonyState.temperament,
        harmonyState.effectiveRootIndex
    ) {
        if (tunerState.isSignalDetected && tunerState.frequencyHz > 0.0) {
            TunerPitchAnalyzer.analyzePitch(
                detectedHz = tunerState.frequencyHz,
                referenceA4Hz = harmonyState.referencePitchHz,
                transposition = harmonyState.transposition,
                temperament = harmonyState.temperament,
                rootPitchClass = harmonyState.effectiveRootIndex
            )
        } else {
            null
        }
    }

    fun requestOrStartTuner() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            permissionDenied = false
            onStartTuner()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val activeSoundingMidis = remember(harmonyState.activePitchInfos) {
        harmonyState.activePitchInfos.map { it.soundingMidi }.toSet()
    }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Primary Backlit Chromatic & Pure Orchestra Tuner LCD Deck
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = LcdMidnight,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.5.dp, LcdBorder),
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header row: Tuner title + Start/Stop Mic button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = if (tunerState.isListening) PitchEmerald else ElectricSky,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "CHROMATIC & PURE TUNER",
                                style = MaterialTheme.typography.titleSmall,
                                color = CrispOffWhite
                            )
                            Text(
                                text = "A4 = ${String.format(Locale.US, "%.1f", harmonyState.referencePitchHz)} Hz · Key ${harmonyState.transposition.shortLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedSlateText
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (tunerState.isListening) onStopTuner() else requestOrStartTuner()
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("tuner_toggle_mic_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (tunerState.isListening) DownbeatCrimson else PitchEmerald,
                            contentColor = StudioCharcoal
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Icon(
                            imageVector = if (tunerState.isListening) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = stringResource(R.string.cd_tuner_mic),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (tunerState.isListening) R.string.tuner_stop else R.string.tuner_start
                            ),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                // Error / Permission Notice Banner
                if (permissionDenied || tunerState.errorMessage != null) {
                    Surface(
                        color = DownbeatCrimson.copy(alpha = 0.16f),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, DownbeatCrimson.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = tunerState.errorMessage
                                    ?: "Microphone permission is required to listen to your instrument.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CrispOffWhite,
                                modifier = Modifier.weight(1f)
                            )
                            if (permissionDenied) {
                                Spacer(modifier = Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = { requestOrStartTuner() },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("tuner_retry_permission_button"),
                                    border = BorderStroke(1.dp, DownbeatCrimson),
                                    contentPadding = PaddingValues(horizontal = 10.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.tuner_grant_permission),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = DownbeatCrimson
                                    )
                                }
                            }
                        }
                    }
                }

                // Flat / In-Tune / Sharp Triple LED Strip
                TunerStatusLedRow(
                    readout = readout,
                    isPureMode = harmonyState.temperament == TemperamentMode.PURE
                )

                // Semicircular Precision Analog Needle Gauge (-50¢ .. +50¢)
                val gaugeCd = stringResource(R.string.cd_tuner_gauge)
                TunerNeedleGauge(
                    centsOffset = readout?.centsFromEt?.toFloat() ?: 0f,
                    isSignalActive = readout != null,
                    isInTune = if (harmonyState.temperament == TemperamentMode.PURE) {
                        readout?.isInTunePure == true
                    } else {
                        readout?.isInTuneEt == true
                    },
                    pureTargetCents = readout?.pureTargetCentsFromEt?.toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(178.dp)
                        .semantics { contentDescription = gaugeCd }
                        .testTag("tuner_needle_gauge")
                )

                // Giant Detected Note + Written/Concert + Telemetry Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Left: Detected Frequency & Target Frequency
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "DETECTED",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedSlateText
                        )
                        Text(
                            text = if (readout != null) {
                                String.format(Locale.US, "%.1f Hz", readout.detectedFrequencyHz)
                            } else {
                                "---.- Hz"
                            },
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = ElectricSky
                        )
                        Text(
                            text = if (readout != null) {
                                "ET ${String.format(Locale.US, "%.1f", readout.targetEtFrequencyHz)} Hz"
                            } else {
                                if (tunerState.isListening) "Listening..." else "Mic Off"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedSlateText
                        )
                    }

                    // Center: Giant Note Readout
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        val noteColor = when {
                            readout == null -> MutedSlateText.copy(alpha = 0.55f)
                            (harmonyState.temperament == TemperamentMode.PURE && readout.isInTunePure) ||
                                (harmonyState.temperament == TemperamentMode.EQUAL && readout.isInTuneEt) -> PitchEmerald
                            else -> CrispOffWhite
                        }
                        Text(
                            text = readout?.writtenNoteName ?: "--",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 44.sp,
                            lineHeight = 46.sp,
                            color = noteColor,
                            modifier = Modifier.testTag("tuner_detected_note")
                        )
                        if (readout != null && harmonyState.transposition != TranspositionKey.CONCERT_C) {
                            Text(
                                text = "Concert ${readout.soundingNoteName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricSky
                            )
                        } else if (readout != null && readout.pureIntervalName != null && readout.pureTargetCentsFromEt != null) {
                            val sign = if (readout.pureTargetCentsFromEt >= 0.0) "+" else ""
                            Text(
                                text = "Pure ${readout.pureIntervalName} (${sign}${String.format(Locale.US, "%.1f", readout.pureTargetCentsFromEt)}¢)",
                                style = MaterialTheme.typography.labelSmall,
                                color = WarmAmber
                            )
                        } else {
                            Text(
                                text = "M3 -13.7¢ · m3 +15.6¢",
                                style = MaterialTheme.typography.labelSmall,
                                color = WarmAmber.copy(alpha = 0.8f)
                            )
                        }
                    }

                    // Right: Cents Deviation
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "DEVIATION",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedSlateText
                        )
                        val centsStr = if (readout != null) {
                            val sign = if (readout.centsFromEt >= 0.0) "+" else ""
                            String.format(Locale.US, "%s%.1f¢", sign, readout.centsFromEt)
                        } else {
                            "--.-¢"
                        }
                        val isPureMode = harmonyState.temperament == TemperamentMode.PURE &&
                            readout?.pureTargetCentsFromEt != null
                        val effectiveOffset = if (isPureMode && readout != null) {
                            readout.centsFromEt - (readout.pureTargetCentsFromEt ?: 0.0)
                        } else {
                            readout?.centsFromEt ?: 0.0
                        }
                        val isLocked = when {
                            readout == null -> false
                            isPureMode -> readout.isInTunePure
                            else -> readout.isInTuneEt
                        }
                        val centsColor = when {
                            readout == null -> MutedSlateText
                            isLocked -> PitchEmerald
                            effectiveOffset < 0.0 -> ElectricSky
                            else -> DownbeatCrimson
                        }
                        Text(
                            text = centsStr,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = centsColor,
                            modifier = Modifier.testTag("tuner_cents_readout")
                        )
                        Text(
                            text = when {
                                readout == null -> "WAIT"
                                isLocked && isPureMode -> "PURE OK"
                                isLocked -> "IN TUNE"
                                effectiveOffset < 0.0 -> "FLAT ♭"
                                else -> "SHARP ♯"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = centsColor
                        )
                    }
                }

                // Live Mic Input Level Meter Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "INPUT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedSlateText
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(ConsoleSurface)
                    ) {
                        val animatedLevel by animateFloatAsState(
                            targetValue = if (tunerState.isListening) tunerState.rmsLevel else 0f,
                            animationSpec = tween(durationMillis = 80),
                            label = "tuner_rms_bar"
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedLevel.coerceIn(0f, 1f))
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    when {
                                        animatedLevel > 0.85f -> DownbeatCrimson
                                        animatedLevel > 0.15f -> PitchEmerald
                                        else -> ElectricSky
                                    }
                                )
                        )
                    }
                }
            }
        }

        // 2. Reference Tone Comparison (Sound-Back เทียบเสียงด้วยหู)
        ConsoleSectionCard(title = "REFERENCE TONE COMPARISON (SOUND-BACK)") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Tap a concert pitch to sound a steady reference drone while tuning",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlateText
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ORCHESTRA_TUNING_DRONES.forEach { preset ->
                        val isSounding = preset.concertMidi in activeSoundingMidis
                        FilterChip(
                            selected = isSounding,
                            onClick = { onToggleReferenceConcertMidi(preset.concertMidi) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("tuner_drone_${preset.concertMidi}"),
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ConsoleSurface,
                                selectedContainerColor = PitchEmerald.copy(alpha = 0.22f),
                                selectedLabelColor = PitchEmerald,
                                selectedLeadingIconColor = PitchEmerald
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSounding,
                                borderColor = HardwareBorder,
                                selectedBorderColor = PitchEmerald
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val detectedMidi = readout?.soundingMidi
                    val isMatchingDetected = detectedMidi != null && detectedMidi in activeSoundingMidis
                    OutlinedButton(
                        onClick = {
                            if (detectedMidi != null) {
                                onToggleReferenceConcertMidi(detectedMidi)
                            }
                        },
                        enabled = detectedMidi != null,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("tuner_match_detected_button"),
                        border = BorderStroke(
                            1.dp,
                            if (isMatchingDetected) PitchEmerald else ElectricSky.copy(alpha = 0.6f)
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isMatchingDetected) {
                                PitchEmerald.copy(alpha = 0.18f)
                            } else {
                                ElectricSkyContainer.copy(alpha = 0.35f)
                            },
                            contentColor = if (isMatchingDetected) PitchEmerald else ElectricSky
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (readout != null) "Play ${readout.writtenNoteName}" else "Play Detected Note",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onStopReferenceTone,
                        enabled = activeSoundingMidis.isNotEmpty(),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("tuner_stop_drone_button"),
                        border = BorderStroke(
                            1.dp,
                            if (activeSoundingMidis.isNotEmpty()) DownbeatCrimson else HardwareBorder
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (activeSoundingMidis.isNotEmpty()) {
                                DownbeatCrimson.copy(alpha = 0.16f)
                            } else {
                                ConsoleSurface
                            },
                            contentColor = DownbeatCrimson
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Stop Tone",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        // 3. Synchronized Orchestra Calibration & Transposition Deck
        ConsoleSectionCard(title = "TUNER CALIBRATION & TRANSPOSITION") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Reference A4",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedSlateText
                    )
                    Text(
                        text = "${String.format(Locale.US, "%.1f", harmonyState.referencePitchHz)} Hz",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = WarmAmber
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SmallStepButton(
                        label = "-0.5",
                        onClick = { onAdjustPitch(-0.5) },
                        modifier = Modifier.weight(1f),
                        testTag = "tuner_a4_minus"
                    )
                    SmallStepButton(
                        label = "440",
                        onClick = { onReferencePitchChanged(440.0) },
                        modifier = Modifier.weight(1f),
                        testTag = "tuner_a4_440"
                    )
                    SmallStepButton(
                        label = "442",
                        onClick = { onReferencePitchChanged(442.0) },
                        modifier = Modifier.weight(1f),
                        testTag = "tuner_a4_442"
                    )
                    SmallStepButton(
                        label = "+0.5",
                        onClick = { onAdjustPitch(0.5) },
                        modifier = Modifier.weight(1f),
                        testTag = "tuner_a4_plus"
                    )
                }

                Text(
                    text = "Transposition (${harmonyState.transposition.fullLabel})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedSlateText
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TranspositionKey.entries.forEach { key ->
                        val selected = harmonyState.transposition == key
                        FilterChip(
                            selected = selected,
                            onClick = { onTranspositionSelected(key) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("tuner_transpose_${key.name.lowercase()}"),
                            label = {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = key.shortLabel,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ConsoleSurface,
                                selectedContainerColor = ElectricSkyContainer,
                                selectedLabelColor = ElectricSky
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = HardwareBorder,
                                selectedBorderColor = ElectricSky
                            )
                        )
                    }
                }

                Text(
                    text = "Temperament Target",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedSlateText
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TemperamentMode.entries.forEach { mode ->
                        val selected = harmonyState.temperament == mode
                        FilterChip(
                            selected = selected,
                            onClick = { onTemperamentSelected(mode) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("tuner_temperament_${mode.name.lowercase()}"),
                            label = {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (mode == TemperamentMode.PURE) {
                                            "Pure (${PitchTheory.pitchClassName(harmonyState.effectiveRootIndex)})"
                                        } else {
                                            mode.label
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ConsoleSurface,
                                selectedContainerColor = if (mode == TemperamentMode.PURE) {
                                    WarmAmberContainer
                                } else {
                                    ElectricSkyContainer
                                },
                                selectedLabelColor = if (mode == TemperamentMode.PURE) WarmAmber else ElectricSky
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = HardwareBorder,
                                selectedBorderColor = if (mode == TemperamentMode.PURE) WarmAmber else ElectricSky
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TunerStatusLedRow(
    readout: TunerPitchReadout?,
    isPureMode: Boolean
) {
    val targetCents = if (isPureMode && readout?.pureTargetCentsFromEt != null) {
        readout.centsFromEt - readout.pureTargetCentsFromEt
    } else {
        readout?.centsFromEt ?: 0.0
    }
    val hasSignal = readout != null
    val isInTune = hasSignal && kotlin.math.abs(targetCents) <= 3.0
    val isFlat = hasSignal && !isInTune && targetCents < 0.0
    val isSharp = hasSignal && !isInTune && targetCents > 0.0

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TunerLedPill(label = "FLAT ♭", active = isFlat, activeColor = ElectricSky)
        Spacer(modifier = Modifier.width(12.dp))
        TunerLedPill(label = "IN TUNE", active = isInTune, activeColor = PitchEmerald)
        Spacer(modifier = Modifier.width(12.dp))
        TunerLedPill(label = "SHARP ♯", active = isSharp, activeColor = DownbeatCrimson)
    }
}

@Composable
private fun TunerLedPill(
    label: String,
    active: Boolean,
    activeColor: Color
) {
    val bg by animateColorAsState(
        targetValue = if (active) activeColor.copy(alpha = 0.22f) else ConsoleSurface,
        animationSpec = tween(100),
        label = "led_bg_$label"
    )
    val border by animateColorAsState(
        targetValue = if (active) activeColor else HardwareBorder,
        animationSpec = tween(100),
        label = "led_border_$label"
    )
    Surface(
        color = bg,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (active) activeColor else MutedSlateText.copy(alpha = 0.35f))
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (active) activeColor else MutedSlateText
            )
        }
    }
}

@Composable
private fun TunerNeedleGauge(
    centsOffset: Float,
    isSignalActive: Boolean,
    isInTune: Boolean,
    pureTargetCents: Float?,
    modifier: Modifier = Modifier
) {
    val animatedCents by animateFloatAsState(
        targetValue = if (isSignalActive) centsOffset.coerceIn(-50f, 50f) else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "tuner_needle_cents"
    )

    val needleColor by animateColorAsState(
        targetValue = when {
            !isSignalActive -> MutedSlateText.copy(alpha = 0.45f)
            isInTune -> PitchEmerald
            animatedCents < 0f -> ElectricSky
            else -> DownbeatCrimson
        },
        animationSpec = tween(110),
        label = "tuner_needle_color"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val pivot = Offset(w / 2f, h * 0.88f)
        val radius = minOf(w * 0.42f, h * 0.76f)
        val arcTopLeft = Offset(pivot.x - radius, pivot.y - radius)
        val arcSize = Size(radius * 2f, radius * 2f)

        // Map cents [-50..+50] -> degrees [210..330] (270° = straight up)
        fun centsToDeg(c: Float): Double = 270.0 + (c.coerceIn(-50f, 50f) / 50.0) * 60.0

        // Background outer arc track
        drawArc(
            color = ConsoleSurfaceBright,
            startAngle = 210f,
            sweepAngle = 120f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
        )

        // Green center in-tune lock zone (±3 cents around 0¢, or around pureTargetCents)
        val lockCenter = (pureTargetCents ?: 0f).coerceIn(-45f, 45f)
        val lockStartDeg = centsToDeg(lockCenter - 3f).toFloat()
        val lockSweepDeg = (centsToDeg(lockCenter + 3f) - centsToDeg(lockCenter - 3f)).toFloat()
        drawArc(
            color = PitchEmerald.copy(alpha = if (isInTune) 0.95f else 0.45f),
            startAngle = lockStartDeg,
            sweepAngle = lockSweepDeg,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
        )

        // Scale tick marks every 5 cents (-50 to +50)
        for (c in -50..50 step 5) {
            val isMajor = c % 10 == 0
            val isCenter = c == 0
            val deg = centsToDeg(c.toFloat())
            val rad = deg * (PI / 180.0)
            val innerR = when {
                isCenter -> radius - 18.dp.toPx()
                isMajor -> radius - 13.dp.toPx()
                else -> radius - 8.dp.toPx()
            }
            val outerR = radius + 4.dp.toPx()
            drawLine(
                color = when {
                    isCenter -> PitchEmerald
                    isMajor -> CrispOffWhite.copy(alpha = 0.72f)
                    else -> MutedSlateText.copy(alpha = 0.45f)
                },
                start = Offset(
                    pivot.x + (cos(rad) * innerR).toFloat(),
                    pivot.y + (sin(rad) * innerR).toFloat()
                ),
                end = Offset(
                    pivot.x + (cos(rad) * outerR).toFloat(),
                    pivot.y + (sin(rad) * outerR).toFloat()
                ),
                strokeWidth = if (isCenter) 2.5.dp.toPx() else if (isMajor) 1.8.dp.toPx() else 1.1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Orchestral Pure Major 3rd (-13.7¢) & Pure Minor 3rd (+15.6¢) amber triangles
        val pureMarkers = listOf(-13.7f, 15.6f)
        for (markerCents in pureMarkers) {
            val rad = centsToDeg(markerCents) * (PI / 180.0)
            val tipR = radius + 7.dp.toPx()
            val baseR = radius + 15.dp.toPx()
            val tip = Offset(
                pivot.x + (cos(rad) * tipR).toFloat(),
                pivot.y + (sin(rad) * tipR).toFloat()
            )
            val perpRad = rad + PI / 2.0
            val halfBase = 4.dp.toPx()
            val baseCenter = Offset(
                pivot.x + (cos(rad) * baseR).toFloat(),
                pivot.y + (sin(rad) * baseR).toFloat()
            )
            val pLeft = Offset(
                baseCenter.x + (cos(perpRad) * halfBase).toFloat(),
                baseCenter.y + (sin(perpRad) * halfBase).toFloat()
            )
            val pRight = Offset(
                baseCenter.x - (cos(perpRad) * halfBase).toFloat(),
                baseCenter.y - (sin(perpRad) * halfBase).toFloat()
            )
            val triangle = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(pLeft.x, pLeft.y)
                lineTo(pRight.x, pRight.y)
                close()
            }
            drawPath(path = triangle, color = WarmAmber)
        }

        // Active needle
        val needleRad = centsToDeg(animatedCents) * (PI / 180.0)
        val needleLen = radius - 6.dp.toPx()
        val tipPos = Offset(
            pivot.x + (cos(needleRad) * needleLen).toFloat(),
            pivot.y + (sin(needleRad) * needleLen).toFloat()
        )
        drawLine(
            color = needleColor,
            start = pivot,
            end = tipPos,
            strokeWidth = 3.2.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Pivot hub
        drawCircle(
            color = ConsoleSurfaceBright,
            radius = 9.dp.toPx(),
            center = pivot
        )
        drawCircle(
            color = needleColor,
            radius = 5.dp.toPx(),
            center = pivot
        )
    }
}
