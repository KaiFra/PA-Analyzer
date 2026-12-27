package de.flkaiser.audioanalyzer.ui

import android.Manifest
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.flkaiser.audioanalyzer.data.SavedRoom
import de.flkaiser.audioanalyzer.dsp.BandSelection
import de.flkaiser.audioanalyzer.dsp.RoomPoint
import de.flkaiser.audioanalyzer.dsp.RoomQuantity
import de.flkaiser.audioanalyzer.room.ArCoreTracker
import de.flkaiser.audioanalyzer.room.CameraPreviewRenderer
import de.flkaiser.audioanalyzer.room.PositionSource
import de.flkaiser.audioanalyzer.room.TrackingStatus
import de.flkaiser.audioanalyzer.tools.ChoiceChips
import de.flkaiser.audioanalyzer.tools.KeepScreenOn
import de.flkaiser.audioanalyzer.tools.LabeledSlider
import de.flkaiser.audioanalyzer.tools.SettingsHeading
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Room map: walk through the room, measure at several spots, and see level, reverberation
 * and clarity as a heatmap on the floor plan. The position comes from camera tracking or a tap.
 *
 * @param app the app state, for the sweep settings, devices and microphone calibration
 * @param showSettings the room map's settings are open (opened from the gear in the top bar). They lie over the
 *   map instead of replacing it: the camera tracking runs on, so the map stays aligned with the room.
 * @param cameraPreview the live camera image that drives the tracking (a placeholder in screenshot tests)
 */
@Composable
fun RoomScreen(
    state: RoomUiState,
    actions: RoomActions,
    app: UiState,
    landscape: Boolean,
    showSettings: Boolean,
    onChangeAudio: () -> Unit,
    cameraPreview: @Composable (Modifier) -> Unit,
) {
    val context = LocalContext.current
    val tracking by actions.tracking.collectAsStateWithLifecycle()
    var showSurveys by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<RoomPoint?>(null) }
    // Waits for the answer whether the camera position may be used although the map isn't aligned.
    var unaligned by remember { mutableStateOf<(() -> Unit)?>(null) }

    val request = app.form.parse().settings?.let { RoomMeasureRequest(it, app.audioSetup, app.calibration) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && request != null) actions.measure(request)
    }
    fun measure() {
        if (request == null) return
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) actions.measure(request) else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun whereThePhoneIs(action: () -> Unit) {
        // Without a position the action says why there is none.
        if (state.needsAlignment && tracking is TrackingStatus.Tracking) unaligned = action else action()
    }

    CameraTrackingLifecycle(state.source, actions)

    // Keep the display on while measuring and while walking around with the camera.
    KeepScreenOn(state.busy || state.source == PositionSource.CAMERA)

    val phone = when (state.source) {
        PositionSource.CAMERA -> (tracking as? TrackingStatus.Tracking)?.let { t ->
            val (hx, hy) = state.alignment.rotate(t.headingX, t.headingY)
            PlanMarker(state.alignment.apply(t.position), hx, hy)
        }?.takeIf { !state.needsAlignment || state.alignedAt.isNotEmpty() }
        PositionSource.MANUAL -> state.manualPosition?.let { PlanMarker(it) }
    }
    // Bounds follow the points; the tracked marker only widens them in whole metres.
    val map = remember(state.survey, state.quantity, state.band, phone?.position?.let { kotlin.math.round(it.x) to kotlin.math.round(it.y) }) {
        RoomPresentation.map(state.survey, state.quantity, state.band, phone?.position)
    }

    val plan: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            FloorPlan(
                bounds = map.bounds,
                grid = map.grid,
                range = map.range,
                points = map.points,
                selectedId = state.selectedPointId,
                speaker = state.survey.speaker,
                marker = phone,
                onTapFloor = { if (state.source == PositionSource.MANUAL) actions.placeManually(it) else actions.selectPoint(null) },
                onTapPoint = { actions.selectPoint(if (state.selectedPointId == it) null else it) },
                modifier = Modifier.fillMaxSize(),
                scale = state.quantity.colorScale(),
            )
            if (state.survey.points.isEmpty()) {
                EmptyHint(state.source, Modifier.align(Alignment.Center).padding(24.dp))
            }
        }
    }

    val controls: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            QuantityChips(state, actions)
            Legend(state, map)
            state.selectedPointId?.let { id -> state.survey.points.firstOrNull { it.id == id } }?.let { point ->
                PointCard(point, state, actions, onRename = { renaming = point })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.source == PositionSource.CAMERA) {
                    cameraPreview(Modifier.size(width = 54.dp, height = 72.dp).clip(RoundedCornerShape(8.dp)))
                }
                StatusLine(state, tracking)
            }
            MeasureControls(
                state, actions, request != null,
                onSpeaker = { if (state.alignsAtSpeaker) actions.markSpeaker() else whereThePhoneIs(actions::markSpeaker) },
                onMeasure = { whereThePhoneIs(::measure) },
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Screen readers and the keyboard skip the map while the settings cover it.
        val covered = Modifier.clearAndSetSemantics {}.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()
        Column(Modifier.fillMaxSize().then(if (showSettings) covered else Modifier)) {
            Header(state, onSurveys = { showSurveys = true }, onShare = { shareMeasurement(context, actions.exportSurvey()) })
            if (landscape) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    plan(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) { controls() }
                }
            } else {
                plan(Modifier.weight(1f).fillMaxWidth())
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { controls() }
            }
        }
        if (showSettings) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                ToolSettingsPage(app, onChangeAudio, withOutput = true, enabled = !state.busy) { RoomSettingsContent(state, actions, app) }
            }
        }
    }

    if (showSurveys) SurveysDialog(state, actions) { showSurveys = false }
    renaming?.let { point ->
        TextDialog("Rename point", point.label, onConfirm = { actions.renamePoint(point.id, it); renaming = null }, onDismiss = { renaming = null })
    }
    unaligned?.let { action ->
        AlignDialog(
            state,
            onAnyway = { unaligned = null; actions.useWithoutAligning(); action() },
            onNewRoom = { unaligned = null; actions.newSurvey("") },
            onDismiss = { unaligned = null },
        )
    }
    state.message?.let { message ->
        LaunchedEffect(message, showSettings) {
            // The settings cover the status line: the message waits until the map is back.
            if (showSettings) return@LaunchedEffect
            kotlinx.coroutines.delay(MESSAGE_MS)
            actions.messageShown()
        }
    }
}

/** Asks before a position is used that doesn't fit the plan. */
@Composable
private fun AlignDialog(state: RoomUiState, onAnyway: () -> Unit, onNewRoom: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Align the map first") },
        text = {
            Text(
                "The camera tracking doesn't know yet where the phone is on the map of \"${state.survey.name}\", so a new point would land in the wrong place. " +
                    RoomPresentation.alignText(state).orEmpty(),
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        dismissButton = {
            TextButton(onClick = onNewRoom) { Text("New room") }
            TextButton(onClick = onAnyway) { Text("Use it anyway") }
        },
    )
}

private const val MESSAGE_MS = 6_000L

/** Resumes the camera tracking while the page is visible (and asks for the camera permission). */
@Composable
private fun CameraTrackingLifecycle(source: PositionSource, actions: RoomActions) {
    val context = LocalContext.current
    val activity = context.hostActivity()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var permitted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permitted = granted
        if (!granted) actions.setPositionSource(PositionSource.MANUAL)
    }
    LaunchedEffect(source, permitted) {
        if (source == PositionSource.CAMERA && !permitted) launcher.launch(Manifest.permission.CAMERA)
    }
    DisposableEffect(source, permitted, lifecycle, activity) {
        if (source != PositionSource.CAMERA || !permitted || activity == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> actions.resumeTracking(activity)
                Lifecycle.Event.ON_PAUSE -> actions.pauseTracking()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) actions.resumeTracking(activity)
        onDispose {
            lifecycle.removeObserver(observer)
            actions.pauseTracking()
        }
    }
}

/** The camera image from ARCore; drawing it is what runs the tracking. */
@Composable
fun ArCameraPreview(tracker: ArCoreTracker, modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var surface by remember { mutableStateOf<GLSurfaceView?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            GLSurfaceView(ctx).apply {
                preserveEGLContextOnPause = true
                setEGLContextClientVersion(2)
                setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                setRenderer(CameraPreviewRenderer(tracker) { displayRotation(ctx) })
                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                surface = this
            }
        },
    )
    DisposableEffect(lifecycle, surface) {
        val view = surface ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            view.onPause()
        }
    }
}

private fun displayRotation(context: android.content.Context): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.display?.rotation ?: android.view.Surface.ROTATION_0
    else @Suppress("DEPRECATION") (context.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation

@Composable
private fun Header(state: RoomUiState, onSurveys: () -> Unit, onShare: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            TextButton(onClick = onSurveys, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text(state.survey.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val n = state.survey.points.size
        Text(if (n == 1) "1 point" else "$n points", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = onShare, enabled = n > 0) { Icon(Icons.Filled.Share, contentDescription = "Share as CSV") }
    }
}

@Composable
private fun EmptyHint(source: PositionSource, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Map the room", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (source == PositionSource.CAMERA) {
                    "Hold the phone upright with the camera facing into the room and walk to the first spot. " +
                        "Stand still, then press Measure here. Repeat at 5-10 spots across the listening area."
                } else {
                    "Tap your position on the map (1 square = 1 m), then press Measure here. Repeat at 5-10 spots across the listening area."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Optional: stand at the speaker and press Speaker here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun QuantityChips(state: RoomUiState, actions: RoomActions) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (q in RoomQuantity.entries) {
            FilterChip(selected = state.quantity == q, onClick = { actions.selectQuantity(q) }, label = { Text(q.label) })
        }
    }
    val bands = RoomPresentation.bandOptions(state.survey, state.quantity)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in bands) {
            val label = if (b is BandSelection.Tone) "Mode ${b.label}" else b.label
            FilterChip(selected = state.band == b, onClick = { actions.selectBand(b) }, label = { Text(label) })
        }
    }
}

@Composable
private fun Legend(state: RoomUiState, map: RoomMap) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val range = map.range
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(range?.let { RoomPresentation.format(state.quantity, it.start) } ?: "", style = MaterialTheme.typography.labelSmall)
            Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(state.quantity.colorScale().brush))
            Text(range?.let { RoomPresentation.format(state.quantity, it.endInclusive) } ?: "", style = MaterialTheme.typography.labelSmall)
        }
        val band = when (val b = state.band) {
            BandSelection.Overall -> if (state.quantity == RoomQuantity.LEVEL) "125 Hz-8 kHz" else "500 Hz and 1 kHz"
            is BandSelection.Tone -> if (state.quantity == RoomQuantity.LEVEL) b.label else BandSelection.Octave(b.octave).label + " octave"
            is BandSelection.Octave -> b.label + " octave"
        }
        val topic = when (state.quantity) {
            RoomQuantity.LEVEL -> if (state.band is BandSelection.Tone) WikiTopic.ROOM_MODES else WikiTopic.ROOM_MAP
            RoomQuantity.RT60, RoomQuantity.EDT -> WikiTopic.REVERBERATION
            RoomQuantity.C80, RoomQuantity.C50, RoomQuantity.D50 -> WikiTopic.CLARITY
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${state.quantity.description} ($band).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            InfoButton(topic)
        }
    }
}

@Composable
private fun PointCard(point: RoomPoint, state: RoomUiState, actions: RoomActions, onRename: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(point.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onRename) { Icon(Icons.Filled.Edit, contentDescription = "Rename point") }
                IconButton(onClick = { actions.deletePoint(point.id) }) { Icon(Icons.Filled.Delete, contentDescription = "Delete point") }
                IconButton(onClick = { actions.selectPoint(null) }) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            }
            val all = RoomQuantity.entries.joinToString("   ") { q ->
                // The level as measured (dB re full scale); the map shows it relative to the average.
                val v = q.at(point, state.band)
                val text = if (q == RoomQuantity.LEVEL && !v.isNaN()) String.format(Locale.US, "%.1f dB", v) else RoomPresentation.format(q, v)
                "${q.label}\u00A0${text.replace(' ', '\u00A0')}"
            }
            Text(all, style = MaterialTheme.typography.bodySmall)
            val where = String.format(Locale.US, "x %.1f m, y %.1f m, %s", point.position.x, point.position.y, if (point.tracked) "tracked" else "placed by hand")
            val snr = if (point.irSnrDb.isNaN()) "" else String.format(Locale.US, ", SNR %.0f dB", point.irSnrDb)
            Text(where + snr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.source == PositionSource.CAMERA) {
                TextButton(onClick = { actions.alignToPoint(point.id) }) { Text("I'm standing here (align map)") }
            }
        }
    }
}

@Composable
private fun StatusLine(state: RoomUiState, tracking: TrackingStatus) {
    val text = state.message ?: when (state.source) {
        PositionSource.CAMERA -> RoomPresentation.alignText(state)?.takeIf { tracking is TrackingStatus.Tracking } ?: RoomPresentation.trackingText(tracking)
        PositionSource.MANUAL -> if (state.manualPosition == null) "Tap your position on the map." else
            String.format(Locale.US, "Position: x %.1f m, y %.1f m", state.manualPosition.x, state.manualPosition.y)
    }
    val problem = state.message == null && state.source == PositionSource.CAMERA &&
        (tracking is TrackingStatus.Lost || tracking is TrackingStatus.Unavailable || tracking is TrackingStatus.NeedsInstall)
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
    )
}

@Composable
private fun MeasureControls(state: RoomUiState, actions: RoomActions, settingsValid: Boolean, onSpeaker: () -> Unit, onMeasure: () -> Unit) {
    if (state.busy) {
        val (label, progress) = when (val p = state.phase) {
            is RoomPhase.Measuring -> "Playing sweep, stand still…" to p.progress.toFloat()
            else -> "Analyzing…" to 1f
        }
        Text(label, style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = actions::cancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        return
    }
    (state.phase as? RoomPhase.Failed)?.let { failed ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(failed.message, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                IconButton(onClick = actions::dismissError) { Icon(Icons.Filled.Close, contentDescription = "Dismiss") }
            }
        }
    }
    if (state.cameraSupported) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            for ((i, s) in PositionSource.entries.withIndex()) {
                SegmentedButton(
                    selected = state.source == s,
                    onClick = { actions.setPositionSource(s) },
                    shape = SegmentedButtonDefaults.itemShape(i, PositionSource.entries.size),
                ) { Text(s.label) }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        OutlinedButton(onClick = onSpeaker, contentPadding = padding, modifier = Modifier.weight(1f)) { Text("Speaker here", maxLines = 1) }
        Button(onClick = onMeasure, enabled = settingsValid, contentPadding = padding, modifier = Modifier.weight(1.2f)) { Text("Measure here", maxLines = 1) }
    }
    if (!settingsValid) {
        Text("Fix the sweep settings of the Frequency response tool first.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

/** The room tool's own settings: position source, tracking, sweep. */
@Composable
fun RoomSettingsContent(state: RoomUiState, actions: RoomActions, app: UiState, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SettingsHeading("Position", help = WikiTopic.ROOM_MAP)
        if (state.cameraSupported) {
            ChoiceChips(null, PositionSource.entries, state.source, { it.label }, actions::setPositionSource)
            Hint(
                "Camera tracking (ARCore) follows the phone as you walk. Keep the camera uncovered and pointed into the room. " +
                    "If the map drifts, stand on a measured point and choose \"I'm standing here\".",
            )
            OutlinedButton(onClick = actions::restartTracking, enabled = state.source == PositionSource.CAMERA, modifier = Modifier.padding(vertical = 4.dp)) { Text("Restart tracking") }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Hint("This feature runs on Google Play Services for AR (ARCore), provided by Google and governed by the Google Privacy Policy.")
        } else {
            Hint("This phone doesn't support ARCore: tap your position on the map.")
        }

        SettingsHeading("Sweep", help = WikiTopic.SWEEP)
        val base = app.form.parse().settings?.sweep
        ChoiceChips(
            "Length", RoomSweep.DURATIONS, state.sweep.durationSec,
            { d -> d?.let { "${it.toInt()} s" } ?: "As Measure${base?.let { " (${SettingsFormat.short(it.durationSec)} s)" } ?: ""}" },
        ) { actions.updateSweep(state.sweep.copy(durationSec = it)) }
        LabeledSlider(
            "Level", state.sweep.levelDbfs ?: base?.levelDbfs ?: -20.0, -40.0..0.0,
            { String.format(Locale.US, "%.0f dBFS", it) },
            { actions.updateSweep(state.sweep.copy(levelDbfs = it)) }, step = 1.0,
        )
        FilterChip(
            selected = state.sweep.levelDbfs == null,
            onClick = { actions.updateSweep(state.sweep.copy(levelDbfs = null)) },
            label = { Text("As Measure${base?.let { " (${SettingsFormat.short(it.levelDbfs)} dBFS)" } ?: ""}") },
        )
        Hint(
            "Reverberation times need a decay of 35-45 dB above the background noise: in a loud or large room, use a longer or louder sweep. " +
                "The silence after the sweep is at least 3 s so the room can decay. The other sweep settings come from the Frequency response tool.",
        )
    }
}

private object SettingsFormat {
    fun short(v: Double): String = if (v == Math.floor(v)) v.toInt().toString() else String.format(Locale.US, "%.1f", v)
}

@Composable
private fun SurveysDialog(state: RoomUiState, actions: RoomActions, onDismiss: () -> Unit) {
    var naming by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SavedRoom?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { TextButton(onClick = { naming = "" }) { Text("New room") } },
        title = { Text("Rooms") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { renaming = true }) { Text("Rename \"${state.survey.name}\"") }
                if (state.saved.isEmpty()) Text("No saved rooms yet. Each room is saved automatically after every point.", style = MaterialTheme.typography.bodySmall)
                for (room in state.saved) SavedRoomRow(room, room.id == state.surveyId, onOpen = { actions.openSurvey(room.id); onDismiss() }, onDelete = { deleting = room })
            }
        },
    )
    naming?.let {
        TextDialog("New room", it, onConfirm = { name -> actions.newSurvey(name); naming = null; onDismiss() }, onDismiss = { naming = null })
    }
    deleting?.let { room ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete room?") },
            text = { Text("\"${room.name}\" and its ${if (room.points == 1) "point" else "${room.points} points"} will be deleted. This can't be undone.") },
            confirmButton = { TextButton(onClick = { actions.deleteSurvey(room.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    if (renaming) {
        TextDialog("Rename room", state.survey.name, onConfirm = { name -> actions.renameSurvey(name); renaming = false }, onDismiss = { renaming = false })
    }
}

@Composable
private fun SavedRoomRow(room: SavedRoom, open: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onOpen, modifier = Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth()) {
                Text(room.name, fontWeight = if (open) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${room.points} points, " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date(room.createdAtMillis)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete ${room.name}") }
    }
}

@Composable
private fun TextDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
    )
}

private tailrec fun android.content.Context.hostActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.hostActivity()
    else -> null
}
