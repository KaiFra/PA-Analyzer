@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.flkaiser.audioanalyzer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.BuildConfig
import de.flkaiser.audioanalyzer.audio.DeviceOption
import de.flkaiser.audioanalyzer.audio.OutputChannel
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import android.os.Build
import androidx.compose.material3.Switch
import de.flkaiser.audioanalyzer.dsp.DistortionUnit
import de.flkaiser.audioanalyzer.settings.Appearance
import de.flkaiser.audioanalyzer.settings.SettingsForm
import de.flkaiser.audioanalyzer.settings.ThemeMode
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.settings.AudioSettings
import de.flkaiser.audioanalyzer.settings.LastSweep

@Composable
fun SettingsScreen(state: UiState, viewModel: AppActions) {
    val enabled = !state.busy
    val calibrationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::loadCalibration)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (error in state.formErrors) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        Section("Audio (all tools)", help = WikiTopic.AUDIO_SETUP)
        Hint("Every tool plays and records through these: the frequency response, the alignment, the stepped measurement, the room map and the live tools.")
        DevicePicker("Output", state.outputs, state.selectedOutput, enabled, viewModel::selectOutput)
        NetworkSearch(state, enabled, viewModel::searchNetwork)
        if (state.selectedOutput?.isNetwork == true) {
            Hint(
                "The test signal is sent to this network device over UPnP/DLNA as a WAV file. Set the volume on the device; " +
                    "its start-up delay is measured and taken out. Switch off room correction or sound modes on it.",
            )
        } else if (state.selectedOutput?.isExternal != true) {
            Text(
                "No speaker output selected: the signal plays on the phone's own speaker. Connect the speaker or amplifier over Bluetooth, a cable or USB, or search the network for a renderer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        DevicePicker("Input", state.inputs, state.selectedInput, enabled, viewModel::selectInput)
        Hint(
            "Phone microphones are not calibrated; compare measurements made with the same phone and position, " +
                "or use a USB measurement microphone.",
        )
        val audio = state.audio
        Choice("Output channel", OutputChannel.entries, audio.channel, { it.label }, enabled) { viewModel.updateAudio(audio.copy(channel = it)) }
        Choice("Sample rate", AudioSettings.SAMPLE_RATES, audio.sampleRate, AudioSetup::formatRate, enabled) {
            viewModel.updateAudio(audio.copy(sampleRate = it))
        }
        Hint("48 kHz suits almost every device. Some network renderers only play 44.1 kHz; 96 kHz needs an output and microphone that support it.")
        Choice("Microphone processing", state.micSources, audio.micSource, { it.label }, enabled, help = WikiTopic.MIC_PROCESSING) {
            viewModel.updateAudio(audio.copy(micSource = it))
        }
        Hint(audio.micSource.description + " (here: ${state.micSource}).")

        Section("Microphone", help = WikiTopic.MIC_CALIBRATION)
        Calibration(state.calibration, enabled, onLoad = { calibrationLauncher.launch(arrayOf("*/*")) }, onClear = viewModel::clearCalibration)

        Hint("Settings of a single tool (sweep signal, EQ target, analyzer, tempo filters) are behind the gear inside that tool.")

        Section("Appearance")
        AppearanceSettings(state.appearance, viewModel::updateAppearance)

        Section("About")
        About()
    }
}

/** Settings of the frequency response tool: the sweep and its repetitions. Devices are global. */
@Composable
fun SweepSettingsScreen(state: UiState, viewModel: AppActions) {
    val form = state.form
    val enabled = !state.busy
    val update = viewModel::updateForm
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (error in state.formErrors) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        AudioSetupCard(state, enabled = enabled) { viewModel.selectPage(Page.SETTINGS) }

        Section("Sweep", help = WikiTopic.SWEEP)
        CopyLastRun(state.lastSweep, MeasurementViewModel.TOOL, enabled, changes = { !it.matches(form) }) { update(it.applyTo(form)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Start", form.startHz, "Hz", enabled, Modifier.weight(1f)) { update(form.copy(startHz = it)) }
            NumberField("End", form.endHz, "Hz", enabled, Modifier.weight(1f)) { update(form.copy(endHz = it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Duration", form.durationSec, "s", enabled, Modifier.weight(1f)) { update(form.copy(durationSec = it)) }
            NumberField("Level", form.levelDbfs, "dBFS", enabled, Modifier.weight(1f)) { update(form.copy(levelDbfs = it)) }
        }
        Hint("Longer sweeps improve the signal-to-noise ratio and separate harmonics better. The duration is adjusted slightly so all harmonics stay in phase.")

        Section("Repetitions", help = WikiTopic.SIGNAL_TO_NOISE)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Averages", form.averages, "", enabled, Modifier.weight(1f), KeyboardType.Number) { update(form.copy(averages = it)) }
            NumberField("Silence before", form.preSilenceSec, "s", enabled, Modifier.weight(1f)) { update(form.copy(preSilenceSec = it)) }
            NumberField("Silence after", form.postSilenceSec, "s", enabled, Modifier.weight(1f)) { update(form.copy(postSilenceSec = it)) }
        }
        Hint("The silence before each sweep is used to estimate background noise; the silence after it must cover the room's reverberation.")

        Hint("Smoothing, IR window, harmonics and rub & buzz order are set with the wrench on the Results page, after a measurement.")

        OutlinedButton(onClick = viewModel::resetSettings, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Reset to defaults") }
    }
}

/**
 * The global audio path as a tool uses it (output, input, sample rate, microphone processing),
 * with a button to change it in the global settings. [withOutput] is false for tools that only listen.
 */
@Composable
fun AudioSetupCard(state: UiState, modifier: Modifier = Modifier, withOutput: Boolean = true, enabled: Boolean = true, onChange: () -> Unit) {
    val setup = state.audioSetup
    Card(modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Audio, same for all tools", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (withOutput) {
                    val channel = if (setup.channel == OutputChannel.BOTH) "" else ", ${setup.channel.label.lowercase()} channel"
                    Text("Output: ${setup.output?.label ?: "phone default"}$channel", style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("Input: ${setup.input?.label ?: "phone default"}", style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${AudioSetup.formatRate(setup.sampleRate)}, microphone processing: ${state.micSource}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (withOutput && !setup.externalOutput) {
                    Text(
                        "No speaker output selected: the signal plays on ${setup.output?.label ?: "the phone"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            TextButton(onClick = onChange, enabled = enabled) { Text("Change") }
        }
    }
}

/**
 * "Copy settings from last run": takes over the sweep that another tool played last. Shown only when
 * [last] came from another tool than [tool] and copying it would change something ([changes] tells).
 */
@Composable
fun CopyLastRun(last: LastSweep?, tool: String, enabled: Boolean = true, changes: (LastSweep) -> Boolean, onCopy: (LastSweep) -> Unit) {
    if (last == null || last.tool == tool || !changes(last)) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        OutlinedButton(onClick = { onCopy(last) }, enabled = enabled) { Text("Copy settings from last run") }
        Hint("${last.tool}: ${last.summary}")
    }
}

/** Theme, wallpaper colours and the key of curve colours. */
@Composable
internal fun AppearanceSettings(appearance: Appearance, onChange: (Appearance) -> Unit) {
    Choice("Theme", ThemeMode.entries, appearance.theme, { it.label }, enabled = true) { onChange(appearance.copy(theme = it)) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Colours from the wallpaper", style = MaterialTheme.typography.labelLarge)
                Hint("Buttons and backgrounds take the system colours (Material You) instead of the app's blue. Curves and warnings keep theirs.")
            }
            Switch(checked = appearance.dynamicColor, onCheckedChange = { onChange(appearance.copy(dynamicColor = it)) })
        }
    }
    Choice("Distortion in", DistortionUnit.entries, appearance.distortion, { it.label }, enabled = true, help = WikiTopic.HARMONIC_DISTORTION) {
        onChange(appearance.copy(distortion = it))
    }
    Hint("Relative to the fundamental: -20 dB = 10 %, -40 dB = 1 %, -60 dB = 0.1 %. Applies to THD, harmonics, rub & buzz, multitone distortion and the limits of stepped measurements in every tool.")
    ChartColorKey()
}

/** Which colour means what: every tool draws these curves the same way. */
@Composable
private fun ChartColorKey() {
    val palette = ChartTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Curve colours", style = MaterialTheme.typography.labelLarge)
        Hint("A curve has the same colour in every tool, in the light and in the dark theme.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (role in CurveRole.entries) Key(role.label, palette.style(role))
            for (order in 2..5) Key("H$order", CurveStyle(palette.harmonic(order), width = 1.5f))
            for (slot in 0 until 3) Key("Compared ${slot + 1}", CurveStyle(palette.comparison(slot)))
        }
    }
}

@Composable
private fun Key(label: String, style: CurveStyle) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CurveSwatch(style)
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun Calibration(calibration: MicCalibration?, enabled: Boolean, onLoad: () -> Unit, onClear: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Microphone calibration", style = MaterialTheme.typography.labelLarge)
        if (calibration == null) {
            Hint("None. Load the calibration file of a measurement microphone (e.g. UMIK-1: the 90° file when the mic points up).")
        } else {
            Text(calibration.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Hint(
                "${calibration.size} points, ${PlotMath.formatFrequency(calibration.frequencies.first())} Hz – " +
                    "${PlotMath.formatFrequency(calibration.frequencies.last())} Hz" +
                    (calibration.sensitivityDb?.let { ", sensitivity ${SettingsForm.format(it)} dB" } ?: "") +
                    ". Applied to new measurements and the live spectrum; saved ones keep theirs. Only use it with that microphone.",
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onLoad, enabled = enabled) { Text(if (calibration == null) "Load file" else "Replace") }
            if (calibration != null) TextButton(onClick = onClear, enabled = enabled) { Text("Remove") }
        }
    }
}

@Composable
private fun About() {
    val uriHandler = LocalUriHandler.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Audio Analyzer ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Build ${BuildConfig.VERSION_CODE}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "Measures speakers and rooms with the phone's microphone, played over Bluetooth, a cable or the network: frequency response, harmonic distortion " +
                    "and rub & buzz from an exponential sweep, plus EQ suggestions for your mixer or speaker processor. " +
                    "Live: a real-time spectrum analyzer and a BPM counter (detected from the audio or tapped).",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Methods: synchronized exponential sweep (Farina; Novak et al.), RBJ Audio EQ Cookbook filters, " +
                    "onset envelope and autocorrelation for the tempo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Measurements stay on this phone unless you share them. The app uses the network only to play on network speakers and to send EQ to a mixer, both on your local network.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow {
                val openWiki = LocalWikiOpener.current
                TextButton(onClick = { openWiki(null) }) { Text("How it works (wiki)") }
                TextButton(onClick = { uriHandler.openUri(SOURCE_URL) }) { Text("Source code") }
                TextButton(onClick = { openWiki(WikiTopic.LICENCES) }) { Text("Licences") }
            }
        }
    }
}

private const val SOURCE_URL = "https://github.com/KaiFra/PA-Analyzer"

@Composable
private fun DevicePicker(
    label: String,
    options: List<DeviceOption>,
    selected: DeviceOption?,
    enabled: Boolean,
    onSelect: (DeviceOption) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled && options.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(selected?.label ?: "System default", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (option in options) {
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            expanded = false
                            onSelect(option)
                        },
                    )
                }
            }
        }
    }
}

/** Searches the Wi-Fi for UPnP/DLNA renderers and says how many were found. */
@Composable
private fun NetworkSearch(state: UiState, enabled: Boolean, onSearch: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val found = state.networkRenderers.size
        Text(
            when {
                state.networkSearching -> "Searching the network for UPnP/DLNA devices..."
                found == 0 -> "No network devices found (UPnP/DLNA)."
                found == 1 -> "1 network device found (UPnP/DLNA)."
                else -> "$found network devices found (UPnP/DLNA)."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        InfoButton(WikiTopic.NETWORK_OUTPUT)
        TextButton(onClick = onSearch, enabled = enabled && !state.networkSearching) { Text("Search") }
    }
}

@Composable
internal fun Section(title: String, help: WikiTopic? = null) {
    if (help == null) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            InfoButton(help)
        }
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun NumberField(
    label: String,
    value: String,
    suffix: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Decimal,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1) },
        suffix = if (suffix.isEmpty()) null else ({ Text(suffix) }),
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = modifier,
    )
}

@Composable
internal fun <T> Choice(
    label: String,
    options: List<T>,
    selected: T,
    text: (T) -> String,
    enabled: Boolean,
    help: WikiTopic? = null,
    onSelect: (T) -> Unit,
) {
    Column {
        if (help == null) Text(label, style = MaterialTheme.typography.labelLarge) else LabelWithInfo(label, help)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) {
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(text(option)) },
                    enabled = enabled,
                )
            }
        }
    }
}
