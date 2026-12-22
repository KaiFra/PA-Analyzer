@file:OptIn(ExperimentalLayoutApi::class)

package de.flkaiser.audioanalyzer.ui

import de.flkaiser.audioanalyzer.dsp.DistortionUnit
import de.flkaiser.audioanalyzer.dsp.dbToPercent
import de.flkaiser.audioanalyzer.dsp.percentToDb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.flkaiser.audioanalyzer.dsp.Quantity
import de.flkaiser.audioanalyzer.dsp.RecordText
import de.flkaiser.audioanalyzer.dsp.ResultAxis
import de.flkaiser.audioanalyzer.tools.TabularNumbers
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/** A stored curve as drawn in a record or comparison chart. */
class ChartCurve(val id: String, val label: String, val x: DoubleArray, val y: DoubleArray, val style: CurveStyle)

/** Axis ranges and readouts for stored curves of any [Quantity]. */
object RecordChartMath {
    /** The value range shown for [quantity], fitted to [values]. */
    fun yRange(quantity: Quantity, values: List<DoubleArray>): ClosedFloatingPointRange<Double> {
        val finite = values.flatMap { it.asList() }.filter { it.isFinite() }
        return when (quantity) {
            Quantity.LEVEL, Quantity.SOUND_LEVEL, Quantity.OUTPUT_LEVEL, Quantity.OUTPUT_OVER_TIME -> PlotMath.autoRange(values)
            Quantity.DISTORTION, Quantity.RUB_BUZZ -> PlotMath.autoRange(values, minSpan = 30.0)
            Quantity.PHASE -> -180.0..180.0
            Quantity.COHERENCE, Quantity.DEFINITION -> 0.0..100.0
            Quantity.REVERBERATION -> 0.0..nice(0.0, finite.maxOrNull() ?: 1.0).endInclusive
            else -> if (finite.isEmpty()) 0.0..1.0 else nice(finite.min(), finite.max())
        }
    }

    /** A range around [min]..[max] with a little room, on round tick values. */
    fun nice(min: Double, max: Double): ClosedFloatingPointRange<Double> {
        if (!(max > min)) return (min - 1)..(max + 1)
        val pad = (max - min) * 0.08
        val ticks = PlotMath.valueTicks(min - pad, max + pad, 5)
        val step = if (ticks.size > 1) ticks[1] - ticks[0] else max - min
        return floor((min - pad) / step) * step..ceil((max + pad) / step) * step
    }

    /** The x range of [curves]; frequencies within the audio band. */
    fun xRange(axis: ResultAxis, curves: List<ChartCurve>): ClosedFloatingPointRange<Double> {
        val xs = curves.flatMap { c -> c.x.indices.filter { c.y[it].isFinite() }.map { c.x[it] } }
        if (axis.logarithmic) {
            val lo = (xs.minOrNull() ?: 20.0).coerceIn(10.0, 20_000.0)
            val hi = (xs.maxOrNull() ?: 20_000.0).coerceIn(lo * 1.5, 30_000.0)
            return lo..hi
        }
        val lo = xs.minOrNull() ?: 0.0
        val hi = xs.maxOrNull() ?: 1.0
        return if (hi > lo) lo..hi else (lo - 1)..(hi + 1)
    }

    /** Value of [curve] at [x]: interpolated (over log frequency on a frequency axis), NaN outside. */
    fun valueAt(curve: ChartCurve, x: Double, axis: ResultAxis): Double {
        if (axis.logarithmic) return Curves.interpolateLog(curve.x, curve.y, x)
        val xs = curve.x
        if (xs.isEmpty() || x < xs.first() || x > xs.last()) return Double.NaN
        val i = xs.indexOfFirst { it >= x }
        if (i <= 0) return curve.y[0]
        val t = (x - xs[i - 1]) / (xs[i] - xs[i - 1])
        return curve.y[i - 1] * (1 - t) + curve.y[i] * t
    }

    /** "1.25 kHz", "-12 dBFS", "4:30 min". */
    fun formatX(axis: ResultAxis, x: Double): String = when (axis) {
        ResultAxis.FREQUENCY -> RecordText.hz(x)
        ResultAxis.DRIVE_LEVEL -> "${RecordText.num(x)} dBFS"
        ResultAxis.TIME -> formatTime(x)
    }

    fun formatTime(seconds: Double): String {
        if (!seconds.isFinite()) return "-"
        val s = seconds.toLong()
        return if (s >= 3600) "%d:%02d:%02d h".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d min".format(s / 60, s % 60)
    }

    fun formatY(quantity: Quantity, y: Double, locale: Locale = Locale.getDefault(), distortion: DistortionUnit = DistortionUnit.DB): String = when {
        !y.isFinite() -> "-"
        quantity.unit == "s" -> String.format(locale, "%.2f s", y)
        // Distortion in the unit chosen in the settings, whether stored in percent or in dB re fundamental.
        quantity.isDistortionRatio -> distortion.format(y, locale)
        quantity == Quantity.DISTORTION || quantity == Quantity.RUB_BUZZ -> distortion.formatDb(y, locale)
        quantity.unit == "%" -> String.format(locale, "%.0f %%", y)
        quantity.unit == "°" -> String.format(locale, "%.0f°", y)
        else -> String.format(locale, "%.1f %s", y, quantity.unit)
    }
}

/**
 * Chart of stored curves of one [quantity], with a chip per curve that switches it on and off and
 * shows its value at the cursor. Frequency charts zoom like the results page; others show the cursor only.
 */
@Composable
fun RecordChart(
    quantity: Quantity,
    curves: List<ChartCurve>,
    visible: Set<String>,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
    plotModifier: Modifier = Modifier,
    offsets: Map<String, Double> = emptyMap(),
) {
    val axis = quantity.axis
    val distortion = ChartTheme.distortion
    // Distortion ratios (percent per step) are drawn in dB re fundamental when dB is chosen.
    val inDb = quantity.isDistortionRatio && distortion == DistortionUnit.DB
    val shown = curves.filter { it.id in visible }.map { c ->
        val o = offsets[c.id] ?: 0.0
        when {
            inDb -> ChartCurve(c.id, c.label, c.x, DoubleArray(c.y.size) { percentToDb(c.y[it]) }, c.style)
            o == 0.0 -> c
            else -> ChartCurve(c.id, c.label, c.x, DoubleArray(c.y.size) { c.y[it] + o }, c.style)
        }
    }
    val fullX = RecordChartMath.xRange(axis, curves)
    val yRange = if (inDb) PlotMath.autoRange(shown.map { it.y }, minSpan = 30.0) else RecordChartMath.yRange(quantity, shown.map { it.y })
    // dB re fundamental axes keep their scale in percent mode, labelled in percent.
    val percentAxis = distortion == DistortionUnit.PERCENT && (quantity == Quantity.DISTORTION || quantity == Quantity.RUB_BUZZ)
    val unitLabel = when {
        inDb -> "dB re fund."
        percentAxis -> "% (log)"
        else -> quantity.unit.ifEmpty { "value" }
    }
    var linearCursor by remember(quantity.id) { mutableStateOf<Double?>(null) }
    val chart = remember(quantity.id, fullX) { ChartState(fullX) }
    val cursor = if (axis.logarithmic) chart.cursorHz else linearCursor
    Column(modifier) {
        if (axis.logarithmic) {
            FrequencyPlot(
                series = shown.reversed().map { PlotSeries(it.x, it.y, it.style) },
                xRange = chart.xRange,
                yRange = chart.yRange ?: yRange,
                cursorHz = chart.cursorHz,
                gestures = chart.gestures { yRange },
                modifier = plotModifier,
                yLabel = if (percentAxis) { v -> DistortionUnit.axisPercent(v) } else { v -> "%.0f".format(v) },
            )
        } else {
            LinePlot(shown.reversed(), fullX, yRange, cursor, { linearCursor = it }, plotModifier, axis)
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                cursor?.let { RecordChartMath.formatX(axis, it) } ?: "Touch the chart for values",
                style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text("${quantity.label}, $unitLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in curves) {
                val on = c.id in visible
                val value = cursor?.takeIf { on }?.let { x ->
                    val drawn = shown.firstOrNull { it.id == c.id } ?: c
                    val v = RecordChartMath.valueAt(drawn, x, axis)
                    // Drawn in dB: the value back in percent for the formatter.
                    RecordChartMath.formatY(quantity, if (inDb) dbToPercent(v) else v, distortion = distortion)
                }
                FilterChip(
                    selected = on,
                    onClick = { onToggle(c.id) },
                    leadingIcon = { CurveSwatch(c.style) },
                    label = { Text(if (value == null) c.label else "${c.label}  $value", maxLines = 1, style = MaterialTheme.typography.labelMedium.merge(TabularNumbers)) },
                )
            }
        }
    }
}

/** Line chart with a linear x axis (drive level, time); touch sets the cursor. */
@Composable
fun LinePlot(
    curves: List<ChartCurve>,
    xRange: ClosedFloatingPointRange<Double>,
    yRange: ClosedFloatingPointRange<Double>,
    cursor: Double?,
    onCursor: (Double) -> Unit,
    modifier: Modifier = Modifier,
    axis: ResultAxis = ResultAxis.DRIVE_LEVEL,
) {
    val textMeasurer = rememberTextMeasurer()
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.outline
    val cursorColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
    val left = PLOT_LEFT_MARGIN
    val bottomMargin = 18.dp
    Canvas(
        modifier
            .clipToBounds()
            .pointerInput(xRange) {
                val l = left.toPx()
                fun xAt(px: Float) = xRange.start + ((px - l) / (size.width - l).coerceAtLeast(1f)).coerceIn(0f, 1f) * (xRange.endInclusive - xRange.start)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    onCursor(xAt(down.position.x))
                    while (true) {
                        val event = awaitPointerEvent()
                        val c = event.changes.firstOrNull { it.pressed } ?: break
                        onCursor(xAt(c.position.x))
                        c.consume()
                    }
                }
            },
    ) {
        val l = left.toPx()
        val h = size.height - bottomMargin.toPx()
        val w = size.width - l
        if (w <= 0f || h <= 0f) return@Canvas
        fun px(x: Double) = l + ((x - xRange.start) / (xRange.endInclusive - xRange.start)).toFloat() * w
        for (v in PlotMath.valueTicks(yRange.start, yRange.endInclusive, target = (h / 40.dp.toPx()).toInt().coerceIn(3, 10))) {
            val y = PlotMath.valueToY(v, yRange.start, yRange.endInclusive, h)
            drawLine(gridColor, Offset(l, y), Offset(size.width, y), strokeWidth = 1f)
            val label = textMeasurer.measure(if (yRange.endInclusive - yRange.start < 5) "%.1f".format(v) else "%.0f".format(v), labelStyle)
            drawText(label, topLeft = Offset(l - label.size.width - 4.dp.toPx(), (y - label.size.height / 2f).coerceIn(0f, (h - label.size.height).coerceAtLeast(0f))))
        }
        for (x in PlotMath.valueTicks(xRange.start, xRange.endInclusive, target = (w / 70.dp.toPx()).toInt().coerceIn(2, 8))) {
            val p = px(x)
            drawLine(gridColor, Offset(p, 0f), Offset(p, h), strokeWidth = 1f)
            val text = if (axis == ResultAxis.TIME) RecordChartMath.formatTime(x).substringBefore(' ') else "%.0f".format(x)
            val label = textMeasurer.measure(text, labelStyle)
            drawText(label, topLeft = Offset((p - label.size.width / 2f).coerceIn(l, (size.width - label.size.width).coerceAtLeast(l)), h + 2.dp.toPx()))
        }
        drawLine(axisColor, Offset(l, 0f), Offset(l, h), strokeWidth = 1.5f)
        drawLine(axisColor, Offset(l, h), Offset(size.width, h), strokeWidth = 1.5f)
        clipRect(left = l, top = 0f, right = size.width, bottom = h) {
            for (c in curves) {
                val path = Path()
                var penDown = false
                for (i in c.x.indices) {
                    val v = c.y[i]
                    if (!v.isFinite()) {
                        penDown = false
                        continue
                    }
                    val x = px(c.x[i])
                    val y = PlotMath.valueToY(v, yRange.start, yRange.endInclusive, h)
                    if (penDown) path.lineTo(x, y) else path.moveTo(x, y)
                    penDown = true
                }
                drawPath(path, c.style.color, style = Stroke(width = c.style.width.dp.toPx(), pathEffect = c.style.dash.pathEffect(density)))
                // Single points (one level step) as dots.
                if (c.x.size <= 32) {
                    for (i in c.x.indices) {
                        if (c.y[i].isFinite()) drawCircle(c.style.color, radius = 2.5.dp.toPx(), center = Offset(px(c.x[i]), PlotMath.valueToY(c.y[i], yRange.start, yRange.endInclusive, h)))
                    }
                }
            }
        }
        cursor?.takeIf { it in xRange }?.let {
            val x = px(it)
            drawLine(cursorColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.5f)
        }
    }
}
