package de.flkaiser.audioanalyzer.ui

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.tools.KeepScreenOn
import de.flkaiser.audioanalyzer.tools.align.AlignScreen
import de.flkaiser.audioanalyzer.tools.align.AlignSettingsContent
import de.flkaiser.audioanalyzer.tools.align.AlignViewModel
import de.flkaiser.audioanalyzer.tools.feedback.FeedbackScreen
import de.flkaiser.audioanalyzer.tools.feedback.FeedbackSettingsContent
import de.flkaiser.audioanalyzer.tools.feedback.FeedbackViewModel
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneScreen
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneSettingsContent
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneViewModel
import de.flkaiser.audioanalyzer.tools.spl.SplScreen
import de.flkaiser.audioanalyzer.tools.spl.SplSettingsContent
import de.flkaiser.audioanalyzer.tools.spl.SplViewModel
import de.flkaiser.audioanalyzer.tools.steps.SteppedScreen
import de.flkaiser.audioanalyzer.tools.steps.SteppedSettingsContent
import de.flkaiser.audioanalyzer.tools.steps.SteppedViewModel
import de.flkaiser.audioanalyzer.tools.transfer.TransferScreen
import de.flkaiser.audioanalyzer.tools.transfer.TransferSettingsContent
import de.flkaiser.audioanalyzer.tools.transfer.TransferViewModel

/** The pages of the tools that keep their own ViewModel, and their titles. */
internal val TOOL_PAGES = mapOf(
    Page.SPL to "Sound level meter",
    Page.ALIGN to "Sub/top alignment",
    Page.FEEDBACK to "Feedback finder",
    Page.STEPPED to "Stepped measurement",
    Page.MULTITONE to "Multitone distortion",
    Page.TRANSFER to "Transfer function",
)

/** Tools that play a test signal; the others only listen. */
private val PLAYING_TOOLS = setOf(Page.ALIGN, Page.STEPPED, Page.MULTITONE)

/**
 * Shows one of the [TOOL_PAGES], or its settings when [showSettings] is set.
 * The audio setup of the global settings (devices, channel, sample rate, microphone processing)
 * is handed to every tool; its settings page shows it on top, with a way to change it.
 */
@Composable
fun ToolPage(page: Page, state: UiState, app: AppActions, showSettings: Boolean) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasMicPermission(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (!granted && !showSettings) {
        PermissionPrompt { permission.launch(Manifest.permission.RECORD_AUDIO) }
        return
    }
    val audio = state.audioSetup
    if (showSettings) {
        ToolSettingsPage(state, onChangeAudio = { app.selectPage(Page.SETTINGS) }, withOutput = page in PLAYING_TOOLS, enabled = !(page == Page.STEPPED && steppedSeriesRuns())) {
            ToolContent(page, state, audio, showSettings = true, micAllowed = granted)
        }
    } else {
        ToolContent(page, state, audio, showSettings = false)
    }
}

/**
 * The settings page of a tool: the global audio path on top, with a way to change it, and the tool's own
 * settings ([content]) below. Every tool uses it except the frequency response, whose [SweepSettingsScreen]
 * places the audio card itself.
 *
 * @param withOutput false for tools that only listen
 * @param enabled false while a measurement uses the audio path
 * @param note what of the audio path does not apply at the moment, null if all of it does
 */
@Composable
fun ToolSettingsPage(
    state: UiState,
    onChangeAudio: () -> Unit,
    modifier: Modifier = Modifier,
    withOutput: Boolean = false,
    enabled: Boolean = true,
    note: String? = null,
    content: @Composable () -> Unit,
) {
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BoxWithConstraints(modifier.fillMaxSize()) {
        // Above the keyboard of a phone held sideways there is only room for the field being typed into.
        val cramped = typing && maxHeight < CRAMPED_HEIGHT
        Column(Modifier.fillMaxSize()) {
            if (!cramped) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AudioSetupCard(state, withOutput = withOutput, enabled = enabled, onChange = onChangeAudio)
                    if (note != null) Hint(note)
                }
            }
            Box(Modifier.weight(1f)) { content() }
        }
    }
}

private val CRAMPED_HEIGHT = 300.dp

@Composable
private fun steppedSeriesRuns(): Boolean {
    val vm: SteppedViewModel = viewModel()
    val state = vm.state.collectAsStateWithLifecycle()
    val running by remember(state) { derivedStateOf { state.value.running } }
    return running
}

@Composable
private fun ToolContent(page: Page, state: UiState, devices: AudioSetup, showSettings: Boolean, micAllowed: Boolean = true) {
    when (page) {
        Page.SPL -> {
            val vm: SplViewModel = viewModel()
            SideEffect { vm.audio = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            // The meter goes on in its settings, which show the level to calibrate, but the log pauses there.
            if (micAllowed) Listening(devices, { vm.audio = it }) { vm.setVisible(it, logging = !showSettings) }
            KeepScreenOn(s.running)
            if (showSettings) SplSettingsContent(s, vm, micAllowed = micAllowed) else SplScreen(s, vm, database = state.database)
        }
        Page.ALIGN -> {
            val vm: AlignViewModel = viewModel()
            SideEffect { vm.audio = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            KeepScreenOn(s.running)
            if (showSettings) AlignSettingsContent(s.settings, vm::updateSettings, state.lastSweep) else AlignScreen(s, vm, devices, database = state.database)
        }
        Page.FEEDBACK -> {
            val vm: FeedbackViewModel = viewModel()
            SideEffect { vm.audio = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            if (showSettings) {
                FeedbackSettingsContent(s.settings, vm::updateSettings)
            } else {
                Listening(devices, { vm.audio = it }, vm::setVisible)
                KeepScreenOn(s.running)
                FeedbackScreen(s, vm, database = state.database)
            }
        }
        Page.STEPPED -> {
            val vm: SteppedViewModel = viewModel()
            val unit = ChartTheme.distortion
            SideEffect {
                vm.audio = devices
                vm.distortionUnit = unit
            }
            val s by vm.state.collectAsStateWithLifecycle()
            // The display stays on for as long as a series runs, see [SteppedSeriesGuard].
            LaunchedEffect(Unit) { vm.refreshCalibration() }
            if (showSettings) {
                // While it runs, what is measured now: a step measured again belongs to a series that may differ from the next one.
                val shown = if (s.running) s.measured else s.settings
                SteppedSettingsContent(shown, vm::updateSettings, lastSweep = state.lastSweep, sampleRate = devices.sampleRate, running = s.running, onStop = vm::stop)
            } else {
                SteppedScreen(s, vm, devices, database = state.database)
            }
        }
        Page.MULTITONE -> {
            val vm: MultitoneViewModel = viewModel()
            SideEffect { vm.audio = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            KeepScreenOn(s.running)
            if (showSettings) MultitoneSettingsContent(s.settings, vm::updateSettings, devices.sampleRate) else MultitoneScreen(s, vm, devices, database = state.database)
        }
        Page.TRANSFER -> {
            val vm: TransferViewModel = viewModel()
            SideEffect { vm.audio = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            if (showSettings) {
                TransferSettingsContent(s.settings, vm::updateSettings, devices.sampleRate)
            } else {
                Listening(devices, { vm.audio = it }, vm::setVisible)
                KeepScreenOn(s.running)
                TransferScreen(s, vm, database = state.database)
            }
        }
        else -> Unit
    }
}

/** Pages a stepped series runs on behind: the tool itself, and what it opens for a moment. */
internal fun keepsSeries(page: Page): Boolean = page == Page.STEPPED || page == Page.SETTINGS || page == Page.WIKI

/**
 * Stops a running stepped series when its tool ([page] is another one) or the app is left: it gets louder
 * step by step, so it must not go on where nobody sees it or can stop it. Rotating the phone is not leaving.
 */
@Composable
fun SteppedSeriesGuard(page: Page) {
    // Before the tool was opened nothing can run, and its settings start from those of the multitone tool then.
    var opened by rememberSaveable { mutableStateOf(false) }
    if (page == Page.STEPPED) opened = true
    if (!opened) return
    val vm: SteppedViewModel = viewModel()
    val running = steppedSeriesRuns()
    val activity = LocalActivity.current
    LaunchedEffect(page) { if (!keepsSeries(page)) vm.leave() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (activity?.isChangingConfigurations != true) vm.leave() }
    KeepScreenOn(running)
}

/**
 * Runs the microphone only while the tool is on screen and the app in the foreground. [setAudio] gets
 * [audio] first, so the microphone doesn't start with the default setup and then again with this one.
 */
@Composable
private fun Listening(audio: AudioSetup, setAudio: (AudioSetup) -> Unit, setVisible: (Boolean) -> Unit) {
    val current by rememberUpdatedState(audio)
    LifecycleStartEffect(Unit) {
        setAudio(current)
        setVisible(true)
        onStopOrDispose { setVisible(false) }
    }
}
