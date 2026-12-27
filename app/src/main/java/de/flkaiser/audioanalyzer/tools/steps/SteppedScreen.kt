package de.flkaiser.audioanalyzer.tools.steps

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.dsp.DistortionUnit
import de.flkaiser.audioanalyzer.dsp.StepKind
import de.flkaiser.audioanalyzer.dsp.StepLimit
import de.flkaiser.audioanalyzer.dsp.StepMetric
import de.flkaiser.audioanalyzer.dsp.StepParameter
import de.flkaiser.audioanalyzer.dsp.StepPlan
import de.flkaiser.audioanalyzer.dsp.StepPoint
import de.flkaiser.audioanalyzer.dsp.StepSummary
import de.flkaiser.audioanalyzer.dsp.StepSweep
import de.flkaiser.audioanalyzer.dsp.dbToPercent
import de.flkaiser.audioanalyzer.dsp.formatX
import de.flkaiser.audioanalyzer.dsp.percentToDb
import de.flkaiser.audioanalyzer.settings.LastSweep
import de.flkaiser.audioanalyzer.tools.ChoiceChips
import de.flkaiser.audioanalyzer.tools.LabeledSlider
import de.flkaiser.audioanalyzer.tools.LocalSettingsEnabled
import de.flkaiser.audioanalyzer.tools.OutputLine
import de.flkaiser.audioanalyzer.tools.ReadoutCard
import de.flkaiser.audioanalyzer.tools.SettingsHeading
import de.flkaiser.audioanalyzer.tools.TabularNumbers
import de.flkaiser.audioanalyzer.tools.align.Legend
import de.flkaiser.audioanalyzer.tools.formatHz
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneSignalSettings
import de.flkaiser.audioanalyzer.ui.ChartPalette
import de.flkaiser.audioanalyzer.ui.ChartState
import de.flkaiser.audioanalyzer.ui.ChartTheme
import de.flkaiser.audioanalyzer.ui.CopyLastRun
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.CurveStyle
import de.flkaiser.audioanalyzer.ui.Dash
import de.flkaiser.audioanalyzer.ui.FrequencyPlot
import de.flkaiser.audioanalyzer.ui.PlotMath
import de.flkaiser.audioanalyzer.ui.PlotSeries
import de.flkaiser.audioanalyzer.ui.SaveToDatabaseButton
import de.flkaiser.audioanalyzer.ui.Status
import de.flkaiser.audioanalyzer.ui.defaultRecordName
import de.flkaiser.audioanalyzer.ui.pathEffect
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SteppedScreen(state: SteppedUiState, actions: SteppedActions, audio: AudioSetup? = null, modifier: Modifier = Modifier, database: ActiveDatabase? = null) {
    // The series is drawn with what it was measured with; the settings may already be the next one's.
    val s = state.measured
    val palette = ChartTheme.palette
    val unit = ChartTheme.distortion
    var remeasure by remember { mutableStateOf<StepPoint?>(null) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            intro(if (state.running) s else state.settings, unit) + " Start with the amplifier turned down and ear protection on; Stop ends the series at once.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        audio?.let { OutputLine(it) }
        if (state.running) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = actions::stop) { Text("Stop") }
                val done = state.summary?.points?.size ?: 0
                val planned = max(s.plan.plannedLevels.size, done + 1)
                Column(Modifier.weight(1f)) {
                    val again = state.currentStep <= done
                    val text = when {
                        state.pauseLeftSec != null -> "Pause before run ${done + 1}: ${state.pauseLeftSec} s"
                        state.currentLevel != null -> (if (again) "Step ${state.currentStep} again: " else "Step ${state.currentStep}: ") +
                            formatX(state.currentLevel, StepParameter.LEVEL) +
                            if (state.attempt > 1) ", try ${state.attempt} of ${SteppedViewModel.ATTEMPTS}" else ""
                        else -> "Starting…"
                    }
                    Text(text, style = MaterialTheme.typography.labelMedium)
                    val progress = if (again) state.stepProgress else (done + state.stepProgress) / planned
                    LinearProgressIndicator(progress = { progress.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val hasSteps = state.summary?.points?.isNotEmpty() == true
                if (state.continueLevel != null) {
                    Button(onClick = actions::resume) { Text("Continue at ${formatX(state.continueLevel, StepParameter.LEVEL)}") }
                    OutlinedButton(onClick = actions::start) { Text("Start over") }
                } else {
                    Button(onClick = actions::start) { Text("Start") }
                }
                if (hasSteps) {
                    SaveToDatabaseButton(database, enabled = true, defaultName = { defaultRecordName("Stepped measurement") }, onSave = actions::save)
                }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (!state.running && state.continueLevel != null && state.error != null) {
            Text(
                "Continue measures the step again and goes on; the steps so far are kept.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.continueBlocked?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        state.summary?.let { summary ->
            Readouts(summary, state, s)
            stopText(state, unit)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = if (summary.stop != null) palette.status(Status.WARNING) else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for ((metric, x) in summary.reached) {
                val limit = s.plan.limit(metric) ?: continue
                Text(
                    "${metric.label} ${metric.format(limit.threshold, unit)} reached at ${formatX(x, summary.parameter)}" + if (summary.parameter == StepParameter.LEVEL) " (interpolated)" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!state.splCalibrated && summary.points.isNotEmpty()) {
                Text(
                    "Output level is an estimate: calibrate the sound level meter for real dB SPL.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (summary.points.isNotEmpty()) {
                val metrics = chartMetrics(s)
                MetricChart(summary, s, metrics, unit, Modifier.fillMaxWidth().height(200.dp))
                Legend(metrics.map { m -> "${m.label} (${if (m.isDistortion) unit.unit else m.unit})" to metricStyle(m, palette) })
                StepCurvesChart(state.curves, s.kind, unit)
                StepTable(summary, s, unit, onRow = if (state.canRemeasure) { p -> remeasure = p } else null)
                if (state.canRemeasure) {
                    Text("Tap a step to measure it again.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    remeasure?.let { p ->
        AlertDialog(
            onDismissRequest = { remeasure = null },
            title = { Text("Measure step ${p.number} again?") },
            text = { Text("Plays ${formatX(p.levelDbfs, StepParameter.LEVEL)} again and puts the new result in place of this step. The other steps stay.") },
            confirmButton = {
                TextButton(onClick = {
                    remeasure = null
                    actions.remeasure(p.number)
                }) { Text("Measure again") }
            },
            dismissButton = { TextButton(onClick = { remeasure = null }) { Text("Cancel") } },
        )
    }
}

private fun intro(s: SteppedSettings, unit: DistortionUnit): String {
    val p = s.plan
    val what = when (s.kind) {
        StepKind.SWEEP -> "sweeps (%s to %s)".format(formatHz(s.sweep.startHz), formatHz(s.sweep.endHz))
        StepKind.MULTITONE -> "multitones (%s to %s, crest factor %.0f dB)".format(formatHz(s.multitone.startHz), formatHz(s.multitone.endHz), s.multitone.crestFactorDb)
    }
    val limits = p.limitsFor(s.kind).joinToString(", ") { "${it.metric.label} ${it.metric.format(it.threshold, unit)}" }
    fun n(v: Double) = "%.0f".format(v)
    return when (p.parameter) {
        StepParameter.LEVEL -> "Plays $what from ${n(p.startDbfs)} to ${n(p.stopDbfs)} dBFS${rms(s)} in ${n(p.stepDb)} dB steps and stops before the next step once a limit is reached: $limits."
        StepParameter.REPEAT -> "Plays $what at ${n(p.repeatLevelDbfs)} dBFS${rms(s)} ${p.repeats} times, ${n(p.pauseSec)} s apart, and stops once a limit is reached: $limits."
    }
}

/** A multitone's level is its RMS level. */
private fun rms(s: SteppedSettings) = if (s.kind == StepKind.MULTITONE) " (RMS)" else ""

@Composable
private fun Readouts(summary: StepSummary, state: SteppedUiState, s: SteppedSettings) {
    val palette = ChartTheme.palette
    val stop = summary.stop
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (summary.parameter) {
            StepParameter.LEVEL -> ReadoutCard(
                "Clean up to",
                summary.lastClean?.let { formatX(it.levelDbfs, StepParameter.LEVEL).removeSuffix(" dBFS") } ?: "-",
                Modifier.weight(1f),
                unit = "dBFS",
                accent = palette.status(Status.GOOD),
            )
            StepParameter.REPEAT -> {
                val last = summary.points.last()
                ReadoutCard("Compression after %.0f s".format(last.timeSec), "%.1f".format(last[StepMetric.COMPRESSION]), Modifier.weight(1f), unit = "dB")
            }
        }
        val stopMetric = stop?.metric
        // Short, so it fits the card: what ended the series.
        val stoppedBy = when {
            stopMetric != null -> stopMetric.short
            stop != null -> "Clip"
            state.running -> "-"
            summary.complete -> "None"
            else -> "Ended early"
        }
        ReadoutCard("Stopped by", stoppedBy, Modifier.weight(1f), accent = if (stop != null) palette.status(Status.WARNING) else null)
        val out = summary.lastClean?.get(StepMetric.OUTPUT_LEVEL) ?: Double.NaN
        if (s.kind.metrics.contains(StepMetric.OUTPUT_LEVEL) && out.isFinite()) {
            ReadoutCard(if (state.splCalibrated) "Output" else "Output ~", "%.0f".format(out), Modifier.weight(1f), unit = "dB")
        }
    }
}

/** What the metric chart draws: compression, the measurement's distortion, and every other metric with a limit (not the output level). */
private fun chartMetrics(s: SteppedSettings): List<StepMetric> {
    val limited = s.plan.limitsFor(s.kind).map { it.metric }
    return s.kind.metrics.filter { m ->
        m != StepMetric.OUTPUT_LEVEL && (m == StepMetric.COMPRESSION || m == s.kind.distortion || m in limited)
    }
}

/** Colour of a metric, as its curve is drawn elsewhere: compression from the response (blue), THD red, harmonics and rub & buzz in theirs. */
private fun metricStyle(m: StepMetric, palette: ChartPalette): CurveStyle = when (m) {
    StepMetric.COMPRESSION -> palette.style(CurveRole.MEASURED, width = 2.5f)
    StepMetric.COMPRESSION_LOW -> palette.style(CurveRole.SUB, width = 1.5f)
    StepMetric.COMPRESSION_MID -> CurveStyle(palette.harmonic(5), width = 1.5f)
    StepMetric.COMPRESSION_HIGH -> CurveStyle(palette.harmonic(3), width = 1.5f)
    StepMetric.THD, StepMetric.MULTITONE_DISTORTION -> palette.style(CurveRole.THD, width = 2.5f)
    StepMetric.THD_MAX, StepMetric.MULTITONE_DISTORTION_MAX -> CurveStyle(palette.color(CurveRole.THD), Dash.DOTTED, 2f)
    StepMetric.H2 -> CurveStyle(palette.harmonic(2))
    StepMetric.H3 -> CurveStyle(palette.harmonic(3))
    StepMetric.H4 -> CurveStyle(palette.harmonic(4))
    StepMetric.H5 -> CurveStyle(palette.harmonic(5))
    StepMetric.RUB_BUZZ -> palette.style(CurveRole.RUB_BUZZ_RMS)
    StepMetric.RUB_BUZZ_PEAK -> palette.style(CurveRole.RUB_BUZZ_PEAK, width = 2f)
    StepMetric.OUTPUT_LEVEL -> palette.style(CurveRole.MEASURED)
}

/** Response, distortion or rub & buzz of every step over frequency. */
@Composable
private fun StepCurvesChart(curves: List<StepCurves>, kind: StepKind, unit: DistortionUnit) {
    if (curves.isEmpty()) return
    var view by rememberSaveable { mutableStateOf(0) }
    val palette = ChartTheme.palette
    val views = buildList {
        add("Response")
        add(if (kind == StepKind.SWEEP) "THD" else "Distortion")
        if (kind == StepKind.SWEEP && curves.any { it.rubBuzzDb.isNotEmpty() }) add("Rub & buzz")
    }
    val shown = view.coerceIn(0, views.size - 1)
    ChoiceChips(null, views.indices.toList(), shown, { views[it] }) { view = it }
    val relative = shown > 0
    val fmin = curves.minOf { it.frequencies.first() }
    val fmax = curves.maxOf { it.frequencies.last() }
    val chart = remember(fmin, fmax, shown) { ChartState(fmin..fmax) }
    val series = curves.map { c ->
        val (f, y) = when (shown) {
            0 -> c.frequencies to c.responseDb
            1 -> c.frequencies to c.distortionDb
            else -> c.rubBuzzFrequencies to c.rubBuzzDb
        }
        PlotSeries(f, y, palette.step(c.number, curves.size), width = if (c.number == curves.size) 2.5f else 1.5f)
    }.filter { it.frequencies.isNotEmpty() }
    val autoY = {
        if (relative) PlotMath.autoRange(series.map { it.values }, minSpan = 40.0, maxSpan = 100.0, step = 10.0) else PlotMath.autoRange(series.map { it.values }, minSpan = 30.0, maxSpan = 60.0, step = 5.0)
    }
    if (relative) {
        Text(
            if (unit == DistortionUnit.PERCENT) "Percent of the response (log scale)." else "dB re response: -20 dB = 10 %, -40 dB = 1 %.",
            style = MaterialTheme.typography.labelMedium,
        )
    }
    FrequencyPlot(
        series = series,
        xRange = chart.xRange,
        yRange = chart.yRange ?: autoY(),
        cursorHz = chart.cursorHz,
        gestures = chart.gestures(autoY),
        modifier = Modifier.fillMaxWidth().height(220.dp),
        yLabel = if (relative && unit == DistortionUnit.PERCENT) { v -> DistortionUnit.axisPercent(v) } else { v -> "%.0f".format(v) },
    )
    // Scale from the first to the last step.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(curves.first().label, style = MaterialTheme.typography.labelMedium)
        val colors = (1..curves.size).map { palette.step(it, curves.size) }
        Box(Modifier.width(80.dp).height(6.dp).background(if (colors.size > 1) Brush.horizontalGradient(colors) else Brush.horizontalGradient(listOf(colors[0], colors[0])), RoundedCornerShape(3.dp)))
        Text(curves.last().label, style = MaterialTheme.typography.labelMedium)
    }
}

/** One row per step; columns for compression, the distortion measured and every metric with a limit. Scrolls sideways when wide. */
@Composable
private fun StepTable(summary: StepSummary, s: SteppedSettings, unit: DistortionUnit, onRow: ((StepPoint) -> Unit)?) {
    val palette = ChartTheme.palette
    val critical = palette.status(Status.CRITICAL)
    val warning = palette.status(Status.WARNING)
    val limited = s.plan.limitsFor(s.kind).map { it.metric }
    val columns = s.kind.metrics.filter { m ->
        m.isCompression || m == s.kind.distortion || m == StepMetric.OUTPUT_LEVEL || m in limited
    }
    val style = MaterialTheme.typography.bodySmall.merge(TabularNumbers)
    val header = MaterialTheme.typography.labelSmall
    val cell = Modifier.width(54.dp)
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Row(Modifier.padding(vertical = 4.dp)) {
            Text(summary.parameter.unit, style = header, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = cell)
            for (m in columns) {
                val u = if (m.isDistortion) unit.unit else m.unit.substringBefore(' ')
                Text("${m.short}\n$u", style = header, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = cell)
            }
        }
        HorizontalDivider(Modifier.width(54.dp * (columns.size + 1)))
        for (p in summary.points) {
            Row(
                Modifier
                    .then(if (onRow != null) Modifier.clickable { onRow(p) } else Modifier)
                    .padding(vertical = 5.dp),
            ) {
                Text(formatX(p.x, summary.parameter).substringBefore(' '), style = style, modifier = cell)
                for (m in columns) {
                    val v = p[m]
                    val limit = s.plan.limit(m)
                    val color = when {
                        m == StepMetric.OUTPUT_LEVEL && p.clipped -> critical
                        limit != null && v.isFinite() && v >= limit.threshold -> if (m in p.inNoise) warning else critical
                        limit != null && v.isFinite() && m != StepMetric.OUTPUT_LEVEL && near(v, limit) -> warning
                        else -> Color.Unspecified
                    }
                    val text = when {
                        m == StepMetric.OUTPUT_LEVEL && p.clipped -> "clip"
                        !v.isFinite() -> "-"
                        m.isDistortion -> unit.number(v)
                        m == StepMetric.OUTPUT_LEVEL -> "%.0f".format(v)
                        else -> "%.1f".format(v)
                    }
                    Text(text, style = style, color = color, modifier = cell)
                }
            }
        }
    }
}

/** Close to its limit: from half the limit on (the point where the steps get finer). */
private fun near(v: Double, limit: StepLimit): Boolean = v >= StepPlan.NEAR_FRACTION * limit.threshold

/**
 * Compression (left axis, dB) and distortion (right axis, dB re fundamental or percent) over the
 * stepped parameter, with the limits dashed in the colour of their metric.
 */
@Composable
private fun MetricChart(summary: StepSummary, s: SteppedSettings, metrics: List<StepMetric>, unit: DistortionUnit, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
    val palette = ChartTheme.palette
    val compressionColor = palette.color(CurveRole.MEASURED)
    val distortionColor = palette.color(CurveRole.THD)
    val styles = metrics.associateWith { metricStyle(it, palette) }
    val points = summary.points
    val plan = s.plan
    Canvas(modifier.padding(start = 28.dp, end = 34.dp, top = 8.dp, bottom = 18.dp)) {
        val compression = metrics.filter { it.isCompression }
        val distortion = metrics.filter { it.isDistortion }
        // Distortion in the unit chosen: dB re fundamental or percent.
        fun dv(percent: Double) = unit.fromPercent(percent)
        val compLimits = compression.mapNotNull { plan.limit(it)?.threshold }
        val distLimits = distortion.mapNotNull { plan.limit(it)?.threshold }.map(::dv)
        val compValues = points.flatMap { p -> compression.map { p[it] } }.filter { it.isFinite() }
        val distValues = points.flatMap { p -> distortion.map { dv(p[it]) } }.filter { it.isFinite() }
        val maxComp = max(max(4.0, (compLimits.maxOrNull() ?: 0.0) + 1), ceil(compValues.maxOrNull() ?: 0.0))
        val minComp = min(0.0, floor(compValues.minOrNull() ?: 0.0))
        val (dLow, dHigh) = when (unit) {
            DistortionUnit.PERCENT -> 0.0 to max(max(10.0, ceil((distLimits.maxOrNull() ?: 0.0) * 1.2 / 5) * 5), ceil((distValues.maxOrNull() ?: 0.0) / 5) * 5)
            DistortionUnit.DB -> {
                val all = distValues + distLimits
                val hi = ceil(((all.maxOrNull() ?: -20.0) + 3) / 10) * 10
                val lo = floor(((all.minOrNull() ?: -60.0) - 3) / 10) * 10
                // 20 to 60 dB: values far below (a quiet step without rattle) sit on the bottom line.
                min(lo, hi - 20).coerceAtLeast(hi - 60) to hi
            }
        }
        val (x0, x1) = when (plan.parameter) {
            StepParameter.LEVEL -> min(plan.startDbfs, points.minOf { it.x }) to max(plan.stopDbfs, points.maxOf { it.x })
            StepParameter.REPEAT -> 0.0 to max(1.0, points.maxOf { it.x })
        }
        fun x(v: Double) = ((v - x0) / (x1 - x0).coerceAtLeast(1e-9) * size.width).toFloat()
        fun yc(v: Double) = (size.height * (1 - (v.coerceIn(minComp, maxComp) - minComp) / (maxComp - minComp))).toFloat()
        fun yd(v: Double) = (size.height * (1 - (v.coerceIn(dLow, dHigh) - dLow) / (dHigh - dLow))).toFloat()
        val ticks = when (plan.parameter) {
            StepParameter.LEVEL -> plan.plannedLevels
            StepParameter.REPEAT -> PlotMath.valueTicks(x0, x1, 5)
        }
        val tickLabels = ticks.map { t -> t to measurer.measure(if (plan.parameter == StepParameter.REPEAT) "%.0f s".format(t) else "%.0f".format(t), label) }
        for ((t, _) in tickLabels) drawLine(grid, Offset(x(t), 0f), Offset(x(t), size.height), strokeWidth = 1f)
        for ((t, text) in thinLabels(tickLabels, ::x, gap = 4.dp.toPx())) {
            drawText(text, topLeft = Offset(x(t) - text.size.width / 2, size.height + 2))
        }
        val dashed = Dash.DASHED.pathEffect(density)
        for (m in compression) plan.limit(m)?.let { l -> drawLine(styles.getValue(m).color.copy(alpha = 0.6f), Offset(0f, yc(l.threshold)), Offset(size.width, yc(l.threshold)), strokeWidth = 2f, pathEffect = dashed) }
        for (m in distortion) plan.limit(m)?.let { l -> drawLine(styles.getValue(m).color.copy(alpha = 0.6f), Offset(0f, yd(dv(l.threshold))), Offset(size.width, yd(dv(l.threshold))), strokeWidth = 2f, pathEffect = dashed) }
        val lc = measurer.measure("%.0f dB".format(maxComp), label.copy(color = compressionColor))
        drawText(lc, topLeft = Offset(-lc.size.width - 4f, 0f))
        if (distortion.isNotEmpty()) {
            val top = measurer.measure("%.0f %s".format(dHigh, unit.unit), label.copy(color = distortionColor))
            drawText(top, topLeft = Offset(size.width + 4f, 0f))
            if (unit == DistortionUnit.DB) {
                val bottom = measurer.measure("%.0f".format(dLow), label.copy(color = distortionColor))
                drawText(bottom, topLeft = Offset(size.width + 4f, size.height - bottom.size.height))
            }
        }
        fun curve(value: (StepPoint) -> Double, y: (Double) -> Float, style: CurveStyle) {
            val path = Path()
            var started = false
            for (p in points) {
                val v = value(p)
                if (!v.isFinite()) continue
                if (started) path.lineTo(x(p.x), y(v)) else path.moveTo(x(p.x), y(v))
                started = true
                drawCircle(style.color, 4f, Offset(x(p.x), y(v)))
            }
            drawPath(path, style.color, style = Stroke(width = style.width * 1.2f, pathEffect = style.dash.pathEffect(density)))
        }
        for (m in distortion.reversed()) curve({ dv(it[m]) }, ::yd, styles.getValue(m))
        for (m in compression.reversed()) curve({ it[m] }, ::yc, styles.getValue(m))
    }
}

/**
 * The axis labels that fit next to each other, left to right; the last one (the stop level) always
 * stays, and a label before it that would touch it is left out.
 */
internal fun <T> thinLabels(labels: List<Pair<Double, T>>, x: (Double) -> Float, width: (T) -> Float, gap: Float): List<Pair<Double, T>> {
    if (labels.size <= 1) return labels
    val kept = ArrayList<Pair<Double, T>>()
    fun right(l: Pair<Double, T>) = x(l.first) + width(l.second) / 2
    fun left(l: Pair<Double, T>) = x(l.first) - width(l.second) / 2
    for (l in labels) if (kept.isEmpty() || left(l) >= right(kept.last()) + gap) kept += l
    val last = labels.last()
    if (kept.last() !== last) {
        while (kept.isNotEmpty() && right(kept.last()) + gap > left(last)) kept.removeAt(kept.size - 1)
        kept += last
    }
    return kept
}

private fun thinLabels(labels: List<Pair<Double, TextLayoutResult>>, x: (Double) -> Float, gap: Float) =
    thinLabels(labels, x, { it.size.width.toFloat() }, gap)

/** The settings of the next series; while one is [running] they can only be read, and [onStop] ends it. */
@Composable
fun SteppedSettingsContent(
    settings: SteppedSettings,
    onChange: (SteppedSettings) -> Unit,
    lastSweep: LastSweep? = null,
    sampleRate: Int = 48_000,
    running: Boolean = false,
    onStop: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (running) {
            Text("A series is running with these settings. Stop it to change them.", style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onStop) { Text("Stop") }
        }
        CompositionLocalProvider(LocalSettingsEnabled provides !running) { SteppedSettingsList(settings, onChange, lastSweep, sampleRate) }
    }
}

@Composable
private fun SteppedSettingsList(settings: SteppedSettings, onChange: (SteppedSettings) -> Unit, lastSweep: LastSweep?, sampleRate: Int) {
    val enabled = LocalSettingsEnabled.current
    fun change(new: SteppedSettings) {
        if (new.validate().isEmpty()) onChange(new)
    }
    val plan = settings.plan
    val unit = ChartTheme.distortion
    fun changePlan(p: StepPlan) = change(settings.copy(plan = p))
    Column {
        if (SteppedViewModel.KINDS.size > 1) {
            SettingsHeading("Measurement")
            ChoiceChips(null, SteppedViewModel.KINDS, settings.kind, { it.label }) { change(settings.copy(kind = it).clamped()) }
        }
        SettingsHeading("Stepping", help = WikiTopic.STEPPED)
        ChoiceChips(null, StepParameter.entries, plan.parameter, { it.label }) { changePlan(plan.copy(parameter = it)) }
        val maxLevel = settings.maxLevelDbfs
        val levelUnit = "dBFS" + rms(settings)
        when (plan.parameter) {
            StepParameter.LEVEL -> {
                LabeledSlider("Start", plan.startDbfs, -50.0..(maxLevel - 6), { "%.0f $levelUnit".format(it) }, { changePlan(plan.copy(startDbfs = it)) }, step = 1.0)
                LabeledSlider("Stop", plan.stopDbfs, (maxLevel - 30)..maxLevel, { "%.0f $levelUnit".format(it) }, { changePlan(plan.copy(stopDbfs = it)) }, step = 1.0)
                LabeledSlider(
                    "Step", plan.stepDb, 1.0..6.0, { "%.0f dB".format(it) }, { changePlan(plan.copy(stepDb = it)) }, step = 1.0,
                    description = "${plan.plannedLevels.size} steps (at most ${StepPlan.MAX_PLANNED_STEPS}).",
                )
                SwitchRow("Finer steps near a limit", "Halves the step once a value passes half its limit, so the last step before the limit is smaller.", plan.fineSteps) {
                    changePlan(plan.copy(fineSteps = it))
                }
            }
            StepParameter.REPEAT -> {
                LabeledSlider("Level", plan.repeatLevelDbfs, -40.0..maxLevel, { "%.0f $levelUnit".format(it) }, { changePlan(plan.copy(repeatLevelDbfs = it)) }, step = 1.0)
                LabeledSlider("Runs", plan.repeats.toDouble(), 2.0..30.0, { "%.0f".format(it) }, { changePlan(plan.copy(repeats = it.toInt())) }, step = 1.0)
                LabeledSlider(
                    "Pause between runs", plan.pauseSec, 0.0..120.0, { "%.0f s".format(it) }, { changePlan(plan.copy(pauseSec = it)) }, step = 5.0,
                    description = "Compression against the first run shows how the system heats up (thermal compression) or a limiter pulls in.",
                )
            }
        }
        SettingsHeading("Stop at", help = WikiTopic.STEPPED)
        val limits = plan.limitsFor(settings.kind)
        for (limit in limits) {
            LimitRow(limit, settings.kind, unit, canRemove = limits.size > 1, onRemove = { changePlan(plan.withoutLimit(limit.metric)) }) { changePlan(plan.withLimit(it)) }
        }
        AddLimit(settings.kind.metrics.filter { m -> limits.none { it.metric == m } }) { changePlan(plan.withLimit(StepLimit.default(it))) }
        Text(
            "The series stops before the next step once any of these is reached. A clipping microphone always stops it. The output level uses the sound level meter's calibration.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (settings.kind) {
            StepKind.SWEEP -> {
                val sweep = settings.sweep
                fun changeSweep(new: StepSweep) = change(settings.copy(sweep = new))
                SettingsHeading("Sweep", help = WikiTopic.SWEEP)
                CopyLastRun(lastSweep, SteppedViewModel.TOOL, enabled, changes = { it.applyTo(sweep) != sweep }) { changeSweep(it.applyTo(sweep)) }
                LabeledSlider("From", sweep.startHz, StepSweep.START_HZ_RANGE, { "%.0f Hz".format(it) }, { changeSweep(sweep.copy(startHz = it)) }, step = 10.0)
                LabeledSlider("To", sweep.endHz, StepSweep.END_HZ_RANGE, { formatHz(it) }, { changeSweep(sweep.copy(endHz = it)) }, step = 1_000.0)
                LabeledSlider("Length", sweep.sweepSec, StepSweep.SWEEP_SEC_RANGE, { "%.0f s".format(it) }, { changeSweep(sweep.copy(sweepSec = it)) }, step = 1.0)
            }
            StepKind.MULTITONE -> {
                MultitoneSignalSettings(settings.multitone, { change(settings.copy(multitone = it).clamped()) }, sampleRate, showLevel = false, heading = "Multitone")
                Text(
                    "The stepping sets the level, up to %.0f dBFS (RMS) so the peaks stay below full scale. These settings are the stepped measurement's own; the multitone tool keeps its.".format(settings.maxLevelDbfs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LimitRow(limit: StepLimit, kind: StepKind, unit: DistortionUnit, canRemove: Boolean, onRemove: () -> Unit, onChange: (StepLimit) -> Unit) {
    val m = limit.metric
    val description = if (m == StepMetric.OUTPUT_LEVEL && kind == StepKind.SWEEP) "Sine level at the microphone, 200 Hz to 2 kHz." else m.description
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp)) {
        Text(m.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (canRemove) {
            IconButton(onClick = onRemove, enabled = LocalSettingsEnabled.current) { Icon(Icons.Filled.Close, contentDescription = "Remove ${m.label} limit") }
        }
    }
    if (m.isDistortion) {
        // Distortion limits move in 1 dB steps, whichever unit is shown.
        val db = percentToDb(limit.threshold).coerceIn(StepLimit.DISTORTION_DB_RANGE)
        LabeledSlider("Limit", db, StepLimit.DISTORTION_DB_RANGE, { unit.formatDb(it) }, { onChange(limit.copy(threshold = dbToPercent(it))) }, step = 1.0, description = description)
    } else {
        val step = if (m.isCompression) 0.5 else 1.0
        LabeledSlider("Limit", limit.threshold, limit.range, { m.format(it, unit) }, { onChange(limit.copy(threshold = it)) }, step = step, description = description)
    }
}

@Composable
private fun AddLimit(available: List<StepMetric>, onAdd: (StepMetric) -> Unit) {
    if (available.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = LocalSettingsEnabled.current, modifier = Modifier.padding(vertical = 4.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text("Add limit", modifier = Modifier.padding(start = 6.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (m in available) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(m.label)
                            Text(m.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = {
                        open = false
                        onAdd(m)
                    },
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = LocalSettingsEnabled.current)
    }
}
