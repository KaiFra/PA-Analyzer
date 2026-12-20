package de.flkaiser.paanalyzer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.flkaiser.paanalyzer.dsp.FloorBounds
import de.flkaiser.paanalyzer.dsp.FloorPosition
import de.flkaiser.paanalyzer.dsp.HeatmapGrid
import kotlin.math.abs
import kotlin.math.min

/** A measuring point as drawn on the plan. */
class PlanPoint(val id: Int, val label: String, val position: FloorPosition, val value: Double, val valueText: String)

/** Where the phone is now: tracked (with heading) or tapped by hand. */
class PlanMarker(val position: FloorPosition, val headingX: Double? = null, val headingY: Double? = null)

/**
 * Sequential colour scale (viridis): perceptually even and readable with colour-vision
 * deficiencies. Low values are dark blue-violet, high values yellow.
 */
object HeatColors {
    private val STOPS = listOf(
        Color(0xFF440154), Color(0xFF482878), Color(0xFF3E4A89), Color(0xFF31688E), Color(0xFF26828E),
        Color(0xFF1F9E89), Color(0xFF35B779), Color(0xFF6DCD59), Color(0xFFB4DE2C), Color(0xFFFDE725),
    )

    /** Colour for [t] in 0..1 (clamped). */
    fun at(t: Double): Color {
        val x = t.coerceIn(0.0, 1.0) * (STOPS.size - 1)
        val i = x.toInt().coerceAtMost(STOPS.size - 2)
        return lerp(STOPS[i], STOPS[i + 1], (x - i).toFloat())
    }

    val brush: Brush get() = Brush.horizontalGradient(STOPS)
}

/** Maps floor metres to canvas pixels: the bounds fitted into the canvas, aspect kept, centred. */
class PlanTransform(val bounds: FloorBounds, size: Size) {
    val scale: Float = min(size.width / bounds.width.toFloat(), size.height / bounds.height.toFloat())
    private val left = (size.width - bounds.width.toFloat() * scale) / 2
    private val top = (size.height - bounds.height.toFloat() * scale) / 2

    fun toCanvas(p: FloorPosition) = Offset(left + ((p.x - bounds.minX) * scale).toFloat(), top + ((p.y - bounds.minY) * scale).toFloat())

    fun toFloor(o: Offset) = FloorPosition(bounds.minX + (o.x - left) / scale, bounds.minY + (o.y - top) / scale)
}

/**
 * Top view of the room: the interpolated [grid] as a heatmap, a 1 m grid, the speaker,
 * the measuring points with their values, and the phone's position.
 */
@Composable
fun FloorPlan(
    bounds: FloorBounds,
    grid: HeatmapGrid?,
    range: ClosedFloatingPointRange<Double>?,
    points: List<PlanPoint>,
    selectedId: Int?,
    speaker: FloorPosition?,
    marker: PlanMarker?,
    onTapFloor: (FloorPosition) -> Unit,
    onTapPoint: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors) { TextStyle(color = colors.onSurface, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
    val valueStyle = remember(colors) { TextStyle(color = colors.onSurface, fontSize = 11.sp) }
    val gridColor = colors.outlineVariant
    val background = colors.surfaceContainerHighest
    val heat = remember(grid, range) { if (grid != null && range != null) heatImage(grid, range) else null }

    Canvas(
        modifier.pointerInput(bounds, points) {
            detectTapGestures { offset ->
                val t = PlanTransform(bounds, Size(size.width.toFloat(), size.height.toFloat()))
                val hit = points.minByOrNull { (t.toCanvas(it.position) - offset).getDistance() }
                if (hit != null && (t.toCanvas(hit.position) - offset).getDistance() < 28.dp.toPx()) onTapPoint(hit.id)
                else onTapFloor(t.toFloor(offset))
            }
        },
    ) {
        val t = PlanTransform(bounds, size)
        val topLeft = t.toCanvas(FloorPosition(bounds.minX, bounds.minY))
        val bottomRight = t.toCanvas(FloorPosition(bounds.maxX, bounds.maxY))
        drawRect(background, topLeft, Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y))

        // Heatmap, smoothed by bilinear filtering of the cell image.
        if (heat != null && grid != null) {
            val o = t.toCanvas(FloorPosition(grid.bounds.minX, grid.bounds.minY))
            val end = t.toCanvas(FloorPosition(grid.bounds.maxX, grid.bounds.maxY))
            drawImage(
                heat,
                dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()),
                dstSize = IntSize((end.x - o.x).roundToInt(), (end.y - o.y).roundToInt()),
                filterQuality = FilterQuality.Low,
            )
        }

        // 1 m grid.
        var x = kotlin.math.ceil(bounds.minX)
        while (x <= bounds.maxX + 1e-6) {
            drawLine(gridColor, t.toCanvas(FloorPosition(x, bounds.minY)), t.toCanvas(FloorPosition(x, bounds.maxY)), 1f)
            x += 1.0
        }
        var y = kotlin.math.ceil(bounds.minY)
        while (y <= bounds.maxY + 1e-6) {
            drawLine(gridColor, t.toCanvas(FloorPosition(bounds.minX, y)), t.toCanvas(FloorPosition(bounds.maxX, y)), 1f)
            y += 1.0
        }
        drawScaleBar(t, bounds, colors.onSurfaceVariant, measurer, valueStyle.copy(color = colors.onSurfaceVariant))

        speaker?.let { drawSpeaker(t.toCanvas(it), colors.onSurface, colors.surface) }

        // Points with label and value.
        val span = range?.let { (it.endInclusive - it.start).takeIf { s -> s > 0 } ?: 1.0 }
        for (p in points) {
            val o = t.toCanvas(p.position)
            val fill = if (range == null || p.value.isNaN()) colors.outline else HeatColors.at((p.value - range.start) / span!!)
            val radius = 7.dp.toPx()
            if (p.id == selectedId) drawCircle(colors.primary, radius + 4.dp.toPx(), o, style = Stroke(2.5.dp.toPx()))
            drawCircle(colors.surface, radius + 1.5.dp.toPx(), o)
            drawCircle(fill, radius, o)
            val label = measurer.measure(p.label, labelStyle)
            val value = measurer.measure(p.valueText, valueStyle)
            val w = maxOf(label.size.width, value.size.width).toFloat()
            val boxTop = o.y - radius - 4.dp.toPx() - label.size.height - value.size.height
            val boxLeft = (o.x - w / 2).coerceIn(0f, size.width - w)
            drawRoundRectBehind(boxLeft - 3.dp.toPx(), boxTop - 1.dp.toPx(), w + 6.dp.toPx(), (label.size.height + value.size.height).toFloat() + 2.dp.toPx(), colors.surface.copy(alpha = 0.8f))
            drawText(label, topLeft = Offset(boxLeft + (w - label.size.width) / 2, boxTop))
            drawText(value, topLeft = Offset(boxLeft + (w - value.size.width) / 2, boxTop + label.size.height))
        }

        marker?.let { m ->
            val o = t.toCanvas(m.position)
            val hx = m.headingX
            val hy = m.headingY
            if (hx != null && hy != null) {
                // Viewing direction as a wedge in front of the dot.
                val len = 22.dp.toPx()
                val side = 9.dp.toPx()
                val tip = o + Offset((hx * len).toFloat(), (hy * len).toFloat())
                val px = (-hy).toFloat()
                val py = hx.toFloat()
                val wedge = Path().apply {
                    moveTo(o.x + px * side, o.y + py * side)
                    lineTo(tip.x, tip.y)
                    lineTo(o.x - px * side, o.y - py * side)
                    close()
                }
                drawPath(wedge, MARKER.copy(alpha = 0.45f))
            }
            drawCircle(Color.White, 9.dp.toPx(), o)
            drawCircle(MARKER, 6.5.dp.toPx(), o)
        }
    }
}

private val MARKER = Color(0xFF1A73E8)

/** One pixel per grid cell, coloured by value, faded by the grid's opacity. */
fun heatImage(grid: HeatmapGrid, range: ClosedFloatingPointRange<Double>): ImageBitmap {
    val span = (range.endInclusive - range.start).takeIf { it > 0 } ?: 1.0
    val pixels = IntArray(grid.columns * grid.rows) { i ->
        val v = grid.values[i]
        val a = grid.alpha[i]
        if (v.isNaN() || a <= 0.0) 0 else HeatColors.at((v - range.start) / span).copy(alpha = (HEAT_OPACITY * a).toFloat()).toArgb()
    }
    val bitmap = createBitmap(grid.columns, grid.rows)
    bitmap.setPixels(pixels, 0, grid.columns, 0, 0, grid.columns, grid.rows)
    return bitmap.asImageBitmap()
}

private const val HEAT_OPACITY = 0.9

private fun DrawScope.drawRoundRectBehind(left: Float, top: Float, width: Float, height: Float, color: Color) {
    drawRoundRect(color, Offset(left, top), Size(width, height), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
}

/** A loudspeaker symbol: box with a cone. */
private fun DrawScope.drawSpeaker(center: Offset, color: Color, background: Color) {
    val s = 9.dp.toPx()
    drawCircle(background, s * 1.6f, center)
    val body = Path().apply {
        moveTo(center.x - s, center.y - s * 0.45f)
        lineTo(center.x - s * 0.35f, center.y - s * 0.45f)
        lineTo(center.x + s * 0.55f, center.y - s)
        lineTo(center.x + s * 0.55f, center.y + s)
        lineTo(center.x - s * 0.35f, center.y + s * 0.45f)
        lineTo(center.x - s, center.y + s * 0.45f)
        close()
    }
    drawPath(body, color)
}

private fun DrawScope.drawScaleBar(
    t: PlanTransform,
    bounds: FloorBounds,
    color: Color,
    measurer: androidx.compose.ui.text.TextMeasurer,
    style: TextStyle,
) {
    // One metre at the bottom left, or more on large plans.
    val metres = when {
        bounds.width > 30 -> 10.0
        bounds.width > 12 -> 5.0
        else -> 1.0
    }
    val start = t.toCanvas(FloorPosition(bounds.minX, bounds.maxY)) + Offset(8.dp.toPx(), -8.dp.toPx())
    val end = start + Offset((metres * t.scale).toFloat(), 0f)
    drawLine(color, start, end, 2.dp.toPx())
    drawLine(color, start, start + Offset(0f, -4.dp.toPx()), 2.dp.toPx())
    drawLine(color, end, end + Offset(0f, -4.dp.toPx()), 2.dp.toPx())
    val text = measurer.measure("${metres.toInt()} m", style)
    if (abs(end.x - start.x) > text.size.width) {
        drawText(text, topLeft = Offset((start.x + end.x - text.size.width) / 2, start.y - text.size.height - 3.dp.toPx()))
    }
}
