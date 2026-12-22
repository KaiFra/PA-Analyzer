package de.flkaiser.audioanalyzer.tools.report

import de.flkaiser.audioanalyzer.dsp.AlignmentResult
import de.flkaiser.audioanalyzer.dsp.EqSuggestion
import de.flkaiser.audioanalyzer.dsp.FilterType
import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.report.ChartSpec
import de.flkaiser.audioanalyzer.report.PdfColor
import de.flkaiser.audioanalyzer.report.Report
import de.flkaiser.audioanalyzer.report.ReportBlock
import de.flkaiser.audioanalyzer.report.Series
import androidx.compose.ui.graphics.Color
import de.flkaiser.audioanalyzer.ui.ChartPalette
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.Status
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Builds the PDF report of a measurement: response, distortion, EQ and settings. */
object MeasurementReport {
    // Printed on white: the light steps of the app's chart colours, so curves look as in the app.
    private val palette = ChartPalette.Light

    private fun pdf(c: Color) = PdfColor(c.red.toDouble(), c.green.toDouble(), c.blue.toDouble())
    private fun pdf(role: CurveRole) = pdf(palette.color(role))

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
        val responseSeries = mutableListOf(Series("Measured", result.frequencies, result.fundamentalDb, pdf(CurveRole.MEASURED)))
        if (eq != null) {
            responseSeries += Series("Target", eq.frequencies, eq.targetDb, pdf(CurveRole.TARGET), dashed = true)
            responseSeries += Series("With EQ", eq.frequencies, eq.predictedDb, pdf(CurveRole.WITH_EQ))
        }
        blocks += ReportBlock.Chart(ChartSpec("Response (${s.smoothing.label})", responseSeries, xRange = s.startHz..s.endHz))
        blocks += ReportBlock.Chart(
            ChartSpec(
                "Distortion (THD, dB re fundamental)",
                listOf(Series("THD", result.frequencies, result.thdDb, pdf(CurveRole.THD))) +
                    result.harmonics.take(2).map { Series("H${it.order}", result.frequencies, it.levelDb, pdf(palette.harmonic(it.order)), width = 0.8) },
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
                        Series("Sub", alignment.frequencies, alignment.firstDb, pdf(CurveRole.SUB)),
                        Series("Top", alignment.frequencies, alignment.secondDb, pdf(CurveRole.TOP)),
                        Series("Sum now", alignment.frequencies, alignment.sumBeforeDb, pdf(CurveRole.BEFORE), dashed = true),
                        Series("Sum aligned", alignment.frequencies, alignment.sumAfterDb, pdf(CurveRole.WITH_EQ)),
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
        for (w in result.warnings) blocks += ReportBlock.Paragraph(w, pdf(palette.status(Status.CRITICAL)))
        return Report(name.ifBlank { "Measurement" }, "$time · Audio Analyzer", blocks)
    }

    private fun hz(f: Double) = if (f >= 1000) "%.2f kHz".format(f / 1000) else "%.0f Hz".format(f)
}
