package de.flkaiser.audioanalyzer.report

import org.junit.Test
import java.io.File
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReportTest {

    private fun String.count(sub: String) = windowed(sub.length).count { it == sub }

    private fun text(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1)

    @Test
    fun writesAValidPdfStructure() {
        val doc = PdfDocument("Test", "Me")
        doc.page { text(50.0, 50.0, "Hello (world) \\ ok") }
        doc.page { line(0.0, 0.0, 100.0, 100.0) }
        val pdf = text(doc.toBytes())
        assertTrue(pdf.startsWith("%PDF-1.4"))
        assertTrue(pdf.trimEnd().endsWith("%%EOF"))
        assertEquals(2, pdf.count("/Type /Page "))
        assertTrue(pdf.contains("/Count 2"))
        assertTrue(pdf.contains("(Hello \\(world\\) \\\\ ok) Tj"))
        // Every xref offset points at its object.
        val xrefAt = pdf.substringAfterLast("startxref\n").trim().lines().first().toInt()
        val entries = pdf.substring(xrefAt).lines().drop(3).takeWhile { it.endsWith(" n ") }
        assertEquals(9, entries.size)
        for ((i, e) in entries.withIndex()) {
            val offset = e.take(10).toInt()
            assertTrue(pdf.startsWith("${i + 1} 0 obj", offset), "object ${i + 1} at $offset")
        }
        // Stream lengths are right.
        val streamStart = pdf.indexOf("stream\n") + 7
        val length = Regex("/Length (\\d+)").find(pdf)!!.groupValues[1].toInt()
        assertTrue(pdf.startsWith("\nendstream", streamStart + length))
    }

    @Test
    fun textIsEncodedForWinAnsi() {
        assertEquals("G#4 -3 dB", PdfFonts.normalize("G♯4 −3 dB"))
        assertEquals("\\344 \\265s", PdfFonts.escape("ä µs"))
        assertEquals("?", PdfFonts.normalize("漢"))
        assertEquals(4.44, PdfFonts.width("ii", 10.0, false), 1e-9)
        assertTrue(PdfFonts.width("Bold", 10.0, true) > PdfFonts.width("Bold", 10.0, false))
    }

    @Test
    fun wrapsLongText() {
        val lines = ReportRenderer.wrap("word ".repeat(200).trim(), 200.0, 10.0)
        assertTrue(lines.size > 10)
        for (l in lines) assertTrue(PdfFonts.width(l, 10.0, false) <= 200.0)
        assertEquals(listOf("a", "b"), ReportRenderer.wrap("a\nb", 100.0, 10.0))
    }

    @Test
    fun longReportsFlowOntoMorePages() {
        val blocks = (1..40).map { ReportBlock.Table(listOf("Hz", "dB"), (1..5).map { r -> listOf("$it.$r", "-3") }, setOf(1)) }
        val doc = ReportRenderer.layout(Report("Long", "sub", blocks))
        assertTrue(doc.pageCount >= 4, "pages ${doc.pageCount}")
        val pdf = text(doc.toBytes())
        assertTrue(pdf.contains("(Page 1 of ${doc.pageCount}) Tj"))
    }

    @Test
    fun chartLabelsAndCurves() {
        val f = DoubleArray(200) { 20.0 * Math.pow(1000.0, it / 199.0) }
        val y = DoubleArray(200) { 3 * sin(it / 20.0) }
        y[50] = Double.NaN
        val spec = ChartSpec("Response", listOf(Series("Measured", f, y, PdfColor.rgb(0x1565C0)), Series("Target", f, DoubleArray(200), PdfColor.GREY, dashed = true)))
        val pdf = text(ReportRenderer.render(Report("R", "s", listOf(ReportBlock.Chart(spec)))))
        for (label in listOf("(Response)", "(1k) Tj", "(20k) Tj", "(Measured)", "(Target)")) assertTrue(pdf.contains(label), label)
        assertTrue(pdf.contains("[3.00 3.00] 0 d"))
        assertEquals("2.5k", ReportRenderer.hz(2500.0))
        assertEquals("63", ReportRenderer.hz(63.0))
    }

    @Test
    fun sampleReport() {
        val f = DoubleArray(300) { 20.0 * Math.pow(1000.0, it / 299.0) }
        val report = Report(
            "PA measurement", "2026-12-19 · Club stage · 3 positions averaged",
            listOf(
                ReportBlock.Heading("Frequency response"),
                ReportBlock.Chart(ChartSpec("Response (1/6 octave)", listOf(Series("Measured", f, DoubleArray(300) { 4 * sin(it / 25.0) - 1 }, PdfColor.rgb(0x1565C0))))),
                ReportBlock.Heading("Suggested EQ"),
                ReportBlock.Table(listOf("Type", "Frequency", "Gain", "Q"), listOf(listOf("Peak", "125 Hz", "-4.5 dB", "2.1"), listOf("High shelf", "8 kHz", "+2.0 dB", "0.71")), setOf(1, 2, 3)),
                ReportBlock.KeyValues(listOf("Sweep" to "20 Hz-20 kHz, 5 s, -20 dBFS", "Microphone" to "UMIK-1 (calibrated)")),
                ReportBlock.Paragraph("Levels are relative; with a level calibration they are dB SPL."),
            ),
        )
        val bytes = ReportRenderer.render(report)
        val out = File("build/reports/sample-report.pdf")
        out.parentFile.mkdirs()
        out.writeBytes(bytes)
        assertTrue(bytes.size > 2_000)
    }
}
