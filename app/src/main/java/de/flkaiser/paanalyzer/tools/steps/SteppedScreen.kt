package de.flkaiser.paanalyzer.tools.steps

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.flkaiser.paanalyzer.audio.AudioSetup
import de.flkaiser.paanalyzer.dsp.StepKind
import de.flkaiser.paanalyzer.dsp.StepLimit
import de.flkaiser.paanalyzer.dsp.StepMetric
import de.flkaiser.paanalyzer.dsp.StepParameter
import de.flkaiser.paanalyzer.dsp.StepPlan
import de.flkaiser.paanalyzer.dsp.StepPoint
import de.flkaiser.paanalyzer.dsp.StepSummary
import de.flkaiser.paanalyzer.dsp.StepSweep
import de.flkaiser.paanalyzer.dsp.formatX
import de.flkaiser.paanalyzer.settings.LastSweep
import de.flkaiser.paanalyzer.tools.ChoiceChips
import de.flkaiser.paanalyzer.tools.LabeledSlider
import de.flkaiser.paanalyzer.tools.OutputLine
import de.flkaiser.paanalyzer.tools.ReadoutCard
import de.flkaiser.paanalyzer.tools.SettingsHeading
import de.flkaiser.paanalyzer.tools.TabularNumbers
import de.flkaiser.paanalyzer.tools.align.Legend
import de.flkaiser.paanalyzer.tools.formatHz
import de.flkaiser.paanalyzer.ui.ChartPalette
import de.flkaiser.paanalyzer.ui.ChartState
import de.flkaiser.paanalyzer.ui.ChartTheme
import de.flkaiser.paanalyzer.ui.ColorScales
import de.flkaiser.paanalyzer.ui.CopyLastRun
import de.flkaiser.paanalyzer.ui.CurveRole
import de.flkaiser.paanalyzer.ui.Dash
import de.flkaiser.paanalyzer.ui.FrequencyPlot
import de.flkaiser.paanalyzer.ui.PlotMath
import de.flkaiser.paanalyzer.ui.PlotSeries
import de.flkaiser.paanalyzer.ui.Status
import de.flkaiser.paanalyzer.ui.pathEffect
import de.flkaiser.paanalyzer.wiki.WikiTopic
import kotlin.math.ceil
import kotlin.math.max

@Composable
fun SteppedScreen(state: SteppedUiState, actions: SteppedActions, audio: AudioSetup? = null, modifier: Modifier = Modifier) {
    val s = state.settings
    val palette = ChartTheme.palette
    // Some phones throttle audio with the screen off; a series can take minutes.
    val view = LocalView.current
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            intro(s) + " Start with the amplifier turned down and ear protection on; Stop ends the series at once.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        audio?.let { OutputLine(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.running) OutlinedButton(onClick = actions::stop) { Text("Stop") } else Button(onClick = actions::start) { Text("Start") }
            if (state.running) {
                val done = state.summary?.points?.size ?: 0
                val planned = max(s.plan.plannedLevels.size, done + 1)
                Column(Modifier.weight(1f)) {
                    val text = when {
                        state.pauseLeftSec != null -> "Pause before run ${done + 1}: ${state.pauseLeftSec} s"
                        state.currentLevel != null -> "Step ${done + 1}: %.1f dBFS".format(state.currentLevel).replace(".0 ", " ")
                        else -> "Starting…"
                    }
                    Text(text, style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(progress = { ((done + state.stepProgress) / planned).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        state.summary?.let { summary ->
            Readouts(summary, state, s)
            stopText(state)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = if (summary.stop != null) palette.status(Status.WARNING) else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for ((metric, x) in summary.reached) {
                val limit = s.plan.limit(metric) ?: continue
                Text(
                    "${metric.label} ${metric.format(limit.threshold)} reached at ${formatX(x, summary.parameter)}" + if (summary.parameter == StepParameter.LEVEL) " (interpolated)" else "",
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
                MetricChart(summary, s, Modifier.fillMaxWidth().height(200.dp))
                Legend(
                    listOf("Compression (dB)" to palette.style(CurveRole.MEASURED), "${s.kind.distortion.label} (%)" to palette.style(CurveRole.THD)),
                )
                StepCurvesChart(state.curves, s.kind)
                StepTable(summary, s)
            }
        }
    }
}

private fun intro(s: SteppedSettings): String {
    val p = s.plan
    val what = when (s.kind) {
        StepKind.SWEEP -> "sweeps (%s to %s)".format(formatHz(s.sweep.startHz), formatHz(s.sweep.endHz))
        StepKind.MULTITONE -> "multitones (%s to %s, crest factor %.0f dB)".format(formatHz(s.multitone.startHz), formatHz(s.multitone.endHz), s.multitone.crestFactorDb)
    }
    val limits = p.activeLimits(s.kind).joinToString(" or ") { "${it.metric.label} ${it.metric.format(it.threshold)}" }
    fun n(v: Double) = "%.0f".format(v)
    return when (p.parameter) {
        StepParameter.LEVEL -> "Plays $what from ${n(p.startDbfs)} to ${n(p.stopDbfs)} dBFS${rms(s)} in ${n(p.stepDb)} dB steps and stops before the next step once $limits is reached."
        StepParameter.REPEAT -> "Plays $what at ${n(p.repeatLevelDbfs)} dBFS${rms(s)} ${p.repeats} times, ${n(p.pauseSec)} s apart, and stops once $limits is reached."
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
                summary.lastClean?.let { "%.1f".format(it.levelDbfs).removeSuffix(".0") } ?: "-",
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
        val limitedBy = when {
            stop == null -> if (state.running) "-" else "Nothing"
            stopMetric == null -> "Mic clip"
            else -> shortLabel(stopMetric)
        }
        ReadoutCard("Stopped by", limitedBy, Modifier.weight(1f), accent = if (stop != null) palette.status(Status.WARNING) else null)
        val out = summary.lastClean?.get(StepMetric.OUTPUT_LEVEL) ?: Double.NaN
        if (s.kind.metrics.contains(StepMetric.OUTPUT_LEVEL) && out.isFinite()) {
            ReadoutCard(if (state.splCalibrated) "Output" else "Output ~", "%.0f".format(out), Modifier.weight(1f), unit = "dB")
        }
    }
}

private fun shortLabel(metric: StepMetric): String = when (metric) {
    StepMetric.COMPRESSION -> "Compr."
    StepMetric.THD -> "THD"
    StepMetric.THD_MAX -> "THD max"
    StepMetric.MULTITONE_DISTORTION -> "Distortion"
    StepMetric.OUTPUT_LEVEL -> "Level"
}

/** Colour of step [number] of [count]: a sequential scale, quiet steps dark, loud steps bright. */
private fun stepColor(palette: ChartPalette, number: Int, count: Int): Color {
    val t = if (count <= 1) 1.0 else (number - 1).toDouble() / (count - 1)
    // Keep the ends that vanish on the background: yellow on white, violet on black.
    return ColorScales.TIME.at(if (palette.dark) 0.3 + 0.7 * t else 0.75 * t)
}

/** Response or distortion of every step over frequency. */
@Composable
private fun StepCurvesChart(curves: List<StepCurves>, kind: StepKind) {
    if (curves.isEmpty()) return
    var showDistortion by rememberSaveable { mutableStateOf(false) }
    val palette = ChartTheme.palette
    ChoiceChips(null, listOf(false, true), showDistortion, { if (it) "${kind.distortion.label} re response" else "Response" }) { showDistortion = it }
    val fmin = curves.minOf { it.frequencies.first() }
    val fmax = curves.maxOf { it.frequencies.last() }
    val chart = remember(fmin, fmax, showDistortion) { ChartState(fmin..fmax) }
    val series = curves.map { c ->
        PlotSeries(c.frequencies, if (showDistortion) c.distortionDb else c.responseDb, stepColor(palette, c.number, curves.size), width = if (c.number == curves.size) 2.5f else 1.5f)
    }
    val autoY = {
        if (showDistortion) -80.0..0.0 else PlotMath.autoRange(series.map { it.values }, minSpan = 30.0, maxSpan = 60.0, step = 5.0)
    }
    FrequencyPlot(
        series = series,
        xRange = chart.xRange,
        yRange = chart.yRange ?: autoY(),
        cursorHz = chart.cursorHz,
        gestures = chart.gestures(autoY),
        modifier = Modifier.fillMaxWidth().height(220.dp),
    )
    // Scale from the first to the last step.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(curves.first().label, style = MaterialTheme.typography.labelMedium)
        val colors = (1..curves.size).map { stepColor(palette, it, curves.size) }
        Box(Modifier.width(80.dp).height(6.dp).background(if (colors.size > 1) Brush.horizontalGradient(colors) else Brush.horizontalGradient(listOf(colors[0], colors[0])), RoundedCornerShape(3.dp)))
        Text(curves.last().label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun StepTable(summary: StepSummary, s: SteppedSettings) {
    val palette = ChartTheme.palette
    val critical = palette.status(Status.CRITICAL)
    val warning = palette.status(Status.WARNING)
    val distortion = buildList {
        add(s.kind.distortion)
        if (s.kind == StepKind.SWEEP && s.plan.limit(StepMetric.THD_MAX) != null) add(StepMetric.THD_MAX)
    }
    val columns: List<Pair<String, (StepPoint) -> Double>> = buildList {
        add("Compr." to { p: StepPoint -> p[StepMetric.COMPRESSION] })
        add("Low" to { p: StepPoint -> p.lowCompressionDb })
        add("Mid" to { p: StepPoint -> p.midCompressionDb })
        add("High" to { p: StepPoint -> p.highCompressionDb })
        for (m in distortion) add((if (m == StepMetric.THD_MAX) "worst %" else "${shortLabel(m)} %") to { p: StepPoint -> p[m] })
        add("Out" to { p: StepPoint -> p[StepMetric.OUTPUT_LEVEL] })
    }
    val metricOf = mapOf("Compr." to StepMetric.COMPRESSION, "Out" to StepMetric.OUTPUT_LEVEL) +
        distortion.associateBy { if (it == StepMetric.THD_MAX) "worst %" else "${shortLabel(it)} %" }
    val style = MaterialTheme.typography.bodySmall.merge(TabularNumbers)
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(summary.parameter.unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            for ((h, _) in columns) Text(h, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        }
        HorizontalDivider()
        for (p in summary.points) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text("%.1f".format(p.x).removeSuffix(".0").let { if (summary.parameter == StepParameter.REPEAT) "%.0f".format(p.x) else it }, style = style, modifier = Modifier.weight(1f))
                for ((h, value) in columns) {
                    val v = value(p)
                    val metric = metricOf[h]
                    val limit = metric?.let { s.plan.limit(it) }
                    val color = when {
                        metric == StepMetric.OUTPUT_LEVEL && p.clipped -> critical
                        limit != null && v.isFinite() && v >= limit.threshold -> if (metric in p.inNoise) warning else critical
                        limit != null && v.isFinite() && v >= StepPlan.NEAR_FRACTION * limit.threshold && metric != StepMetric.OUTPUT_LEVEL -> warning
                        else -> Color.Unspecified
                    }
                    val text = when {
                        metric == StepMetric.OUTPUT_LEVEL && p.clipped -> "clip"
                        !v.isFinite() -> "-"
                        metric == StepMetric.OUTPUT_LEVEL -> "%.0f".format(v)
                        else -> "%.1f".format(v)
                    }
                    Text(text, style = style, color = color, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** Compression (left axis, dB) and distortion (right axis, %) over the stepped parameter, with the limits dashed. */
@Composable
private fun MetricChart(summary: StepSummary, s: SteppedSettings, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
    // Compression is derived from the measured response (blue), distortion is red, as everywhere.
    val palette = ChartTheme.palette
    val compressionColor = palette.color(CurveRole.MEASURED)
    val distortionColor = palette.color(CurveRole.THD)
    val distortion = s.kind.distortion
    val points = summary.points
    val plan = s.plan
    Canvas(modifier.padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 18.dp)) {
        val compressionLimit = plan.limit(StepMetric.COMPRESSION)?.threshold
        val distortionLimit = plan.limit(distortion)?.threshold
        val maxComp = max(max(4.0, (compressionLimit ?: 0.0) + 1), ceil(points.maxOf { p -> p[StepMetric.COMPRESSION].takeIf { it.isFinite() } ?: 0.0 }))
        val maxDist = max(max(10.0, ceil((distortionLimit ?: 0.0) * 1.2 / 5) * 5), ceil(points.maxOf { p -> p[distortion].takeIf { it.isFinite() } ?: 0.0 } / 5) * 5)
        val (x0, x1) = when (plan.parameter) {
            StepParameter.LEVEL -> plan.startDbfs to max(plan.stopDbfs, points.maxOf { it.x })
            StepParameter.REPEAT -> 0.0 to max(1.0, points.maxOf { it.x })
        }
        fun x(v: Double) = ((v - x0) / (x1 - x0).coerceAtLeast(1e-9) * size.width).toFloat()
        fun yc(v: Double) = (size.height * (1 - v.coerceIn(0.0, maxComp) / maxComp)).toFloat()
        fun yd(v: Double) = (size.height * (1 - v.coerceIn(0.0, maxDist) / maxDist)).toFloat()
        val ticks = when (plan.parameter) {
            StepParameter.LEVEL -> plan.plannedLevels
            StepParameter.REPEAT -> PlotMath.valueTicks(x0, x1, 5)
        }
        for (t in ticks) {
            drawLine(grid, Offset(x(t), 0f), Offset(x(t), size.height), strokeWidth = 1f)
            val text = measurer.measure(if (plan.parameter == StepParameter.REPEAT) "%.0f s".format(t) else "%.0f".format(t), label)
            drawText(text, topLeft = Offset(x(t) - text.size.width / 2, size.height + 2))
        }
        val dashed = Dash.DASHED.pathEffect(density)
        compressionLimit?.let { drawLine(compressionColor.copy(alpha = 0.6f), Offset(0f, yc(it)), Offset(size.width, yc(it)), strokeWidth = 2f, pathEffect = dashed) }
        distortionLimit?.let { drawLine(distortionColor.copy(alpha = 0.6f), Offset(0f, yd(it)), Offset(size.width, yd(it)), strokeWidth = 2f, pathEffect = dashed) }
        val lc = measurer.measure("%.0f dB".format(maxComp), label.copy(color = compressionColor))
        drawText(lc, topLeft = Offset(-lc.size.width - 4f, 0f))
        val ld = measurer.measure("%.0f %%".format(maxDist), label.copy(color = distortionColor))
        drawText(ld, topLeft = Offset(size.width + 4f, 0f))
        fun curve(value: (StepPoint) -> Double, y: (Double) -> Float, color: Color) {
            val path = Path()
            var started = false
            for (p in points) {
                val v = value(p)
                if (!v.isFinite()) continue
                if (started) path.lineTo(x(p.x), y(v)) else path.moveTo(x(p.x), y(v))
                started = true
                drawCircle(color, 4f, Offset(x(p.x), y(v)))
            }
            drawPath(path, color, style = Stroke(width = 3f))
        }
        curve({ it[StepMetric.COMPRESSION] }, ::yc, compressionColor)
        curve({ it[distortion] }, ::yd, distortionColor)
    }
}

@Composable
fun SteppedSettingsContent(settings: SteppedSettings, onChange: (SteppedSettings) -> Unit, lastSweep: LastSweep? = null, modifier: Modifier = Modifier) {
    fun change(new: SteppedSettings) {
        if (new.validate().isEmpty()) onChange(new)
    }
    val plan = settings.plan
    fun changePlan(p: StepPlan) = change(settings.copy(plan = p))
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (SteppedViewModel.KINDS.size > 1) {
            SettingsHeading("Measurement")
            ChoiceChips(null, SteppedViewModel.KINDS, settings.kind, { it.label }) { change(settings.copy(kind = it).clamped()) }
        }
        SettingsHeading("Stepping", help = WikiTopic.STEPPED)
        ChoiceChips(null, StepParameter.entries, plan.parameter, { it.label }) { changePlan(plan.copy(parameter = it)) }
        val maxLevel = settings.maxLevelDbfs
        val unit = "dBFS" + rms(settings)
        when (plan.parameter) {
            StepParameter.LEVEL -> {
                LabeledSlider("Start", plan.startDbfs, -50.0..(maxLevel - 6), { "%.0f $unit".format(it) }, { changePlan(plan.copy(startDbfs = it)) }, step = 1.0)
                LabeledSlider("Stop", plan.stopDbfs, (maxLevel - 30)..maxLevel, { "%.0f $unit".format(it) }, { changePlan(plan.copy(stopDbfs = it)) }, step = 1.0)
                LabeledSlider(
                    "Step", plan.stepDb, 1.0..6.0, { "%.0f dB".format(it) }, { changePlan(plan.copy(stepDb = it)) }, step = 1.0,
                    description = "${plan.plannedLevels.size} steps (at most ${StepPlan.MAX_PLANNED_STEPS}).",
                )
                SwitchRow("Finer steps near a limit", "Halves the step once a value passes half its limit, so the last step before the limit is smaller.", plan.fineSteps) {
                    changePlan(plan.copy(fineSteps = it))
                }
            }
            StepParameter.REPEAT -> {
                LabeledSlider("Level", plan.repeatLevelDbfs, -40.0..maxLevel, { "%.0f $unit".format(it) }, { changePlan(plan.copy(repeatLevelDbfs = it)) }, step = 1.0)
                LabeledSlider("Runs", plan.repeats.toDouble(), 2.0..30.0, { "%.0f".format(it) }, { changePlan(plan.copy(repeats = it.toInt())) }, step = 1.0)
                LabeledSlider(
                    "Pause between runs", plan.pauseSec, 0.0..120.0, { "%.0f s".format(it) }, { changePlan(plan.copy(pauseSec = it)) }, step = 5.0,
                    description = "Compression against the first run shows how the system heats up (thermal compression) or a limiter pulls in.",
                )
            }
        }
        SettingsHeading("Stop at", help = WikiTopic.STEPPED)
        for (limit in plan.limitsFor(settings.kind)) LimitRow(limit, settings.kind) { changePlan(plan.withLimit(it)) }
        Text(
            "A clipping microphone always stops the series. The output level uses the sound level meter's calibration.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (settings.kind == StepKind.SWEEP) {
            val sweep = settings.sweep
            fun changeSweep(new: StepSweep) = change(settings.copy(sweep = new))
            SettingsHeading("Sweep", help = WikiTopic.SWEEP)
            CopyLastRun(lastSweep, SteppedViewModel.TOOL, changes = { it.applyTo(sweep) != sweep }) { changeSweep(it.applyTo(sweep)) }
            LabeledSlider("From", sweep.startHz, StepSweep.START_HZ_RANGE, { "%.0f Hz".format(it) }, { changeSweep(sweep.copy(startHz = it)) }, step = 10.0)
            LabeledSlider("To", sweep.endHz, StepSweep.END_HZ_RANGE, { formatHz(it) }, { changeSweep(sweep.copy(endHz = it)) }, step = 1_000.0)
            LabeledSlider("Length", sweep.sweepSec, StepSweep.SWEEP_SEC_RANGE, { "%.0f s".format(it) }, { changeSweep(sweep.copy(sweepSec = it)) }, step = 1.0)
        }
        if (settings.kind == StepKind.MULTITONE) {
            val m = settings.multitone
            SettingsHeading("Multitone", help = WikiTopic.MULTITONE)
            Text(
                "%s to %s, %d tones per octave, crest factor %.0f dB, period %.1f s, %d averages. Set in the multitone tool; the stepping only changes the level, up to %.0f dBFS (RMS) so the peaks stay below full scale."
                    .format(formatHz(m.startHz), formatHz(m.endHz), m.tonesPerOctave, m.crestFactorDb, m.periodSec, m.averages, settings.maxLevelDbfs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LimitRow(limit: StepLimit, kind: StepKind, onChange: (StepLimit) -> Unit) {
    val m = limit.metric
    val (step, description) = when (m) {
        StepMetric.COMPRESSION -> 0.5 to "Level lost against the first step (median over frequency)."
        StepMetric.THD -> 1.0 to "THD averaged over the swept range."
        StepMetric.THD_MAX -> 1.0 to "Highest THD at any frequency."
        StepMetric.MULTITONE_DISTORTION -> 1.0 to "All distortion between the tones, relative to the tones."
        StepMetric.OUTPUT_LEVEL -> 1.0 to if (kind == StepKind.SWEEP) "Sine level at the microphone, 200 Hz to 2 kHz." else "Level of the multitone at the microphone."
    }
    SwitchRow(m.label, if (limit.enabled) null else description, limit.enabled) { onChange(limit.copy(enabled = it)) }
    if (limit.enabled) {
        LabeledSlider("Limit", limit.threshold, limit.range, { m.format(it) }, { onChange(limit.copy(threshold = it)) }, step = step, description = description)
    }
}

@Composable
private fun SwitchRow(label: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
