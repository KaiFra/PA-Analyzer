package de.flkaiser.audioanalyzer.tools.transfer

import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.ui.SaveToDatabaseButton
import de.flkaiser.audioanalyzer.ui.defaultRecordName
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.dsp.TransferEstimate
import de.flkaiser.audioanalyzer.live.PlaybackCapture
import de.flkaiser.audioanalyzer.tools.ChoiceChips
import de.flkaiser.audioanalyzer.tools.LabeledSlider
import de.flkaiser.audioanalyzer.tools.ReadoutCard
import de.flkaiser.audioanalyzer.tools.SettingsHeading
import de.flkaiser.audioanalyzer.tools.align.Legend
import de.flkaiser.audioanalyzer.ui.ChartState
import de.flkaiser.audioanalyzer.ui.ChartTheme
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.Status
import de.flkaiser.audioanalyzer.ui.FrequencyPlot
import de.flkaiser.audioanalyzer.ui.PlotSeries
import de.flkaiser.audioanalyzer.wiki.WikiTopic

/**
 * Live transfer function: play music on the phone (to the speaker) and hold it towards the speaker; the
 * chart shows how the speaker and room change the music, without sweeps.
 */
@Composable
fun TransferScreen(state: TransferUiState, actions: TransferActions, modifier: Modifier = Modifier, database: ActiveDatabase? = null) {
    val context = LocalContext.current
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) PlaybackCapture.start(context, result.resultCode, data)
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!PlaybackCapture.supported) {
            Text("The transfer function compares the phone's own audio with the microphone, which needs Android 10 or newer.", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        if (!state.captureActive) {
            Text(
                "Play music from any app on this phone to the speaker (e.g. over Bluetooth). The app compares what the phone sends with what the microphone hears, so you can tune the EQ with music instead of sweeps. Android asks once for permission to capture the phone's audio.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { runCatching { consent.launch(PlaybackCapture.consentIntent(context)) } }) { Text("Allow phone audio") }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val d = state.delay
            ReadoutCard(
                "Delay", when {
                    state.searchingDelay -> "…"
                    d == null -> "-"
                    else -> "%.1f".format(d.ms)
                },
                Modifier.weight(1f), unit = if (d != null && !state.searchingDelay) "ms" else "",
                accent = if (d != null && !d.reliable) ChartTheme.palette.status(Status.WARNING) else null,
            )
            ReadoutCard("Averaged", (state.estimate?.blocks ?: 0).toString(), Modifier.weight(1f), unit = "blocks")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = actions::findDelay, enabled = state.running) { Text("Find delay") }
            TextButton(onClick = actions::resetAverage, enabled = state.running) { Text("Restart") }
            SaveToDatabaseButton(database, enabled = state.estimate != null, defaultName = { defaultRecordName("Transfer function") }, onSave = actions::save)
        }
        if (state.delay?.reliable == false) {
            Text("The delay is uncertain: is music playing, and does the microphone hear the speaker?", style = MaterialTheme.typography.bodySmall, color = ChartTheme.palette.status(Status.WARNING))
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        state.estimate?.let { TransferCharts(it, state.settings.minCoherence) }
            ?: Text(if (state.running) "Listening… play music on the phone." else "Not running.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun TransferCharts(e: TransferEstimate, minCoherence: Double) {
    val mag = remember { ChartState(20.0..20_000.0, defaultY = -24.0..12.0) }
    val phase = remember { ChartState(20.0..20_000.0, defaultY = -180.0..180.0) }
    val magY = mag.yRange ?: (-24.0..12.0)
    val coherenceDb = DoubleArray(e.coherence.size) { magY.start + (magY.endInclusive - magY.start) * 0.25 * e.coherence[it] }
    // Magnitude and phase are one measured response, so both are drawn in its colour.
    val palette = ChartTheme.palette
    val response = palette.style(CurveRole.MEASURED)
    val coherence = palette.style(CurveRole.COHERENCE)
    Text("Magnitude (0 dB = average of 200 Hz-2 kHz)", style = MaterialTheme.typography.labelMedium)
    FrequencyPlot(
        series = listOf(
            PlotSeries(e.frequencies, coherenceDb, coherence, fill = true),
            PlotSeries(e.frequencies, e.normalizedMagnitude(minCoherence), response),
        ),
        xRange = mag.xRange,
        yRange = magY,
        cursorHz = mag.cursorHz,
        gestures = mag.gestures { magY },
        modifier = Modifier.fillMaxWidth().height(220.dp),
    )
    val phaseY = phase.yRange ?: (-180.0..180.0)
    val phaseShown = DoubleArray(e.phaseDeg.size) { if (e.coherence[it] >= minCoherence) e.phaseDeg[it] else Double.NaN }
    Text("Phase (degrees, delay removed)", style = MaterialTheme.typography.labelMedium)
    FrequencyPlot(
        series = listOf(PlotSeries(e.frequencies, phaseShown, palette.style(CurveRole.MEASURED, width = 2f))),
        xRange = phase.xRange,
        yRange = phaseY,
        cursorHz = phase.cursorHz,
        gestures = phase.gestures { phaseY },
        modifier = Modifier.fillMaxWidth().height(150.dp),
    )
    Legend(listOf("Magnitude and phase" to response, "Coherence" to coherence))
}

@Composable
fun TransferSettingsContent(settings: TransferSettings, onChange: (TransferSettings) -> Unit, sampleRate: Int = 48_000, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SettingsHeading("Analysis", help = WikiTopic.TRANSFER_FUNCTION)
        ChoiceChips("FFT size", TransferSettings.FFT_SIZES, settings.fftSize, { "${it / 1024}k" }) { onChange(settings.copy(fftSize = it)) }
        Text(
            "%.1f Hz resolution, %.0f ms per block. Larger is finer in the bass but slower.".format(sampleRate.toDouble() / settings.fftSize, settings.fftSize * 1000.0 / sampleRate),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LabeledSlider("Averaging", settings.averaging, 0.0..0.98, { "%.2f".format(it) }, { onChange(settings.copy(averaging = it)) }, step = 0.02,
            description = "Higher is calmer, lower follows changes faster.")
        ChoiceChips("Smoothing", TransferSettings.SMOOTHINGS, settings.smoothing, { "1/$it oct" }) { onChange(settings.copy(smoothing = it)) }
    }
}
