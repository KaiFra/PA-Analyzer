package de.flkaiser.audioanalyzer.screenshots

import de.flkaiser.audioanalyzer.data.SaveTarget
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
import de.flkaiser.audioanalyzer.dsp.FeedbackSettings
import de.flkaiser.audioanalyzer.dsp.FrequencyWeighting
import de.flkaiser.audioanalyzer.report.ReportRenderer
import de.flkaiser.audioanalyzer.tools.align.AlignActions
import de.flkaiser.audioanalyzer.tools.align.AlignScreen
import de.flkaiser.audioanalyzer.tools.align.AlignSettings
import de.flkaiser.audioanalyzer.tools.align.AlignUiState
import de.flkaiser.audioanalyzer.tools.bands.BandBars
import de.flkaiser.audioanalyzer.tools.feedback.FeedbackActions
import de.flkaiser.audioanalyzer.tools.feedback.FeedbackScreen
import de.flkaiser.audioanalyzer.mixer.MixerModel
import de.flkaiser.audioanalyzer.tools.mixer.MixerConnection
import de.flkaiser.audioanalyzer.tools.mixer.MixerSendDialog
import de.flkaiser.audioanalyzer.dsp.MultitoneSettings
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneActions
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneScreen
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneSettingsContent
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneView
import de.flkaiser.audioanalyzer.tools.report.MeasurementReport
import de.flkaiser.audioanalyzer.tools.spl.SplActions
import de.flkaiser.audioanalyzer.tools.spl.SplScreen
import de.flkaiser.audioanalyzer.tools.spl.SplSettings
import de.flkaiser.audioanalyzer.tools.spl.SplSettingsContent
import de.flkaiser.audioanalyzer.tools.steps.SteppedActions
import de.flkaiser.audioanalyzer.tools.steps.SteppedScreen
import de.flkaiser.audioanalyzer.tools.steps.SteppedSettings
import de.flkaiser.audioanalyzer.tools.steps.SteppedSettingsContent
import de.flkaiser.audioanalyzer.tools.transfer.TransferActions
import de.flkaiser.audioanalyzer.tools.transfer.TransferScreen
import de.flkaiser.audioanalyzer.tools.transfer.TransferSettings
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerTheme
import de.flkaiser.audioanalyzer.dsp.EqDesigner
import de.flkaiser.audioanalyzer.dsp.EqSettings
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
                AudioAnalyzerTheme(dark = dark, dynamicColor = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                }
            }
        }
    }

    internal object NoSpl : SplActions {
        override fun setVisible(visible: Boolean, logging: Boolean) {}
        override fun setFullScale(offsetDb: Double) {}
        override fun updateSettings(settings: SplSettings) {}
        override fun calibrateTo(referenceDb: Double) {}
        override fun resetCalibration() {}
        override fun clearLog() {}
        override suspend fun logCsv(): String? = null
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
        override fun resume() {}
        override fun remeasure(number: Int) {}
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
    fun steppedInterrupted() = capture("tool-stepped-continue") { SteppedScreen(DemoTools.steppedInterrupted, NoSteps) }

    @Test
    fun steppedSettings() {
        capture("tool-stepped-settings") { SteppedSettingsContent(DemoTools.stepped.settings, {}) }
        capture("tool-stepped-settings-running") { SteppedSettingsContent(DemoTools.stepped.settings, {}, running = true) }
    }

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

    @Test
    fun mixerDialogWing() {
        MixerConnection(model = MixerModel.WING, host = "192.168.1.71").save(RuntimeEnvironment.getApplication())
        capture("tool-mixer-wing") {
            val eq = EqDesigner.design(DemoMeasurement.result.frequencies, DemoMeasurement.result.fundamentalDb, EqSettings())
            MixerSendDialog(eq.filters, eq.highPass, onDismiss = {})
        }
    }

    /** The PDF report of the demo measurement, as a file next to the screenshots. */
    @Test
    fun report() {
        val eq = EqDesigner.design(DemoMeasurement.result.frequencies, DemoMeasurement.result.fundamentalDb, EqSettings())
        val report = MeasurementReport.build("Left speaker, 1 m", 1_784_000_000_000, DemoMeasurement.result, eq, DemoTools.alignment)
        File(dir, "report-example.pdf").writeBytes(ReportRenderer.render(report))
    }
}
