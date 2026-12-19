@file:OptIn(ExperimentalMaterial3Api::class)

package de.flkaiser.paanalyzer.ui

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.flkaiser.paanalyzer.dsp.TapTracker
import de.flkaiser.paanalyzer.dsp.TempoFilterPreset
import de.flkaiser.paanalyzer.dsp.TempoSettings
import de.flkaiser.paanalyzer.live.BpmFrame
import de.flkaiser.paanalyzer.live.LiveSource
import de.flkaiser.paanalyzer.live.PlaybackCapture
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/** Colour of the BPM counter's beat circle and envelope graph. */
private val BEAT_COLOR = Color(0xFF66BB6A)

/** Digits of equal width, so the big number doesn't jitter. */
private val TABULAR = TextStyle(fontFeatureSettings = "tnum")

/** Lowest level of the level meter, in dBFS. */
private const val METER_FLOOR_DB = -90.0

/** Switch between the two tools of the live page. */
@Composable
internal fun LiveModeSwitch(mode: LiveMode, onSelect: (LiveMode) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        LiveMode.entries.forEachIndexed { i, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onSelect(m) },
                shape = SegmentedButtonDefaults.itemShape(i, LiveMode.entries.size),
                icon = {},
                label = { Text(m.label, maxLines = 1) },
            )
        }
    }
}

/**
 * The BPM counter, a mode of the live page: the tempo detected from the microphone or the phone's
 * audio (listen), or tapped along with the music (tap).
 */
@Composable
internal fun BpmScreen(state: UiState, viewModel: AppActions, landscape: Boolean, onPhoneAudio: () -> Unit) {
    val live = state.live
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val tracker = remember { TapTracker() }
    var taps by remember { mutableIntStateOf(0) } // changes on every tap, so the readouts recompose
    val tapCount = taps

    val header: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            // In portrait the bottom bar switches between spectrum and BPM; the landscape rail has no room for it.
            if (landscape) {
                LiveModeSwitch(live.mode, viewModel::selectLiveMode, Modifier.weight(1f))
            } else {
                Text("BPM counter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            if (live.bpmMethod == BpmMethod.LISTEN) {
                IconButton(onClick = { viewModel.pauseLive(!live.paused) }) {
                    if (live.paused) Icon(Icons.Filled.PlayArrow, contentDescription = "Resume") else Icon(PauseIcon, contentDescription = "Pause")
                }
                IconButton(onClick = { showFilters = true }) { Icon(Icons.Filled.Build, contentDescription = "Tempo filters") }
            } else {
                IconButton(onClick = { tracker.reset(); taps++ }, enabled = tapCount >= 0 && tracker.taps > 0) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reset taps")
                }
            }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            BpmMethod.entries.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = live.bpmMethod == m,
                    onClick = { viewModel.selectBpmMethod(m) },
                    shape = SegmentedButtonDefaults.itemShape(i, BpmMethod.entries.size),
                    label = { Text(m.label, maxLines = 1) },
                )
            }
        }
    }

    val frame = viewModel.bpmFrames.collectAsStateWithLifecycle()
    val info: @Composable () -> Unit
    val pad: @Composable (Modifier) -> Unit
    if (live.bpmMethod == BpmMethod.LISTEN) {
        info = { ListenInfo(state, frame, viewModel, onPhoneAudio, onFilters = { showFilters = true }) }
        pad = { m -> BeatCircle(pulse = frame.value?.beats ?: 0, active = live.running, label = "LISTEN", modifier = m) }
    } else {
        info = { TapInfo(tracker, tapCount) }
        pad = { m -> TapPad(tracker, pulse = tapCount, onTap = { taps++ }, modifier = m) }
    }

    if (landscape) {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                header()
                info()
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { pad(Modifier.padding(16.dp)) }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            header()
            info()
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { pad(Modifier.padding(16.dp)) }
        }
    }

    if (showFilters) {
        TempoFilterDialog(
            initial = live.tempo,
            onApply = {
                viewModel.updateTempoSettings(it)
                showFilters = false
            },
            onDismiss = { showFilters = false },
        )
    }
}

@Composable
private fun BpmReadout(bpm: Double?, caption: String, dimmed: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                formatBpm(bpm),
                fontSize = 72.sp,
                lineHeight = 72.sp,
                fontWeight = FontWeight.Light,
                style = TABULAR,
                color = if (dimmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "BPM",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, bottom = 14.dp),
            )
        }
        Text(
            caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

// ---- Listen ----

@Composable
private fun ListenInfo(state: UiState, frame: State<BpmFrame?>, viewModel: AppActions, onPhoneAudio: () -> Unit, onFilters: () -> Unit) {
    val live = state.live
    val f = frame.value
    if (PlaybackCapture.supported) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            LiveSource.entries.forEachIndexed { i, source ->
                SegmentedButton(
                    selected = live.source == source,
                    onClick = {
                        when {
                            source == LiveSource.MICROPHONE -> viewModel.selectLiveSource(source)
                            live.source != LiveSource.PHONE || !live.phoneCaptureActive -> onPhoneAudio()
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, LiveSource.entries.size),
                    label = { Text(source.label, maxLines = 1) },
                )
            }
        }
    }
    BpmReadout(f?.bpm, listenCaption(state, f), dimmed = !live.running || f == null || f.confidence < 0.2)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EnvelopeGraph(if (live.running) f?.envelope else null, Modifier.fillMaxWidth().height(48.dp))
            LevelMeter(if (live.running) f?.levelDb else null, live.tempo.noiseGateDb)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            describeTempoFilter(live.tempo),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onFilters) { Text("Filters") }
    }
}

private fun listenCaption(state: UiState, f: BpmFrame?): String {
    val live = state.live
    val phone = live.source == LiveSource.PHONE
    return when {
        live.error != null -> live.error
        state.busy -> "A measurement is running."
        phone && !live.phoneCaptureActive -> "Tap Phone audio to allow capturing what the phone plays"
        live.paused -> "Paused - tap ▶ to continue"
        !live.running || f == null -> if (phone) "Starting capture…" else "Starting microphone…"
        f.warmUp < 1 -> "Listening… ${(f.warmUp * 100).roundToInt()} %"
        phone && !(f.levelDb > METER_FLOOR_DB) -> "No sound - nothing playing, or the app blocks capture"
        f.bpm == null -> "No clear beat yet - try other filters"
        else -> "Confidence ${(f.confidence * 100).roundToInt()} %"
    }
}

/** Scrolling graph of the onset envelope: every spike is a detected hit. */
@Composable
private fun EnvelopeGraph(envelope: DoubleArray?, modifier: Modifier) {
    val baseline = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        drawLine(baseline, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        val values = envelope ?: return@Canvas
        if (values.size < 2) return@Canvas
        val peak = max(6.0, values.max()) // dB; keeps quiet noise from filling the graph
        val step = size.width / (values.size - 1)
        val path = Path().apply {
            moveTo(0f, size.height)
            for (i in values.indices) lineTo(i * step, (size.height * (1 - values[i] / peak)).toFloat())
            lineTo(size.width, size.height)
            close()
        }
        drawPath(path, Brush.verticalGradient(listOf(BEAT_COLOR, BEAT_COLOR.copy(alpha = 0.15f))))
    }
}

/** Level of the filtered signal, with a white mark at the noise gate; green above it. */
@Composable
private fun LevelMeter(levelDb: Double?, gateDb: Double) {
    fun fraction(db: Double) = ((db - METER_FLOOR_DB) / -METER_FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
    val track = MaterialTheme.colorScheme.surfaceVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val mark = MaterialTheme.colorScheme.onSurface
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Level", style = MaterialTheme.typography.labelSmall, color = muted)
        Canvas(Modifier.weight(1f).height(8.dp).padding(horizontal = 12.dp)) {
            drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            if (levelDb != null && levelDb.isFinite()) {
                drawRoundRect(
                    if (levelDb < gateDb) muted else BEAT_COLOR,
                    size = size.copy(width = size.width * fraction(levelDb)),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                )
            }
            val x = size.width * fraction(gateDb)
            drawLine(mark, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
        }
        Text(
            if (levelDb == null || !levelDb.isFinite()) "- dB" else "${levelDb.roundToInt()} dB",
            style = MaterialTheme.typography.labelSmall.merge(TABULAR),
            color = muted,
            textAlign = TextAlign.End,
            modifier = Modifier.width(48.dp),
        )
    }
}

/** The big circle; it flashes whenever [pulse] changes (a detected beat or a tap). */
@Composable
private fun BeatCircle(pulse: Int, active: Boolean, label: String, modifier: Modifier = Modifier, icon: (@Composable () -> Unit)? = null) {
    val flash = remember { Animatable(0f) }
    LaunchedEffect(pulse) {
        if (pulse == 0) return@LaunchedEffect
        flash.snapTo(1f)
        flash.animateTo(0f, tween(250))
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val diameter = minOf(maxWidth, maxHeight, 320.dp)
        Box(
            Modifier
                .size(diameter)
                .scale(1f + 0.04f * flash.value)
                .aspectRatio(1f)
                .background(BEAT_COLOR.copy(alpha = 0.08f + 0.3f * flash.value), CircleShape)
                .border(3.dp, BEAT_COLOR.copy(alpha = if (active) 1f else 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                icon?.invoke()
                Text(
                    label,
                    color = BEAT_COLOR,
                    letterSpacing = 4.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

// ---- Tap ----

@Composable
private fun TapInfo(tracker: TapTracker, @Suppress("UNUSED_PARAMETER") taps: Int) {
    val caption = when (tracker.taps) {
        0 -> "Tap the circle along with the beat"
        1 -> "Keep tapping…"
        else -> "Pause for ${(tracker.restartAfterMs / 1000).roundToInt()} s to start over"
    }
    BpmReadout(tracker.bpm, caption, dimmed = tracker.taps < 2)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile("Taps", "${tracker.taps}", Modifier.weight(1f))
        StatTile("Recent", formatBpm(tracker.recentBpm), Modifier.weight(1f))
        StatTile("Peak", if (tracker.taps < 2) "-" else formatBpm(tracker.peakBpm), Modifier.weight(1f))
    }
    Text(
        if (tracker.previousTaps == 0) {
            "No previous session"
        } else {
            "Previous: ${formatBpm(tracker.previousBpm)} BPM · ${tracker.previousTaps} taps · peak ${formatBpm(tracker.previousPeakBpm)}"
        },
        style = MaterialTheme.typography.bodySmall.merge(TABULAR),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge.merge(TABULAR))
        }
    }
}

/** Registers taps when the finger touches the screen (not when it is lifted), for the most precise timing. */
@Composable
private fun TapPad(tracker: TapTracker, pulse: Int, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val tap = { timeMs: Double ->
        if (tracker.tap(timeMs)) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onTap()
        }
    }
    BeatCircle(
        pulse = pulse,
        active = true,
        label = "TAP",
        modifier = modifier
            .pointerInput(tracker) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    tap(down.uptimeMillis.toDouble())
                }
            }
            .semantics {
                role = Role.Button
                contentDescription = "Tap pad: tap along with the beat"
                onClick {
                    tap(SystemClock.uptimeMillis().toDouble())
                    true
                }
            },
    )
}

// ---- Filters ----

@Composable
private fun TempoFilterDialog(initial: TempoSettings, onApply: (TempoSettings) -> Unit, onDismiss: () -> Unit) {
    var s by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tempo filters") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Presets", TempoFilterPreset.entries, TempoFilterPreset.of(s), { it?.label ?: "" }, enabled = true) {
                    if (it != null) s = it.applyTo(s)
                }
                Hint("Kick & bass works for most pop and dance music. Hi-hats for music without strong bass, full range for acoustic music.")
                LogSlider(
                    "High-pass: " + (s.highPassHz?.let { formatTempoHz(it) } ?: "off"),
                    s.highPassHz ?: TempoSettings.HIGH_PASS_MIN,
                    TempoSettings.HIGH_PASS_MIN,
                    TempoSettings.HIGH_PASS_MAX,
                ) { s = s.copy(highPassHz = it.takeIf { hz -> hz > TempoSettings.HIGH_PASS_MIN * 1.01 }).normalizedFilter() }
                Hint("Removes everything below the frequency. Raise it to ignore rumble or bass lines.")
                LogSlider(
                    "Low-pass: " + (s.lowPassHz?.let { formatTempoHz(it) } ?: "off"),
                    s.lowPassHz ?: TempoSettings.LOW_PASS_MAX,
                    TempoSettings.LOW_PASS_MIN,
                    TempoSettings.LOW_PASS_MAX,
                ) { s = s.copy(lowPassHz = it.takeIf { hz -> hz < TempoSettings.LOW_PASS_MAX * 0.99 }).normalizedFilter() }
                Hint("Removes everything above the frequency. Lower it to ignore vocals, cymbals and talking.")
                Text("Tempo range: ${s.minBpm.roundToInt()}-${s.maxBpm.roundToInt()} BPM", style = MaterialTheme.typography.labelLarge.merge(TABULAR))
                RangeSlider(
                    value = s.minBpm.toFloat()..s.maxBpm.toFloat(),
                    onValueChange = { r ->
                        s = s.copy(minBpm = (r.start / 5f).roundToInt() * 5.0, maxBpm = (r.endInclusive / 5f).roundToInt() * 5.0)
                    },
                    onValueChangeFinished = { s = s.normalized() },
                    valueRange = TempoSettings.BPM_LIMIT_MIN.toFloat()..TempoSettings.BPM_LIMIT_MAX.toFloat(),
                )
                Hint("If you get half or double the real tempo, narrow the range (e.g. 120-240 for drum & bass). It always spans an octave.")
                Text("Noise gate: ${s.noiseGateDb.roundToInt()} dB", style = MaterialTheme.typography.labelLarge.merge(TABULAR))
                Slider(
                    value = s.noiseGateDb.toFloat(),
                    onValueChange = { s = s.copy(noiseGateDb = it.roundToInt().toDouble()) },
                    valueRange = TempoSettings.NOISE_GATE_MIN.toFloat()..TempoSettings.NOISE_GATE_MAX.toFloat(),
                )
                Hint("Sounds quieter than this are ignored. Raise it in noisy rooms; the white mark on the level meter shows it.")
                TextButton(onClick = { s = TempoSettings() }) { Text("Reset to defaults") }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(s.normalized()) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Keeps the high-pass below the low-pass while dragging, without touching the tempo range. */
private fun TempoSettings.normalizedFilter(): TempoSettings {
    val n = normalized()
    return copy(highPassHz = n.highPassHz, lowPassHz = n.lowPassHz)
}

/** A slider over a logarithmic frequency range. */
@Composable
private fun LogSlider(title: String, value: Double, min: Double, max: Double, onChange: (Double) -> Unit) {
    val span = ln(max / min)
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge.merge(TABULAR))
        Slider(
            value = (ln(value / min) / span).toFloat().coerceIn(0f, 1f),
            onValueChange = { onChange(roundHz(min * kotlin.math.exp(it * span))) },
        )
    }
}

private fun roundHz(hz: Double): Double = when {
    hz < 100 -> hz.roundToInt().toDouble()
    hz < 1000 -> (hz / 10).roundToInt() * 10.0
    else -> (hz / 100).roundToInt() * 100.0
}

internal fun formatBpm(bpm: Double?): String = if (bpm == null || !bpm.isFinite()) "-" else String.format(Locale.US, "%.1f", bpm)

internal fun formatTempoHz(hz: Double): String =
    if (hz < 1000) "${hz.roundToInt()} Hz" else String.format(Locale.US, if (hz < 10_000) "%.1f kHz" else "%.0f kHz", hz / 1000)

/** Summary of the tempo filter, e.g. "Kick & bass · below 200 Hz · 60-200 BPM". */
internal fun describeTempoFilter(s: TempoSettings): String {
    val hp = s.highPassHz
    val lp = s.lowPassHz
    val band = when {
        hp == null && lp == null -> "all frequencies"
        lp == null -> "above ${formatTempoHz(hp!!)}"
        hp == null -> "below ${formatTempoHz(lp)}"
        else -> "${formatTempoHz(hp)} - ${formatTempoHz(lp)}"
    }
    return listOfNotNull(TempoFilterPreset.of(s)?.label, band, "${s.minBpm.roundToInt()}-${s.maxBpm.roundToInt()} BPM").joinToString(" · ")
}
