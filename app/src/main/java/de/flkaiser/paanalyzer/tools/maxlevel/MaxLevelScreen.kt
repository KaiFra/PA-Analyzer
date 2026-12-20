package de.flkaiser.paanalyzer.tools.maxlevel

import de.flkaiser.paanalyzer.audio.AudioSetup
import de.flkaiser.paanalyzer.settings.LastSweep
import de.flkaiser.paanalyzer.tools.OutputLine
import de.flkaiser.paanalyzer.ui.CopyLastRun
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.flkaiser.paanalyzer.dsp.LevelStep
import de.flkaiser.paanalyzer.dsp.MaxLevelSettings
import de.flkaiser.paanalyzer.tools.LabeledSlider
import de.flkaiser.paanalyzer.tools.ReadoutCard
import de.flkaiser.paanalyzer.tools.SettingsHeading
import de.flkaiser.paanalyzer.tools.TabularNumbers
import de.flkaiser.paanalyzer.tools.align.Legend
import de.flkaiser.paanalyzer.ui.ChartTheme
import de.flkaiser.paanalyzer.ui.CurveRole
import de.flkaiser.paanalyzer.ui.Status
import de.flkaiser.paanalyzer.tools.formatHz
import de.flkaiser.paanalyzer.wiki.WikiTopic
import kotlin.math.ceil
import kotlin.math.max


@Composable
fun MaxLevelScreen(state: MaxLevelUiState, actions: MaxLevelActions, audio: AudioSetup? = null, modifier: Modifier = Modifier) {
    val s = state.settings
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Plays ${s.steps.size} sweeps from %.0f to %.0f dBFS (%s to %s) and stops early once the system compresses by %.0f dB or distorts by %.0f %%. Start with the amplifier turned down and ear protection on.".format(
                s.startDbfs, s.stopDbfs, formatHz(s.startHz), formatHz(s.endHz), s.stopCompressionDb, s.stopThdPercent,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        audio?.let { OutputLine(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.running) OutlinedButton(onClick = actions::cancel) { Text("Stop") } else Button(onClick = actions::start) { Text("Start test") }
            state.currentDbfs?.let { level ->
                Column(Modifier.weight(1f)) {
                    Text("Step ${state.steps.size + 1} of ${s.steps.size}: %.0f dBFS".format(level), style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(progress = { ((state.steps.size + state.stepProgress) / s.steps.size).toFloat() }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        val palette = ChartTheme.palette
        state.result?.let { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadoutCard("Clean up to", r.maxCleanDbfs?.let { "%.0f".format(it) } ?: "-", Modifier.weight(1f), unit = "dBFS", accent = palette.status(Status.GOOD))
                ReadoutCard("Limited by", shortLimit(r.limitedBy), Modifier.weight(1f), accent = if (r.limitedBy != null) palette.status(Status.WARNING) else null)
            }
            if (state.stoppedEarly) Text("Stopped early at the stop limits.", style = MaterialTheme.typography.bodySmall, color = palette.status(Status.WARNING))
        }
        if (state.steps.isNotEmpty()) {
            LevelChart(state.steps, s, Modifier.fillMaxWidth().height(200.dp))
            Legend(listOf("Compression (dB)" to palette.style(CurveRole.MEASURED), "THD (%)" to palette.style(CurveRole.THD)))
            StepTable(state.steps, s)
        }
    }
}

@Composable
private fun StepTable(steps: List<LevelStep>, s: MaxLevelSettings) {
    val warning = ChartTheme.palette.status(Status.WARNING)
    val critical = ChartTheme.palette.status(Status.CRITICAL)
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            for (h in listOf("Level", "Compr.", "Low", "Mid", "High", "THD")) {
                Text(h, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
        }
        HorizontalDivider()
        for (st in steps) {
            val bad = st.compressionDb >= s.compressionLimitDb || st.thdPercent >= s.thdLimitPercent || st.clipped
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                val style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers)
                Text("%.0f".format(st.levelDbfs), style = style, modifier = Modifier.weight(1f))
                Text("%.1f".format(st.compressionDb), style = style, color = if (st.compressionDb >= s.compressionLimitDb) warning else Color.Unspecified, modifier = Modifier.weight(1f))
                Text(fmt(st.lowCompressionDb), style = style, modifier = Modifier.weight(1f))
                Text(fmt(st.midCompressionDb), style = style, modifier = Modifier.weight(1f))
                Text(fmt(st.highCompressionDb), style = style, modifier = Modifier.weight(1f))
                Text(
                    if (st.clipped) "clip" else "%.1f %%".format(st.thdPercent),
                    style = style,
                    color = if (bad && (st.thdPercent >= s.thdLimitPercent || st.clipped)) critical else Color.Unspecified,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun fmt(v: Double) = if (v.isFinite()) "%.1f".format(v) else "-"

/** Compression (left axis, dB) and THD (right axis, %) over the level. */
@Composable
private fun LevelChart(steps: List<LevelStep>, s: MaxLevelSettings, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
    // Compression is derived from the measured response (blue), distortion is THD (red), as everywhere.
    val compressionColor = ChartTheme.palette.color(CurveRole.MEASURED)
    val thdColor = ChartTheme.palette.color(CurveRole.THD)
    Canvas(modifier.background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp)).padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 18.dp)) {
        val maxComp = max(4.0, ceil(steps.maxOf { if (it.compressionDb.isFinite()) it.compressionDb else 0.0 }))
        val maxThd = max(10.0, ceil(steps.maxOf { if (it.thdPercent.isFinite()) it.thdPercent else 0.0 } / 5) * 5)
        fun x(level: Double) = ((level - s.startDbfs) / (s.stopDbfs - s.startDbfs) * size.width).toFloat()
        fun yc(v: Double) = (size.height * (1 - v.coerceIn(0.0, maxComp) / maxComp)).toFloat()
        fun yt(v: Double) = (size.height * (1 - v.coerceIn(0.0, maxThd) / maxThd)).toFloat()
        for (level in s.steps) {
            drawLine(grid, Offset(x(level), 0f), Offset(x(level), size.height), strokeWidth = 1f)
            val t = measurer.measure("%.0f".format(level), label)
            drawText(t, topLeft = Offset(x(level) - t.size.width / 2, size.height + 2))
        }
        drawLine(compressionColor.copy(alpha = 0.6f), Offset(0f, yc(s.compressionLimitDb)), Offset(size.width, yc(s.compressionLimitDb)), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
        drawLine(thdColor.copy(alpha = 0.6f), Offset(0f, yt(s.thdLimitPercent)), Offset(size.width, yt(s.thdLimitPercent)), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
        val lc = measurer.measure("%.0f dB".format(maxComp), label.copy(color = compressionColor))
        drawText(lc, topLeft = Offset(-lc.size.width - 4f, 0f))
        val lt = measurer.measure("%.0f %%".format(maxThd), label.copy(color = thdColor))
        drawText(lt, topLeft = Offset(size.width + 4f, 0f))
        fun curve(values: List<Double>, y: (Double) -> Float, color: Color) {
            val path = Path()
            var started = false
            steps.forEachIndexed { i, st ->
                val v = values[i]
                if (!v.isFinite()) return@forEachIndexed
                if (started) path.lineTo(x(st.levelDbfs), y(v)) else path.moveTo(x(st.levelDbfs), y(v))
                started = true
                drawCircle(color, 4f, Offset(x(st.levelDbfs), y(v)))
            }
            drawPath(path, color, style = Stroke(width = 3f))
        }
        curve(steps.map { it.compressionDb }, ::yc, compressionColor)
        curve(steps.map { it.thdPercent }, ::yt, thdColor)
    }
}

@Composable
fun MaxLevelSettingsContent(settings: MaxLevelSettings, onChange: (MaxLevelSettings) -> Unit, lastSweep: LastSweep? = null, modifier: Modifier = Modifier) {
    fun change(new: MaxLevelSettings) {
        if (new.validate().isEmpty()) onChange(new)
    }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SettingsHeading("Levels")
        LabeledSlider("Start", settings.startDbfs, -50.0..-6.0, { "%.0f dBFS".format(it) }, { change(settings.copy(startDbfs = it)) }, step = 1.0)
        LabeledSlider("Stop", settings.stopDbfs, -30.0..0.0, { "%.0f dBFS".format(it) }, { change(settings.copy(stopDbfs = it)) }, step = 1.0)
        LabeledSlider("Step", settings.stepDb, 1.0..6.0, { "%.0f dB".format(it) }, { change(settings.copy(stepDb = it)) }, step = 1.0,
            description = "${settings.steps.size} steps (at most ${MaxLevelSettings.MAX_STEPS}).")
        SettingsHeading("Sweep", help = WikiTopic.SWEEP)
        CopyLastRun(lastSweep, MaxLevelViewModel.TOOL, changes = { it.applyTo(settings) != settings }) { change(it.applyTo(settings)) }
        LabeledSlider("From", settings.startHz, MaxLevelSettings.START_HZ_RANGE, { "%.0f Hz".format(it) }, { change(settings.copy(startHz = it)) }, step = 10.0)
        LabeledSlider("To", settings.endHz, MaxLevelSettings.END_HZ_RANGE, { formatHz(it) }, { change(settings.copy(endHz = it)) }, step = 1_000.0)
        LabeledSlider("Length", settings.sweepSec, MaxLevelSettings.SWEEP_SEC_RANGE, { "%.0f s".format(it) }, { change(settings.copy(sweepSec = it)) }, step = 1.0)
        SettingsHeading("Limits", help = WikiTopic.MAX_LEVEL)
        LabeledSlider("Compression starts at", settings.compressionLimitDb, 0.5..3.0, { "%.1f dB".format(it) }, {
            change(settings.copy(compressionLimitDb = it, stopCompressionDb = maxOf(it, settings.stopCompressionDb)))
        }, step = 0.5)
        LabeledSlider("Distortion starts at", settings.thdLimitPercent, 1.0..10.0, { "%.0f %%".format(it) }, {
            change(settings.copy(thdLimitPercent = it, stopThdPercent = maxOf(it, settings.stopThdPercent)))
        }, step = 1.0)
        LabeledSlider("Stop at compression", settings.stopCompressionDb, settings.compressionLimitDb..6.0, { "%.1f dB".format(it) }, { change(settings.copy(stopCompressionDb = it)) }, step = 0.5)
        LabeledSlider("Stop at distortion", settings.stopThdPercent, settings.thdLimitPercent..30.0, { "%.0f %%".format(it) }, { change(settings.copy(stopThdPercent = it)) }, step = 1.0)
    }
}

private fun shortLimit(limit: String?): String = when (limit) {
    null -> "Nothing"
    "Microphone clipping" -> "Mic clip"
    "Compression and distortion" -> "Compr. + THD"
    "Distortion" -> "THD"
    else -> limit
}
