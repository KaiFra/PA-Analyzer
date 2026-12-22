package de.flkaiser.audioanalyzer.report

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Locale

/** An RGB colour, components 0..1. */
data class PdfColor(val r: Double, val g: Double, val b: Double) {
    companion object {
        val BLACK = PdfColor(0.0, 0.0, 0.0)
        val GREY = PdfColor(0.45, 0.45, 0.45)
        val LIGHT = PdfColor(0.85, 0.85, 0.85)
        val WHITE = PdfColor(1.0, 1.0, 1.0)

        fun rgb(hex: Int) = PdfColor(((hex shr 16) and 0xFF) / 255.0, ((hex shr 8) and 0xFF) / 255.0, (hex and 0xFF) / 255.0)
    }
}

enum class TextAlign { LEFT, CENTER, RIGHT }

/**
 * Drawing on one PDF page. Coordinates are in points (1/72 inch) from the top-left corner,
 * y growing downwards, like on screen.
 */
class PdfCanvas internal constructor(val width: Double, val height: Double) {
    internal val content = StringBuilder()

    private fun n(v: Double) = String.format(Locale.ROOT, "%.2f", v)
    private fun y(v: Double) = height - v

    fun stroke(color: PdfColor, lineWidth: Double = 1.0, dash: Double? = null) {
        content.append("${n(color.r)} ${n(color.g)} ${n(color.b)} RG ${n(lineWidth)} w ")
        content.append(if (dash != null) "[${n(dash)} ${n(dash)}] 0 d\n" else "[] 0 d\n")
    }

    fun fill(color: PdfColor) {
        content.append("${n(color.r)} ${n(color.g)} ${n(color.b)} rg\n")
    }

    fun line(x1: Double, y1: Double, x2: Double, y2: Double) {
        content.append("${n(x1)} ${n(y(y1))} m ${n(x2)} ${n(y(y2))} l S\n")
    }

    /** A connected line through the points; NaN values break it into pieces. */
    fun polyline(xs: DoubleArray, ys: DoubleArray) {
        require(xs.size == ys.size)
        var open = false
        for (i in xs.indices) {
            if (!xs[i].isFinite() || !ys[i].isFinite()) {
                if (open) content.append("S\n")
                open = false
                continue
            }
            content.append("${n(xs[i])} ${n(y(ys[i]))} ").append(if (open) "l\n" else "m\n")
            open = true
        }
        if (open) content.append("S\n")
    }

    fun rect(x: Double, top: Double, w: Double, h: Double, filled: Boolean = false, stroked: Boolean = true) {
        content.append("${n(x)} ${n(y(top + h))} ${n(w)} ${n(h)} re ")
        content.append(
            when {
                filled && stroked -> "B\n"
                filled -> "f\n"
                else -> "S\n"
            },
        )
    }

    /** Limits the following drawing to a rectangle until [restore]. */
    fun clip(x: Double, top: Double, w: Double, h: Double) {
        content.append("q ${n(x)} ${n(y(top + h))} ${n(w)} ${n(h)} re W n\n")
    }

    fun restore() {
        content.append("Q\n")
    }

    /** Text with its baseline at [baseline]. */
    fun text(x: Double, baseline: Double, text: String, size: Double = 10.0, bold: Boolean = false, align: TextAlign = TextAlign.LEFT, color: PdfColor = PdfColor.BLACK) {
        val w = PdfFonts.width(text, size, bold)
        val left = when (align) {
            TextAlign.LEFT -> x
            TextAlign.CENTER -> x - w / 2
            TextAlign.RIGHT -> x - w
        }
        content.append("BT ${n(color.r)} ${n(color.g)} ${n(color.b)} rg /${if (bold) "F2" else "F1"} ${n(size)} Tf ")
        content.append("${n(left)} ${n(y(baseline))} Td (").append(PdfFonts.escape(text)).append(") Tj ET\n")
    }

    fun textWidth(text: String, size: Double = 10.0, bold: Boolean = false): Double = PdfFonts.width(text, size, bold)
}

/** The standard Helvetica fonts every PDF reader has, with WinAnsi encoding. */
object PdfFonts {
    private val CP1252: Charset = Charset.forName("windows-1252")

    /** Helvetica advance widths (1/1000 em) for ASCII 32..126 (from the standard AFM metrics). */
    private val WIDTHS = intArrayOf(
        278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
        1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
        333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
        556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584,
    )

    /** Characters outside WinAnsi that the app uses, with a stand-in. */
    private val REPLACEMENTS = mapOf('−' to "-", '♯' to "#", '♭' to "b", '≈' to "~", '…' to "...", '→' to "->", '≤' to "<=", '≥' to ">=", '–' to "-", '—' to "-")

    fun normalize(text: String): String = buildString {
        for (c in text) append(REPLACEMENTS[c] ?: if (CP1252.newEncoder().canEncode(c)) c.toString() else "?")
    }

    fun width(text: String, size: Double, bold: Boolean): Double {
        var units = 0
        for (c in normalize(text)) units += if (c.code in 32..126) WIDTHS[c.code - 32] else 556
        // Bold Helvetica is about 6 % wider on average.
        return units / 1000.0 * size * if (bold) 1.06 else 1.0
    }

    /** The text as a PDF string body in WinAnsi, with ( ) \ escaped. */
    fun escape(text: String): String {
        val bytes = normalize(text).toByteArray(CP1252)
        val out = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            when {
                c == '('.code || c == ')'.code || c == '\\'.code -> out.append('\\').append(c.toChar())
                c in 32..126 -> out.append(c.toChar())
                else -> out.append('\\').append(String.format("%03o", c))
            }
        }
        return out.toString()
    }
}

/** A minimal PDF 1.4 writer: pages with vector graphics and text in the standard fonts. */
class PdfDocument(val title: String = "", val author: String = "") {
    private val pages = ArrayList<PdfCanvas>()

    val pageCount: Int get() = pages.size

    /** Adds an A4 page (595 × 842 pt) unless another size is given. */
    fun page(width: Double = A4_WIDTH, height: Double = A4_HEIGHT, draw: PdfCanvas.() -> Unit): PdfCanvas =
        PdfCanvas(width, height).also {
            it.draw()
            pages += it
        }

    fun toBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()
        fun write(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: String) {
            offsets += out.size()
            write("${offsets.size} 0 obj\n$body\nendobj\n")
        }
        write("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
        // 1 catalog, 2 pages, 3 info, 4 and 5 fonts, then per page: page and content.
        val firstPage = 6
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        val kids = pages.indices.joinToString(" ") { "${firstPage + 2 * it} 0 R" }
        obj("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>")
        obj("<< /Title (${PdfFonts.escape(title)}) /Author (${PdfFonts.escape(author)}) /Producer (Audio Analyzer) >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
        for ((i, p) in pages.withIndex()) {
            val f = String.format(Locale.ROOT, "%.2f", p.width) + " " + String.format(Locale.ROOT, "%.2f", p.height)
            obj("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $f] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents ${firstPage + 2 * i + 1} 0 R >>")
            val stream = p.content.toString().toByteArray(Charsets.ISO_8859_1)
            offsets += out.size()
            write("${offsets.size} 0 obj\n<< /Length ${stream.size} >>\nstream\n")
            out.write(stream)
            write("\nendstream\nendobj\n")
        }
        val xref = out.size()
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) write(String.format(Locale.ROOT, "%010d 00000 n \n", o))
        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R /Info 3 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    companion object {
        const val A4_WIDTH = 595.28
        const val A4_HEIGHT = 841.89
    }
}
