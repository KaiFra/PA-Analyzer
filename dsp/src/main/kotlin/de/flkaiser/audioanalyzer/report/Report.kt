package de.flkaiser.audioanalyzer.report

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** One curve of a [ChartSpec]. */
data class Series(val name: String, val xs: DoubleArray, val ys: DoubleArray, val color: PdfColor, val dashed: Boolean = false, val width: Double = 1.2)

data class ChartSpec(
    val title: String,
    val series: List<Series>,
    val yLabel: String = "dB",
    val xRange: ClosedFloatingPointRange<Double> = 20.0..20_000.0,
    /** Null: from the data, rounded to [yStep]. */
    val yRange: ClosedFloatingPointRange<Double>? = null,
    val yStep: Double = 6.0,
    val logX: Boolean = true,
    val xLabel: String = "Hz",
    val height: Double = 190.0,
)

/** A building block of a report. */
sealed class ReportBlock {
    data class Heading(val text: String) : ReportBlock()
    data class Paragraph(val text: String, val color: PdfColor = PdfColor.BLACK) : ReportBlock()
    data class KeyValues(val rows: List<Pair<String, String>>) : ReportBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>, val rightAligned: Set<Int> = emptySet()) : ReportBlock()
    data class Chart(val spec: ChartSpec) : ReportBlock()
}

data class Report(val title: String, val subtitle: String, val blocks: List<ReportBlock>, val footer: String = "Audio Analyzer")

/** Lays a [Report] out on A4 pages and renders it as PDF. */
object ReportRenderer {
    private const val MARGIN = 48.0
    private const val ACCENT = 0x1565C0

    fun render(report: Report): ByteArray = layout(report).toBytes()

    fun layout(report: Report): PdfDocument {
        val doc = PdfDocument(report.title, report.footer)
        val pages = ArrayList<MutableList<Pair<Double, (PdfCanvas, Double) -> Unit>>>()
        // First pass: place blocks (top y per block) on pages.
        val contentWidth = PdfDocument.A4_WIDTH - 2 * MARGIN
        val bottom = PdfDocument.A4_HEIGHT - MARGIN - 20
        var current = mutableListOf<Pair<Double, (PdfCanvas, Double) -> Unit>>()
        pages += current
        var y = MARGIN + 62.0 // below the title
        val items = report.blocks.flatMap { split(it, contentWidth) }
        for ((i, item) in items.withIndex()) {
            val h = item.height
            // Keep a heading with what follows it.
            val next = items.getOrNull(i + 1)
            val need = if (item.block is ReportBlock.Heading && next != null) h + next.height else h
            if (y + need > bottom && current.isNotEmpty()) {
                current = mutableListOf()
                pages += current
                y = MARGIN
            }
            current += y to item.draw
            y += h
        }
        for ((index, placed) in pages.withIndex()) {
            doc.page {
                if (index == 0) {
                    fill(PdfColor.rgb(ACCENT))
                    rect(MARGIN, MARGIN - 6, 4.0, 40.0, filled = true, stroked = false)
                    text(MARGIN + 12, MARGIN + 14, report.title, 20.0, bold = true)
                    text(MARGIN + 12, MARGIN + 32, report.subtitle, 10.0, color = PdfColor.GREY)
                }
                for ((top, draw) in placed) draw(this, top)
                stroke(PdfColor.LIGHT, 0.5)
                line(MARGIN, height - MARGIN + 4, width - MARGIN, height - MARGIN + 4)
                text(MARGIN, height - MARGIN + 16, report.footer, 8.0, color = PdfColor.GREY)
                text(width - MARGIN, height - MARGIN + 16, "Page ${index + 1} of ${pages.size}", 8.0, align = TextAlign.RIGHT, color = PdfColor.GREY)
            }
        }
        return doc
    }

    private class Item(val block: ReportBlock, val height: Double, val draw: (PdfCanvas, Double) -> Unit)

    /** Splits long blocks (paragraphs, tables) into page-sized pieces. */
    private fun split(block: ReportBlock, width: Double): List<Item> = when (block) {
        is ReportBlock.Heading -> listOf(Item(block, 28.0) { c, top ->
            c.text(MARGIN, top + 18, block.text, 13.0, bold = true, color = PdfColor.rgb(ACCENT))
        })
        is ReportBlock.Paragraph -> wrap(block.text, width, 9.5).map { line ->
            Item(block, 13.0) { c, top -> c.text(MARGIN, top + 10, line, 9.5, color = block.color) }
        } + Item(block, 6.0) { _, _ -> }
        is ReportBlock.KeyValues -> block.rows.map { (k, v) ->
            Item(block, 14.0) { c, top ->
                c.text(MARGIN, top + 10, k, 9.5, color = PdfColor.GREY)
                c.text(MARGIN + 150, top + 10, v, 9.5)
            }
        } + Item(block, 6.0) { _, _ -> }
        is ReportBlock.Table -> tableItems(block, width)
        is ReportBlock.Chart -> listOf(Item(block, block.spec.height + 40) { c, top -> drawChart(c, block.spec, MARGIN, top, width) })
    }

    private fun tableItems(t: ReportBlock.Table, width: Double): List<Item> {
        val columns = t.headers.size
        val colWidth = width / columns
        fun row(cells: List<String>, bold: Boolean, shade: Boolean) = Item(t, 15.0) { c, top ->
            if (shade) {
                c.fill(PdfColor(0.95, 0.96, 0.98))
                c.rect(MARGIN, top, width, 15.0, filled = true, stroked = false)
            }
            for ((i, cell) in cells.withIndex()) {
                val right = i in t.rightAligned
                val x = if (right) MARGIN + (i + 1) * colWidth - 6 else MARGIN + i * colWidth + 4
                c.text(x, top + 11, cell, 9.0, bold = bold, align = if (right) TextAlign.RIGHT else TextAlign.LEFT)
            }
        }
        return listOf(row(t.headers, bold = true, shade = false)) +
            t.rows.mapIndexed { i, r -> row(r, bold = false, shade = i % 2 == 0) } +
            Item(t, 8.0) { _, _ -> }
    }

    /** Greedy word wrap with the Helvetica metrics. */
    fun wrap(text: String, width: Double, size: Double): List<String> {
        val lines = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            var line = ""
            for (word in paragraph.split(' ')) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (PdfFonts.width(candidate, size, false) <= width || line.isEmpty()) line = candidate
                else {
                    lines += line
                    line = word
                }
            }
            lines += line
        }
        return lines
    }

    fun drawChart(c: PdfCanvas, spec: ChartSpec, left: Double, top: Double, width: Double) {
        val plotLeft = left + 34
        val plotTop = top + 20
        val plotWidth = width - 34 - 4
        val plotHeight = spec.height - 14
        c.text(left, top + 10, spec.title, 10.5, bold = true)

        val finite = spec.series.flatMap { s -> s.ys.indices.filter { s.ys[it].isFinite() && s.xs[it] in spec.xRange }.map { s.ys[it] } }
        val yRange = spec.yRange ?: run {
            val lo = finite.minOrNull() ?: -10.0
            val hi = finite.maxOrNull() ?: 10.0
            val a = floor(lo / spec.yStep) * spec.yStep
            val b = ceil(hi / spec.yStep) * spec.yStep
            if (b > a) a..b else (a - spec.yStep)..(a + spec.yStep)
        }
        fun x(v: Double): Double = plotLeft + plotWidth * if (spec.logX) log10(v / spec.xRange.start) / log10(spec.xRange.endInclusive / spec.xRange.start)
        else (v - spec.xRange.start) / (spec.xRange.endInclusive - spec.xRange.start)
        fun y(v: Double): Double = plotTop + plotHeight * (1 - (v - yRange.start) / (yRange.endInclusive - yRange.start))

        // Grid and labels.
        c.stroke(PdfColor.LIGHT, 0.4)
        val step = niceStep(yRange.endInclusive - yRange.start, spec.yStep)
        var v = ceil(yRange.start / step) * step
        while (v <= yRange.endInclusive + 1e-9) {
            c.line(plotLeft, y(v), plotLeft + plotWidth, y(v))
            c.text(plotLeft - 4, y(v) + 3, fmt(v), 7.0, align = TextAlign.RIGHT, color = PdfColor.GREY)
            v += step
        }
        for (f in xTicks(spec)) {
            c.line(x(f), plotTop, x(f), plotTop + plotHeight)
            c.text(x(f), plotTop + plotHeight + 10, if (spec.logX) hz(f) else fmt(f), 7.0, align = TextAlign.CENTER, color = PdfColor.GREY)
        }
        c.text(plotLeft - 4, plotTop + plotHeight + 10, spec.yLabel + " / " + spec.xLabel, 7.0, align = TextAlign.RIGHT, color = PdfColor.GREY)
        c.stroke(PdfColor.GREY, 0.6)
        c.rect(plotLeft, plotTop, plotWidth, plotHeight)

        // Curves, clipped to the plot.
        c.clip(plotLeft, plotTop, plotWidth, plotHeight)
        for (s in spec.series) {
            c.stroke(s.color, s.width, if (s.dashed) 3.0 else null)
            val xs = DoubleArray(s.xs.size) { if (s.xs[it] > 0 || !spec.logX) x(s.xs[it]) else Double.NaN }
            val ys = DoubleArray(s.ys.size) { if (s.ys[it].isFinite()) y(s.ys[it]) else Double.NaN }
            c.polyline(xs, ys)
        }
        c.restore()

        // Legend.
        var lx = plotLeft + 6
        val ly = plotTop + 10
        for (s in spec.series) {
            val w = c.textWidth(s.name, 7.5) + 24
            if (lx + w > plotLeft + plotWidth) break
            c.fill(PdfColor.WHITE)
            c.rect(lx - 2, ly - 8, w, 11.0, filled = true, stroked = false)
            c.stroke(s.color, 1.5, if (s.dashed) 2.0 else null)
            c.line(lx, ly - 3, lx + 14, ly - 3)
            c.text(lx + 18, ly, s.name, 7.5)
            lx += w + 4
        }
    }

    private fun niceStep(span: Double, preferred: Double): Double {
        var s = preferred
        while (span / s > 10) s *= 2
        return s
    }

    private fun xTicks(spec: ChartSpec): List<Double> {
        if (!spec.logX) {
            val span = spec.xRange.endInclusive - spec.xRange.start
            val step = 10.0.pow(floor(log10(span / 5)))
            val out = ArrayList<Double>()
            var v = ceil(spec.xRange.start / step) * step
            while (v <= spec.xRange.endInclusive + 1e-9) {
                out += v
                v += step
            }
            return out
        }
        val out = ArrayList<Double>()
        var decade = 10.0.pow(floor(log10(spec.xRange.start)))
        while (decade <= spec.xRange.endInclusive) {
            for (m in listOf(1.0, 2.0, 5.0)) {
                val f = decade * m
                if (f >= spec.xRange.start && f <= spec.xRange.endInclusive) out += f
            }
            decade *= 10
        }
        return out
    }

    fun hz(f: Double): String = if (f >= 1000) fmt(f / 1000) + "k" else fmt(f)

    private fun fmt(v: Double): String = if (v == floor(v)) v.toLong().toString() else String.format(java.util.Locale.ROOT, "%.1f", v)

    /** Width of the text column for key/value rows, exposed for tests. */
    internal fun contentWidth(): Double = PdfDocument.A4_WIDTH - 2 * MARGIN
}
