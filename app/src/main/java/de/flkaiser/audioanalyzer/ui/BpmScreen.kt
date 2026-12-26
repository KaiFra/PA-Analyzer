@file:OptIn(ExperimentalMaterial3Api::class)

package de.flkaiser.audioanalyzer.ui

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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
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
import de.flkaiser.audioanalyzer.dsp.TapReadings
import de.flkaiser.audioanalyzer.dsp.TempoFilterPreset
import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.live.BpmFrame
import de.flkaiser.audioanalyzer.live.LiveSource
import de.flkaiser.audioanalyzer.live.PlaybackCapture
import de.flkaiser.audioanalyzer.tools.ChoiceChips
import de.flkaiser.audioanalyzer.tools.LabeledSlider
import de.flkaiser.audioanalyzer.tools.SettingsHeading
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/** Colour of the BPM counter's beat circle and envelope graph. */

/** Digits of equal width, so the big number doesn't jitter. */
private val TABULAR = TextStyle(fontFeatureSettings = "tnum")

/** Lowest level of the level meter, in dBFS. */
private const val METER_FLOOR_DB = -90.0

/**
 * The BPM counter, a mode of the live page: the tempo detected from the microphone or the phone's
 * audio (listen), or tapped along with the music (tap).
 */
@Composable
internal fun BpmScreen(
    state: UiState,
    viewModel: AppActions,
    landscape: Boolean,
    taps: TapSession,
    onPhoneAudio: () -> Unit,
    onFilters: () -> Unit,
) {
    val live = state.live
    // Counts taps to make the circle flash.
    var pulse by remember { mutableIntStateOf(0) }

    val header: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Spacer(Modifier.weight(1f))
            if (live.bpmMethod == BpmMethod.LISTEN) {
                IconButton(onClick = { viewModel.pauseLive(!live.paused) }) {
                    if (live.paused) Icon(Icons.Filled.PlayArrow, contentDescription = "Resume") else Icon(PauseIcon, contentDescription = "Pause")
                }
            } else {
                IconButton(onClick = taps::reset, enabled = taps.readings.taps > 0) {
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
        info = { ListenInfo(state, frame, viewModel, onPhoneAudio, onFilters) }
        pad = { m -> BeatCircle(pulse = frame.value?.beats ?: 0, active = live.running, label = "LISTEN", modifier = m) }
    } else {
        info = { TapInfo(taps.readings, restartAfterMs = taps.restartAfterMs) }
        pad = { m ->
            TapPad(taps, pulse = pulse, onTap = { pulse++ }, modifier = m)
        }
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
    val beat = ChartTheme.palette.color(CurveRole.BEAT)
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
        drawPath(path, Brush.verticalGradient(listOf(beat, beat.copy(alpha = 0.15f))))
    }
}

/** Level of the filtered signal, with a mark at the noise gate; in the beat colour above it. */
@Composable
private fun LevelMeter(levelDb: Double?, gateDb: Double) {
    fun fraction(db: Double) = ((db - METER_FLOOR_DB) / -METER_FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
    // Visible on the card in both themes (surfaceVariant is almost the card's own colour).
    val track = MaterialTheme.colorScheme.outlineVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val mark = MaterialTheme.colorScheme.onSurface
    val beat = ChartTheme.palette.color(CurveRole.BEAT)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Level", style = MaterialTheme.typography.labelSmall, color = muted)
        Canvas(Modifier.weight(1f).height(8.dp).padding(horizontal = 12.dp)) {
            drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            if (levelDb != null && levelDb.isFinite()) {
                drawRoundRect(
                    if (levelDb < gateDb) muted else beat,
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
    val beat = ChartTheme.palette.color(CurveRole.BEAT)
    // Filled like every card; the beat flashes in its colour over it.
    val fill = MaterialTheme.colorScheme.surfaceContainerHighest
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val diameter = minOf(maxWidth, maxHeight, 320.dp)
        Box(
            Modifier
                .size(diameter)
                .scale(1f + 0.04f * flash.value)
                .aspectRatio(1f)
                .background(fill, CircleShape)
                .background(beat.copy(alpha = 0.3f * flash.value), CircleShape)
                .border(3.dp, beat.copy(alpha = if (active) 1f else 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                icon?.invoke()
                Text(
                    label,
                    color = beat,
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
private fun TapInfo(readings: TapReadings, restartAfterMs: Double) {
    val caption = when (readings.taps) {
        0 -> "Tap the circle along with the beat"
        1 -> "Keep tapping…"
        else -> "Pause for ${(restartAfterMs / 1000).roundToInt()} s to start over"
    }
    BpmReadout(readings.bpm, caption, dimmed = readings.taps < 2)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile("Taps", "${readings.taps}", Modifier.weight(1f))
        StatTile("Recent", formatBpm(readings.recentBpm), Modifier.weight(1f))
        StatTile("Peak", if (readings.taps < 2) "-" else formatBpm(readings.peakBpm), Modifier.weight(1f))
    }
    Text(
        if (readings.previousTaps == 0) {
            "No previous session"
        } else {
            "Previous: ${formatBpm(readings.previousBpm)} BPM · ${readings.previousTaps} taps · peak ${formatBpm(readings.previousPeakBpm)}"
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
private fun TapPad(taps: TapSession, pulse: Int, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val tap = { timeMs: Double ->
        if (taps.tap(timeMs)) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onTap()
        }
    }
    BeatCircle(
        pulse = pulse,
        active = true,
        label = "TAP",
        modifier = modifier
            .pointerInput(taps) {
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

/** Settings of the BPM counter: what of the sound it listens to, and which tempos it expects. */
@Composable
fun TempoSettingsContent(settings: TempoSettings, onChange: (TempoSettings) -> Unit, modifier: Modifier = Modifier) {
    val s = settings
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SettingsHeading("Filters", help = WikiTopic.BPM)
        ChoiceChips("Presets", TempoFilterPreset.entries, TempoFilterPreset.of(s), { it?.label ?: "" }) { if (it != null) onChange(it.applyTo(s)) }
        Hint("Kick & bass works for most pop and dance music. Hi-hats for music without strong bass, full range for acoustic music.")
        FrequencySlider(
            "High-pass", s.highPassHz, off = TempoSettings.HIGH_PASS_MIN, TempoSettings.HIGH_PASS_MIN, TempoSettings.HIGH_PASS_MAX,
            description = "Removes everything below the frequency. Raise it to ignore rumble or bass lines.",
        ) { onChange(s.copy(highPassHz = it.takeIf { hz -> hz > TempoSettings.HIGH_PASS_MIN * 1.01 })) }
        FrequencySlider(
            "Low-pass", s.lowPassHz, off = TempoSettings.LOW_PASS_MAX, TempoSettings.LOW_PASS_MIN, TempoSettings.LOW_PASS_MAX,
            description = "Removes everything above the frequency. Lower it to ignore vocals, cymbals and talking.",
        ) { onChange(s.copy(lowPassHz = it.takeIf { hz -> hz < TempoSettings.LOW_PASS_MAX * 0.99 })) }

        SettingsHeading("Detection", help = WikiTopic.BPM)
        TempoRangeSlider(s, onChange)
        LabeledSlider(
            "Noise gate", s.noiseGateDb, TempoSettings.NOISE_GATE_MIN..TempoSettings.NOISE_GATE_MAX, { "${it.roundToInt()} dB" },
            { onChange(s.copy(noiseGateDb = it)) }, step = 1.0,
            description = "Sounds quieter than this are ignored. Raise it in noisy rooms; the line on the level meter shows it.",
        )
        ResetToDefaults { onChange(TempoSettings()) }
    }
}

/** The tempo range. It must span an octave, so it applies when the finger is lifted, not while it passes narrower ranges. */
@Composable
private fun TempoRangeSlider(s: TempoSettings, onChange: (TempoSettings) -> Unit) {
    var range by remember(s.minBpm, s.maxBpm) { mutableStateOf(s.minBpm.toFloat()..s.maxBpm.toFloat()) }
    // Material's RangeSlider also jumps to the finger when the page scrolls under it; such a gesture changes nothing.
    var pageScrolls by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Tempo range", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            "${range.start.roundToInt()}-${range.endInclusive.roundToInt()} BPM",
            style = MaterialTheme.typography.bodyMedium.merge(TABULAR),
            fontWeight = FontWeight.Medium,
        )
    }
    RangeSlider(
        value = range,
        onValueChange = { r -> if (!pageScrolls) range = (r.start / 5f).roundToInt() * 5f..(r.endInclusive / 5f).roundToInt() * 5f },
        onValueChangeFinished = {
            if (!pageScrolls) {
                val n = s.copy(minBpm = range.start.toDouble(), maxBpm = range.endInclusive.toDouble()).normalized()
                // Also when the corrected range is the old one and nothing changes for the caller.
                range = n.minBpm.toFloat()..n.maxBpm.toFloat()
                onChange(n)
            }
        },
        valueRange = TempoSettings.BPM_LIMIT_MIN.toFloat()..TempoSettings.BPM_LIMIT_MAX.toFloat(),
        modifier = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pageScrolls = false
                do {
                    // In the main pass the slider had its turn, but the page did not; in the final pass both had.
                    val sliderMoves = awaitPointerEvent(PointerEventPass.Main).changes.any { it.isConsumed }
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (!sliderMoves && event.changes.any { it.isConsumed }) pageScrolls = true
                } while (event.changes.any { it.pressed })
            }
        },
    )
    Hint("If you get half or double the real tempo, narrow the range (e.g. 120-240 for drum & bass). It always spans an octave.")
}

/** A slider over a logarithmic frequency range; [hz] is null (off) at its [off] end. */
@Composable
private fun FrequencySlider(label: String, hz: Double?, off: Double, min: Double, max: Double, description: String, onChange: (Double) -> Unit) {
    val span = ln(max / min)
    LabeledSlider(
        label,
        value = (ln((hz ?: off) / min) / span).coerceIn(0.0, 1.0),
        range = 0.0..1.0,
        format = { hz?.let(::formatTempoHz) ?: "off" },
        onChange = { onChange(roundHz(min * exp(it * span))) },
        description = description,
    )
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
