package de.flkaiser.audioanalyzer.tools.align

import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.tools.KeepScreenOn
import de.flkaiser.audioanalyzer.ui.SaveToDatabaseButton
import de.flkaiser.audioanalyzer.ui.defaultRecordName
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.settings.LastSweep
import de.flkaiser.audioanalyzer.tools.OutputLine
import de.flkaiser.audioanalyzer.ui.CopyLastRun
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.dsp.AlignSource
import de.flkaiser.audioanalyzer.dsp.AlignmentResult
import de.flkaiser.audioanalyzer.tools.ChoiceChips
import de.flkaiser.audioanalyzer.tools.LabeledSlider
import de.flkaiser.audioanalyzer.tools.ReadoutCard
import de.flkaiser.audioanalyzer.tools.SettingsHeading
import de.flkaiser.audioanalyzer.tools.formatHz
import de.flkaiser.audioanalyzer.ui.ChartState
import de.flkaiser.audioanalyzer.ui.ChartTheme
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.CurveStyle
import de.flkaiser.audioanalyzer.ui.CurveSwatch
import de.flkaiser.audioanalyzer.ui.Status
import de.flkaiser.audioanalyzer.ui.FrequencyPlot
import de.flkaiser.audioanalyzer.ui.PlotSeries
import de.flkaiser.audioanalyzer.wiki.WikiTopic


/** Sub/top alignment: start, then the suggested delay and polarity with the summed response. */
@Composable
fun AlignScreen(state: AlignUiState, actions: AlignActions, audio: AudioSetup? = null, modifier: Modifier = Modifier, database: ActiveDatabase? = null) {
    val s = state.settings
    KeepScreenOn(state.running)
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Plays a sweep on the ${if (s.subOnLeft) "left" else "right"} channel (sub), then on the ${if (s.subOnLeft) "right" else "left"} (top). " +
                "Place the phone where sub and top should add up, e.g. at the listening position or the mixing desk.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        audio?.let { OutputLine(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.running) OutlinedButton(onClick = actions::cancel) { Text("Cancel") }
            else Button(onClick = actions::start) { Text(if (state.result == null) "Measure" else "Measure again") }
            if (state.running) {
                LinearProgressIndicator(progress = { state.progress.toFloat() }, modifier = Modifier.weight(1f))
            } else if (state.result != null) {
                SaveToDatabaseButton(database, enabled = true, defaultName = { defaultRecordName("Sub/top alignment") }, onSave = actions::save)
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        state.result?.let { AlignResultView(it) }
    }
}

@Composable
fun AlignResultView(r: AlignmentResult) {
    val palette = ChartTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val target = if (r.delaySource == AlignSource.FIRST) "sub" else "top"
        ReadoutCard(
            if (r.delayMs < 0.05) "Delay" else "Delay the $target by",
            "%.2f".format(r.delayMs),
            Modifier.fillMaxWidth(),
            unit = "ms  (%.2f m)".format(r.delayMeters),
            big = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReadoutCard(
                "Top polarity", if (r.invertSecond) "Invert" else "Normal", Modifier.weight(1f),
                accent = if (r.invertSecond) palette.status(Status.CRITICAL) else null,
            )
            ReadoutCard("Crossover", formatHz(r.crossoverHz), Modifier.weight(1f), unit = if (r.crossoverDetected) "found" else "set")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReadoutCard("Summation before", "%.0f".format(100 * r.summationBefore), Modifier.weight(1f), unit = "%")
            ReadoutCard("After", "%.0f".format(100 * r.summationAfter), Modifier.weight(1f), unit = "%", accent = palette.color(CurveRole.WITH_EQ))
        }
        Text(
            "At the crossover the sum is %+.1f dB over the louder source now, %+.1f dB with the suggestion.".format(r.crossoverGainBeforeDb, r.crossoverGainAfterDb),
            style = MaterialTheme.typography.bodySmall,
        )
        val chart = remember(r) { ChartState(20.0..2_000.0) }
        val sub = palette.style(CurveRole.SUB)
        val top = palette.style(CurveRole.TOP, width = 2f)
        val before = palette.style(CurveRole.BEFORE)
        val after = palette.style(CurveRole.WITH_EQ, width = 3f)
        val series = listOf(
            PlotSeries(r.frequencies, r.firstDb, sub),
            PlotSeries(r.frequencies, r.secondDb, top),
            PlotSeries(r.frequencies, r.sumBeforeDb, before),
            PlotSeries(r.frequencies, r.sumAfterDb, after),
        )
        val peak = series.flatMap { s -> s.values.indices.filter { r.frequencies[it] <= 2_000 }.map { s.values[it] } }.filter { it.isFinite() }.maxOrNull() ?: 0.0
        val y = (Math.ceil(peak / 6) * 6 - 36)..(Math.ceil(peak / 6) * 6 + 6)
        FrequencyPlot(
            series = series,
            xRange = chart.xRange,
            yRange = chart.yRange ?: y,
            cursorHz = chart.cursorHz,
            gestures = chart.gestures { y },
            modifier = Modifier.fillMaxWidth().height(240.dp),
        )
        Legend(listOf("Sub" to sub, "Top" to top, "Sum now" to before, "Sum aligned" to after))
        Text(
            "Arrival difference of the impulse peaks: %+.2f ms (the sub's peak comes late by its low-pass delay, so the suggestion uses the phase at the crossover).".format(r.arrivalDifferenceMs),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (w in r.warnings) Text(w, style = MaterialTheme.typography.bodySmall, color = palette.status(Status.WARNING))
    }
}

/** Legend of a tool's chart: each curve's line key ([CurveSwatch]) and name. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Legend(items: List<Pair<String, CurveStyle>>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((label, style) in items) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CurveSwatch(style)
                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

@Composable
fun AlignSettingsContent(settings: AlignSettings, onChange: (AlignSettings) -> Unit, lastSweep: LastSweep? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SettingsHeading("Channels")
        ChoiceChips("Sub plays on", listOf(true, false), settings.subOnLeft, { if (it) "Left" else "Right" }) { onChange(settings.copy(subOnLeft = it)) }
        SettingsHeading("Crossover", help = WikiTopic.TIME_ALIGNMENT)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Find automatically", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = settings.crossoverHz == null, onCheckedChange = { onChange(settings.copy(crossoverHz = if (it) null else 100.0)) })
        }
        settings.crossoverHz?.let { hz ->
            LabeledSlider("Crossover", hz, 40.0..300.0, { "%.0f Hz".format(it) }, { onChange(settings.copy(crossoverHz = it)) }, step = 5.0)
        }
        LabeledSlider(
            "Search range", settings.maxDelayMs, 5.0..50.0, { "±%.0f ms".format(it) }, { onChange(settings.copy(maxDelayMs = it)) }, step = 5.0,
            description = "Largest delay considered (10 ms is about 3.4 m).",
        )
        SettingsHeading("Sweep", help = WikiTopic.SWEEP)
        CopyLastRun(lastSweep, AlignViewModel.TOOL, changes = { it.applyTo(settings) != settings }) { onChange(it.applyTo(settings)) }
        LabeledSlider("Level", settings.levelDbfs, AlignSettings.LEVEL_RANGE, { "%.0f dBFS".format(it) }, { onChange(settings.copy(levelDbfs = it)) }, step = 1.0)
        LabeledSlider("Length", settings.sweepSec, AlignSettings.SWEEP_SEC_RANGE, { "%.0f s".format(it) }, { onChange(settings.copy(sweepSec = it)) }, step = 1.0)
    }
}
