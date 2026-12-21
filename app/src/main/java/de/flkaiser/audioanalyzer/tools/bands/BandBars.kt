package de.flkaiser.audioanalyzer.tools.bands

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.flkaiser.audioanalyzer.dsp.BandLevels
import de.flkaiser.audioanalyzer.dsp.FrequencyWeighting
import de.flkaiser.audioanalyzer.ui.ChartTheme
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.PlotMath

/** How the live analyzer shows its spectrum. */
enum class SpectrumView(val label: String, val fraction: Int) {
    LINE("FFT", 0),
    THIRDS("1/3 octave", 3),
    OCTAVES("Octave", 1),
}

/**
 * Real-time analyzer bars (RTA): one bar per octave or 1/3-octave band, with an optional
 * peak-hold tick and the band labels below. Pink noise shows as level bars.
 */
@Composable
fun BandBars(
    levels: BandLevels,
    yRange: ClosedFloatingPointRange<Double>,
    modifier: Modifier = Modifier,
    hold: DoubleArray? = null,
    weighting: FrequencyWeighting = FrequencyWeighting.Z,
) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labelStyle = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp)
    val shown = if (weighting == FrequencyWeighting.Z) levels else levels.weighted(weighting)
    // Band levels are the measured signal (blue), the hold ticks the peak hold (orange), as in the FFT view.
    val palette = ChartTheme.palette
    val bar = palette.color(CurveRole.MEASURED)
    val holdColor = palette.color(CurveRole.PEAK_HOLD)
    Canvas(modifier) {
        val left = 32.dp.toPx()
        val bottom = 16.dp.toPx()
        val w = size.width - left
        val h = size.height - bottom
        if (w <= 0 || h <= 0 || shown.bands.isEmpty()) return@Canvas
        for (v in PlotMath.valueTicks(yRange.start, yRange.endInclusive, target = (h / 40.dp.toPx()).toInt().coerceIn(3, 10))) {
            val y = PlotMath.valueToY(v, yRange.start, yRange.endInclusive, h)
            drawLine(grid, Offset(left, y), Offset(size.width, y), strokeWidth = 1f)
            val t = measurer.measure("%.0f".format(v), labelStyle)
            drawText(t, topLeft = Offset(left - t.size.width - 4.dp.toPx(), (y - t.size.height / 2f).coerceIn(0f, (h - t.size.height).coerceAtLeast(0f))))
        }
        val n = shown.bands.size
        val slot = w / n
        val gap = (slot * 0.18f).coerceAtMost(4.dp.toPx())
        val brush = Brush.verticalGradient(listOf(bar, bar.copy(alpha = 0.45f)), startY = 0f, endY = h)
        // Label every band when there is room, otherwise every third (the octaves).
        val labelEvery = if (slot > 26.dp.toPx()) 1 else 3
        for (i in 0 until n) {
            val x = left + i * slot + gap / 2
            val v = shown.levelDb[i]
            if (v.isFinite()) {
                val y = PlotMath.valueToY(v.coerceIn(yRange.start, yRange.endInclusive), yRange.start, yRange.endInclusive, h)
                drawRoundRect(brush, topLeft = Offset(x, y), size = Size(slot - gap, h - y), cornerRadius = CornerRadius(2.dp.toPx()))
            }
            hold?.getOrNull(i)?.takeIf { it.isFinite() }?.let { hv ->
                val y = PlotMath.valueToY((hv + (if (weighting == FrequencyWeighting.Z) 0.0 else weighting.analogDb(shown.bands[i].centerHz))).coerceIn(yRange.start, yRange.endInclusive), yRange.start, yRange.endInclusive, h)
                drawLine(holdColor, Offset(x, y), Offset(x + slot - gap, y), strokeWidth = 2.dp.toPx())
            }
            val octaveIndex = shown.bands[i].nominal.let { listOf("31.5", "63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k").contains(it) }
            if (labelEvery == 1 || octaveIndex) {
                val t = measurer.measure(shown.bands[i].nominal, labelStyle)
                drawText(t, topLeft = Offset(x + (slot - gap) / 2 - t.size.width / 2, h + 2.dp.toPx()))
            }
        }
    }
}
