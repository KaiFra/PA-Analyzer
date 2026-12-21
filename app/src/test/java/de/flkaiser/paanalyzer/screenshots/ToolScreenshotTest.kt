package de.flkaiser.paanalyzer.screenshots

import de.flkaiser.paanalyzer.data.SaveTarget
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import de.flkaiser.paanalyzer.dsp.FeedbackSettings
import de.flkaiser.paanalyzer.dsp.FrequencyWeighting
import de.flkaiser.paanalyzer.report.ReportRenderer
import de.flkaiser.paanalyzer.tools.align.AlignActions
import de.flkaiser.paanalyzer.tools.align.AlignScreen
import de.flkaiser.paanalyzer.tools.align.AlignSettings
import de.flkaiser.paanalyzer.tools.align.AlignUiState
import de.flkaiser.paanalyzer.tools.bands.BandBars
import de.flkaiser.paanalyzer.tools.feedback.FeedbackActions
import de.flkaiser.paanalyzer.tools.feedback.FeedbackScreen
import de.flkaiser.paanalyzer.tools.mixer.MixerSendDialog
import de.flkaiser.paanalyzer.dsp.MultitoneSettings
import de.flkaiser.paanalyzer.tools.multitone.MultitoneActions
import de.flkaiser.paanalyzer.tools.multitone.MultitoneScreen
import de.flkaiser.paanalyzer.tools.multitone.MultitoneSettingsContent
import de.flkaiser.paanalyzer.tools.multitone.MultitoneView
import de.flkaiser.paanalyzer.tools.report.MeasurementReport
import de.flkaiser.paanalyzer.tools.spl.SplActions
import de.flkaiser.paanalyzer.tools.spl.SplScreen
import de.flkaiser.paanalyzer.tools.spl.SplSettings
import de.flkaiser.paanalyzer.tools.spl.SplSettingsContent
import de.flkaiser.paanalyzer.tools.steps.SteppedActions
import de.flkaiser.paanalyzer.tools.steps.SteppedScreen
import de.flkaiser.paanalyzer.tools.steps.SteppedSettings
import de.flkaiser.paanalyzer.tools.steps.SteppedSettingsContent
import de.flkaiser.paanalyzer.tools.transfer.TransferActions
import de.flkaiser.paanalyzer.tools.transfer.TransferScreen
import de.flkaiser.paanalyzer.tools.transfer.TransferSettings
import de.flkaiser.paanalyzer.ui.PaAnalyzerTheme
import de.flkaiser.paanalyzer.dsp.EqDesigner
import de.flkaiser.paanalyzer.dsp.EqSettings
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Screenshots of the tools added in 0.5 (level meter, alignment, feedback, stepped measurement, transfer function, RTA, mixer, report). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h820dp-xhdpi")
class ToolScreenshotTest {

    private val dir = File(System.getProperty("screenshots.dir") ?: "build/screenshots").apply { mkdirs() }

    /** Light as [name].png, dark as [name]-dark.png. */
    private fun capture(name: String, content: @Composable () -> Unit) {
        for (dark in listOf(false, true)) {
            captureRoboImage(File(dir, if (dark) "$name-dark.png" else "$name.png").path) {
                PaAnalyzerTheme(dark = dark, dynamicColor = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                }
            }
        }
    }

    private object NoSpl : SplActions {
        override fun setVisible(visible: Boolean) {}
        override fun updateSettings(settings: SplSettings) {}
        override fun calibrateTo(referenceDb: Double) {}
        override fun resetCalibration() {}
        override fun clearLog() {}
        override fun logCsv(): String? = null
        override fun save(name: String, target: SaveTarget) {}
    }

    private object NoAlign : AlignActions {
        override fun start() {}
        override fun cancel() {}
        override fun updateSettings(settings: AlignSettings) {}
        override fun save(name: String, target: SaveTarget) {}
    }

    private object NoFeedback : FeedbackActions {
        override fun setVisible(visible: Boolean) {}
        override fun updateSettings(settings: FeedbackSettings) {}
        override fun clear() {}
        override fun remove(frequencyHz: Double) {}
        override fun save(name: String, target: SaveTarget) {}
    }

    private object NoSteps : SteppedActions {
        override fun start() {}
        override fun stop() {}
        override fun updateSettings(settings: SteppedSettings) {}
        override fun save(name: String, target: SaveTarget) {}
    }

    private object NoMultitone : MultitoneActions {
        override fun start() {}
        override fun cancel() {}
        override fun updateSettings(settings: MultitoneSettings) {}
        override fun selectView(view: MultitoneView) {}
        override fun save(name: String, target: SaveTarget) {}
        override fun export(): Pair<String, String>? = null
    }

    private object NoTransfer : TransferActions {
        override fun setVisible(visible: Boolean) {}
        override fun updateSettings(settings: TransferSettings) {}
        override fun findDelay() {}
        override fun resetAverage() {}
        override fun save(name: String, target: SaveTarget) {}
    }

    @Test
    fun levelMeter() = capture("tool-spl") { SplScreen(DemoTools.spl, NoSpl) }

    @Test
    fun levelMeterSettings() = capture("tool-spl-settings") { SplSettingsContent(DemoTools.spl, NoSpl) }

    @Test
    fun alignment() = capture("tool-align") { AlignScreen(AlignUiState(settings = DemoTools.alignSettings, result = DemoTools.alignment), NoAlign) }

    @Test
    fun feedback() = capture("tool-feedback") { FeedbackScreen(DemoTools.feedback, NoFeedback) }

    @Test
    fun stepped() = capture("tool-stepped") { SteppedScreen(DemoTools.stepped, NoSteps) }

    @Test
    fun steppedSettings() = capture("tool-stepped-settings") { SteppedSettingsContent(DemoTools.stepped.settings, {}) }

    @Test
    fun multitone() {
        capture("tool-multitone") { MultitoneScreen(DemoTools.multitone(), NoMultitone) }
        capture("tool-multitone-spectrum") { MultitoneScreen(DemoTools.multitone(MultitoneView.SPECTRUM), NoMultitone) }
    }

    @Test
    fun multitoneSettings() = capture("tool-multitone-settings") { MultitoneSettingsContent(MultitoneSettings(), {}) }

    @Test
    fun transfer() {
        // The screen needs phone-audio capture (Android 10+), which Robolectric's SDK 35 reports.
        capture("tool-transfer") { TransferScreen(DemoTools.transfer, NoTransfer) }
    }

    @Test
    fun rtaBands() = capture("tool-rta") {
        Column(Modifier.padding(8.dp)) {
            Text("1/3 octave, A-weighted", style = MaterialTheme.typography.labelMedium)
            BandBars(DemoTools.bands(3), -80.0..0.0, Modifier.fillMaxWidth().height(300.dp), weighting = FrequencyWeighting.A)
            Text("Octaves", style = MaterialTheme.typography.labelMedium)
            BandBars(DemoTools.bands(1), -70.0..10.0, Modifier.fillMaxWidth().height(260.dp))
        }
    }

    @Test
    fun mixerDialog() = capture("tool-mixer") {
        val eq = EqDesigner.design(DemoMeasurement.result.frequencies, DemoMeasurement.result.fundamentalDb, EqSettings())
        MixerSendDialog(eq.filters, eq.highPass, onDismiss = {})
    }

    /** The PDF report of the demo measurement, as a file next to the screenshots. */
    @Test
    fun report() {
        val eq = EqDesigner.design(DemoMeasurement.result.frequencies, DemoMeasurement.result.fundamentalDb, EqSettings())
        val report = MeasurementReport.build("Main PA - left top", 1_784_000_000_000, DemoMeasurement.result, eq, DemoTools.alignment)
        File(dir, "report-example.pdf").writeBytes(ReportRenderer.render(report))
    }
}
