package de.flkaiser.paanalyzer.tools.report

import de.flkaiser.paanalyzer.dsp.AlignmentResult
import de.flkaiser.paanalyzer.dsp.EqSuggestion
import de.flkaiser.paanalyzer.dsp.FilterType
import de.flkaiser.paanalyzer.dsp.MeasurementResult
import de.flkaiser.paanalyzer.report.ChartSpec
import de.flkaiser.paanalyzer.report.PdfColor
import de.flkaiser.paanalyzer.report.Report
import de.flkaiser.paanalyzer.report.ReportBlock
import de.flkaiser.paanalyzer.report.Series
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Builds the PDF report of a measurement: response, distortion, EQ and settings. */
object MeasurementReport {
    private val BLUE = PdfColor.rgb(0x2F80ED)
    private val RED = PdfColor.rgb(0xE53935)
    private val GREEN = PdfColor.rgb(0x43A047)
    private val ORANGE = PdfColor.rgb(0xFB8C00)

    fun build(
        name: String,
        createdAtMillis: Long,
        result: MeasurementResult,
        eq: EqSuggestion?,
        alignment: AlignmentResult? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Report {
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone).format(Instant.ofEpochMilli(createdAtMillis))
        val s = result.settings
        val blocks = mutableListOf<ReportBlock>()
        blocks += ReportBlock.Heading("Frequency response")
        val responseSeries = mutableListOf(Series("Measured", result.frequencies, result.fundamentalDb, BLUE))
        if (eq != null) {
            responseSeries += Series("Target", eq.frequencies, eq.targetDb, PdfColor.GREY, dashed = true)
            responseSeries += Series("With EQ", eq.frequencies, eq.predictedDb, GREEN)
        }
        blocks += ReportBlock.Chart(ChartSpec("Response (${s.smoothing.label})", responseSeries, xRange = s.startHz..s.endHz))
        blocks += ReportBlock.Chart(
            ChartSpec(
                "Distortion (THD, dB re fundamental)",
                listOf(Series("THD", result.frequencies, result.thdDb, RED)) +
                    result.harmonics.take(2).map { Series("H${it.order}", result.frequencies, it.levelDb, if (it.order == 2) ORANGE else GREEN, width = 0.8) },
                xRange = s.startHz..s.endHz,
                height = 150.0,
            ),
        )
        if (eq != null) {
            blocks += ReportBlock.Heading("Suggested EQ")
            val rows = eq.filters.map { f ->
                listOf(
                    when (f.type) {
                        FilterType.PEAK -> "Peak"
                        FilterType.LOW_SHELF -> "Low shelf"
                        FilterType.HIGH_SHELF -> "High shelf"
                    },
                    hz(f.frequencyHz), "%+.1f dB".format(f.gainDb), "%.2f".format(f.q), "%.2f oct".format(f.bandwidthOctaves),
                )
            } + listOfNotNull(eq.highPass?.let { listOf("High-pass", hz(it.frequencyHz), "${it.slopeDbPerOctave} dB/oct", "", "") })
            blocks += ReportBlock.Table(listOf("Type", "Frequency", "Gain", "Q", "Bandwidth"), rows, setOf(1, 2, 3, 4))
            blocks += ReportBlock.KeyValues(
                listOf(
                    "Target" to eq.settings.targetLabel,
                    "Corrected range" to "${hz(eq.correctedFromHz)} - ${hz(eq.correctedToHz)}",
                    "Deviation (RMS)" to "%.1f dB before, %.1f dB after".format(eq.rmsBeforeDb, eq.rmsAfterDb),
                ),
            )
            for (n in eq.notes) blocks += ReportBlock.Paragraph(n, PdfColor.GREY)
        }
        if (alignment != null) {
            blocks += ReportBlock.Heading("Sub/top alignment")
            blocks += ReportBlock.KeyValues(
                listOf(
                    "Delay" to "%.2f ms (%.2f m) on the %s".format(alignment.delayMs, alignment.delayMeters, if (alignment.firstDelayMs > 0) "sub" else "top"),
                    "Top polarity" to if (alignment.invertSecond) "Invert" else "Normal",
                    "Crossover" to hz(alignment.crossoverHz),
                    "Summation" to "%.0f %% before, %.0f %% after".format(100 * alignment.summationBefore, 100 * alignment.summationAfter),
                ),
            )
            blocks += ReportBlock.Chart(
                ChartSpec(
                    "Sub, top and their sum",
                    listOf(
                        Series("Sub", alignment.frequencies, alignment.firstDb, ORANGE),
                        Series("Top", alignment.frequencies, alignment.secondDb, BLUE),
                        Series("Sum now", alignment.frequencies, alignment.sumBeforeDb, PdfColor.GREY, dashed = true),
                        Series("Sum aligned", alignment.frequencies, alignment.sumAfterDb, GREEN),
                    ),
                    xRange = 20.0..2_000.0,
                ),
            )
        }
        blocks += ReportBlock.Heading("Measurement")
        blocks += ReportBlock.KeyValues(
            listOfNotNull(
                "Sweep" to "%s - %s, %.1f s, %.0f dBFS, %d×".format(hz(s.startHz), hz(s.endHz), s.durationSec, s.levelDbfs, s.averages),
                "Sample rate" to "${s.sampleRate} Hz",
                "Impulse window" to "%.0f ms".format(s.irWindowMs),
                "Latency" to "%.0f ms".format(result.delayMs),
                "Input peak" to "%.1f dBFS".format(result.inputPeakDbfs),
                "Signal to noise" to if (result.irSnrDb.isFinite()) "%.0f dB".format(result.irSnrDb) else "-",
                result.calibration?.let { "Microphone calibration" to it },
            ),
        )
        for (w in result.warnings) blocks += ReportBlock.Paragraph(w, RED)
        return Report(name.ifBlank { "Measurement" }, "$time · Audio Analyzer", blocks)
    }

    private fun hz(f: Double) = if (f >= 1000) "%.2f kHz".format(f / 1000) else "%.0f Hz".format(f)
}
