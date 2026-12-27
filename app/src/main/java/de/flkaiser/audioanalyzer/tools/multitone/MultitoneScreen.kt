package de.flkaiser.audioanalyzer.tools.multitone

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
import androidx.compose.material3.LinearProgressIndicator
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
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.tools.KeepScreenOn
import de.flkaiser.audioanalyzer.ui.SaveToDatabaseButton
import de.flkaiser.audioanalyzer.ui.defaultRecordName
import de.flkaiser.audioanalyzer.dsp.MultitoneResult
import de.flkaiser.audioanalyzer.dsp.MultitoneSettings
import de.flkaiser.audioanalyzer.dsp.MultitoneSignal
import de.flkaiser.audioanalyzer.dsp.DistortionUnit
import de.flkaiser.audioanalyzer.tools.ChoiceChips
import de.flkaiser.audioanalyzer.tools.LabeledSlider
import de.flkaiser.audioanalyzer.tools.OutputLine
import de.flkaiser.audioanalyzer.tools.ReadoutCard
import de.flkaiser.audioanalyzer.tools.SettingsHeading
import de.flkaiser.audioanalyzer.tools.align.Legend
import de.flkaiser.audioanalyzer.tools.formatDb
import de.flkaiser.audioanalyzer.tools.formatHz
import de.flkaiser.audioanalyzer.tools.shareFile
import de.flkaiser.audioanalyzer.ui.ChartPalette
import de.flkaiser.audioanalyzer.ui.ChartState
import de.flkaiser.audioanalyzer.ui.ChartTheme
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.FrequencyPlot
import de.flkaiser.audioanalyzer.ui.PlotMath
import de.flkaiser.audioanalyzer.ui.PlotReduce
import de.flkaiser.audioanalyzer.ui.PlotSeries
import de.flkaiser.audioanalyzer.ui.Status
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import kotlin.math.abs
import kotlin.math.ln

/** Multitone distortion: start, then fundamental, distortion and noise over frequency. */
@Composable
fun MultitoneScreen(
    state: MultitoneUiState,
    actions: MultitoneActions,
    audio: AudioSetup? = null,
    modifier: Modifier = Modifier,
    database: ActiveDatabase? = null,
) {
    val s = state.settings.forRate(audio?.sampleRate ?: state.settings.sampleRate)
    val tones = remember(s) { MultitoneSignal.toneBins(s).size }
    KeepScreenOn(state.running)
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Plays $tones tones at once (${s.tonesPerOctave} per octave, ${formatHz(s.startHz)} to ${formatHz(s.endHz)}) at %.0f dBFS RMS for about %.0f s. ".format(s.levelDbfs, s.durationSec) +
                "What the microphone hears between the tones is distortion (harmonics and intermodulation) or noise.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        audio?.let { OutputLine(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.running) OutlinedButton(onClick = actions::cancel) { Text("Stop") }
            else Button(onClick = actions::start) { Text(if (state.result == null) "Measure" else "Measure again") }
            state.stage?.let { stage ->
                Column(Modifier.weight(1f)) {
                    Text(stage.label, style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(progress = { state.progress.toFloat() }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        state.result?.let { result ->
            MultitoneResultView(result, state.view, actions::selectView)
            val context = LocalContext.current
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SaveToDatabaseButton(database, enabled = !state.running, defaultName = { defaultRecordName("Multitone", state.createdAtMillis) }, onSave = actions::save)
                TextButton(onClick = { actions.export()?.let { (file, csv) -> shareFile(context, file, "text/csv", csv.toByteArray(), "Share measurement") } }) {
                    Text("Share as CSV")
                }
            }
        }
    }
}

@Composable
fun MultitoneResultView(r: MultitoneResult, view: MultitoneView, onView: (MultitoneView) -> Unit) {
    val palette = ChartTheme.palette
    val unit = ChartTheme.distortion
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val noisy = r.noiseLimitPercent.isFinite() && r.noiseLimitPercent > 0.7 * r.totalDistortionPercent
            ReadoutCard(
                "Total distortion", unit.number(r.totalDistortionPercent), Modifier.weight(1f), unit = unit.unit,
                accent = if (noisy) palette.status(Status.WARNING) else null,
            )
            ReadoutCard("Noise limit", unit.number(r.noiseLimitPercent), Modifier.weight(1f), unit = unit.unit)
        }
        ChoiceChips(null, MultitoneView.entries, view, { it.label }, onView)
        MultitoneChart(r, view, palette)
        for (w in r.warnings) Text(w, style = MaterialTheme.typography.bodySmall, color = palette.status(Status.WARNING))
        Text(
            buildList {
                add("Crest factor %.1f dB".format(r.crestFactorDb))
                add("level %.1f dBFS RMS".format(r.levelDbfs))
                add("input peak %.1f dBFS".format(r.inputPeakDbfs))
                add("clock %+.1f ppm".format(r.clockPpm))
                add("${r.settings.averages} averages")
                r.calibration?.let { add("calibrated with $it") }
            }.joinToString(", ") + ".",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MultitoneChart(r: MultitoneResult, view: MultitoneView, palette: ChartPalette) {
    val f = r.frequencies
    val full = (r.frequencies.first() / 1.2).coerceAtLeast(10.0)..(r.frequencies.last() * 1.2).coerceAtMost(24_000.0)
    val chart = remember(r, view) { ChartState(full, defaultY = if (view == MultitoneView.RELATIVE) -90.0..0.0 else null) }
    val fundamental = palette.style(CurveRole.MEASURED)
    // Multitone distortion is total distortion, so it takes the distortion red of THD.
    val distortion = palette.style(CurveRole.THD)
    val noise = palette.style(CurveRole.NOISE_FLOOR)
    val unit = ChartTheme.distortion
    val (series, legend, caption) = when (view) {
        MultitoneView.LEVELS -> Triple(
            listOf(
                PlotSeries(f, r.noiseDb, noise),
                PlotSeries(f, r.distortionDb, distortion),
                PlotSeries(f, r.fundamentalDb, fundamental),
            ),
            listOf("Fundamental" to fundamental, "Distortion" to distortion, "Noise floor" to noise),
            "dB re full scale out and in. Distortion and noise summed between the neighbouring tones.",
        )
        MultitoneView.RELATIVE -> Triple(
            listOf(
                PlotSeries(f, r.relativeNoiseDb, noise),
                PlotSeries(f, r.relativeDistortionDb, distortion),
            ),
            listOf("Distortion" to distortion, "Noise floor" to noise),
            if (unit == DistortionUnit.PERCENT) "Percent of the fundamental (log scale)." else "dB re fundamental: -20 dB = 10 %, -40 dB = 1 %, -60 dB = 0.1 %.",
        )
        MultitoneView.SPECTRUM -> Triple(
            listOf(
                PlotSeries(r.spectrumHz, r.noiseSpectrumDb, palette.style(CurveRole.NOISE_FLOOR, width = 1f), reduce = PlotReduce.MAX),
                PlotSeries(r.spectrumHz, r.spectrumDb, palette.style(CurveRole.THD, width = 1.2f), reduce = PlotReduce.MAX),
                PlotSeries(f, r.fundamentalDb, fundamental),
            ),
            listOf("Tones" to fundamental, "Between the tones" to distortion, "Noise" to noise),
            "Single FFT bins: the tones, and the highest bin between them per 1/96 octave.",
        )
    }
    val autoY = { PlotMath.autoRange(series.map { it.values }, minSpan = 40.0, maxSpan = 120.0, step = 10.0) }
    val yRange = chart.yRange ?: autoY()
    Text(caption, style = MaterialTheme.typography.labelMedium)
    FrequencyPlot(
        series = series,
        xRange = chart.xRange,
        yRange = yRange,
        cursorHz = chart.cursorHz,
        gestures = chart.gestures(autoY),
        modifier = Modifier.fillMaxWidth().height(240.dp),
        yLabel = if (view == MultitoneView.RELATIVE && unit == DistortionUnit.PERCENT) { v -> DistortionUnit.axisPercent(v) } else { v -> "%.0f".format(v) },
    )
    Legend(legend)
    chart.cursorHz?.let { hz -> CursorLine(r, hz, unit) }
}

/** Values of the tone nearest the cursor. */
@Composable
private fun CursorLine(r: MultitoneResult, hz: Double, unit: DistortionUnit) {
    val i = r.frequencies.indices.minBy { abs(ln(r.frequencies[it] / hz)) }
    val rel = r.relativeDistortionDb[i]
    val text = buildString {
        append("${formatHz(r.frequencies[i])}: fundamental ${formatDb(r.fundamentalDb[i])} dB")
        if (!rel.isNaN()) {
            append(", distortion ${unit.formatDb(rel)}")
            if (!r.aboveNoise(i)) append(", at the noise floor")
        }
    }
    Text(text, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun MultitoneSettingsContent(settings: MultitoneSettings, onChange: (MultitoneSettings) -> Unit, sampleRate: Int = 48_000, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        MultitoneSignalSettings(settings, onChange, sampleRate)
    }
}

/**
 * The multitone's signal settings, for the multitone tool and for tools that play it, like the
 * stepped measurement ([showLevel] false there: the level is what it steps). No scrolling of its own.
 */
@Composable
fun MultitoneSignalSettings(settings: MultitoneSettings, onChange: (MultitoneSettings) -> Unit, sampleRate: Int = 48_000, showLevel: Boolean = true, heading: String = "Signal") {
    fun change(new: MultitoneSettings) {
        if (new.validate().isEmpty()) onChange(new)
    }
    val effective = settings.forRate(sampleRate)
    Column {
        SettingsHeading(heading, help = WikiTopic.MULTITONE)
        if (showLevel) {
            LabeledSlider(
                "Level (RMS)", settings.levelDbfs, -50.0..-settings.crestFactorDb, { "%.0f dBFS".format(it) },
                { change(settings.copy(levelDbfs = it)) }, step = 1.0,
                description = "Peaks reach about %.0f dBFS. Start low with the amplifier turned down.".format(settings.levelDbfs + settings.crestFactorDb),
            )
        }
        ChoiceChips("Crest factor", MultitoneSettings.CREST_FACTORS_DB, settings.crestFactorDb, { "%.0f dB".format(it) }) {
            change(settings.copy(crestFactorDb = it, levelDbfs = minOf(settings.levelDbfs, -it)))
        }
        Text(
            "12 dB is about what music and pink noise have. 10 dB is the lowest these tones allow and gives the most level for the same peaks.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LabeledSlider("From", settings.startHz, 10.0..200.0, { formatHz(it) }, { change(settings.copy(startHz = it)) }, step = 5.0)
        LabeledSlider(
            "To", settings.endHz, 2_000.0..20_000.0, { formatHz(it) }, { change(settings.copy(endHz = it)) }, step = 500.0,
            description = if (effective.endHz < settings.endHz) "At ${sampleRate / 1000.0} kHz the highest tone is ${formatHz(effective.endHz)}." else null,
        )
        ChoiceChips("Tones per octave", MultitoneSettings.TONES_PER_OCTAVE, settings.tonesPerOctave, { it.toString() }) {
            change(settings.copy(tonesPerOctave = it))
        }
        Text(
            "${MultitoneSignal.toneBins(effective).size} tones. More tones give more points, but each one less level.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingsHeading("Resolution and averaging", help = WikiTopic.MULTITONE)
        ChoiceChips("Period", MultitoneSettings.PERIODS_SEC, settings.periodSec, { "%.1f s".format(it) }) { change(settings.copy(periodSec = it)) }
        Text(
            "%.2f Hz between FFT bins. Longer periods separate the bass tones and their distortion better.".format(effective.binHz),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LabeledSlider(
            "Averages", settings.averages.toDouble(), MultitoneSettings.AVERAGES_RANGE.first.toDouble()..MultitoneSettings.AVERAGES_RANGE.last.toDouble(),
            { "%.0f".format(it) }, { change(settings.copy(averages = it.toInt())) }, step = 1.0,
            description = "Each doubling lowers the noise floor by 3 dB. The test takes about %.0f s.".format(effective.durationSec),
        )
    }
}
