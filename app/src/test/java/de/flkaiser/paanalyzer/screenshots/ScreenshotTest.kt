package de.flkaiser.paanalyzer.screenshots

import android.Manifest
import android.content.Intent
import de.flkaiser.paanalyzer.live.LiveSource
import android.media.AudioDeviceInfo
import de.flkaiser.paanalyzer.dsp.LiveSettings
import de.flkaiser.paanalyzer.live.LiveFrame
import de.flkaiser.paanalyzer.live.BpmFrame
import de.flkaiser.paanalyzer.dsp.TempoSettings
import de.flkaiser.paanalyzer.ui.BpmMethod
import de.flkaiser.paanalyzer.ui.LiveMode
import de.flkaiser.paanalyzer.ui.LiveUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import android.net.Uri
import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import de.flkaiser.paanalyzer.audio.DeviceOption
import de.flkaiser.paanalyzer.audio.MicSource
import de.flkaiser.paanalyzer.data.SavedEntry
import de.flkaiser.paanalyzer.dsp.AnalysisSettings
import de.flkaiser.paanalyzer.dsp.EqDesigner
import de.flkaiser.paanalyzer.dsp.EqSettings
import de.flkaiser.paanalyzer.settings.AppSettings
import de.flkaiser.paanalyzer.settings.Appearance
import de.flkaiser.paanalyzer.settings.ThemeMode
import de.flkaiser.paanalyzer.ui.AppearanceSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.flkaiser.paanalyzer.settings.SettingsForm
import de.flkaiser.paanalyzer.ui.AppActions
import de.flkaiser.paanalyzer.ui.Comparison
import de.flkaiser.paanalyzer.dsp.MeasurementResult
import de.flkaiser.paanalyzer.ui.AppScaffold
import de.flkaiser.paanalyzer.ui.ExportData
import de.flkaiser.paanalyzer.ui.CurrentMeasurement
import de.flkaiser.paanalyzer.ui.Curves
import de.flkaiser.paanalyzer.ui.PaAnalyzerTheme
import de.flkaiser.paanalyzer.ui.Page
import de.flkaiser.paanalyzer.ui.UiState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the screens with a simulated measurement into docs/screenshots (used by the README).
 * CI commits the images when they change.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScreenshotTest {

    private val output = DeviceOption(30, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "PA receiver")
    private val speaker = DeviceOption(2, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Phone")
    private val mic = DeviceOption(10, AudioDeviceInfo.TYPE_BUILTIN_MIC, "Phone")

    private fun state(page: Page, curves: Set<String> = Curves.DEFAULT_VISIBLE) = UiState(
        page = page,
        form = SettingsForm.from(AppSettings(DemoMeasurement.settings)),
        outputs = listOf(output, speaker),
        selectedOutput = output,
        inputs = listOf(mic),
        selectedInput = mic,
        micSource = "unprocessed",
        current = CurrentMeasurement(DemoMeasurement.result, "Main PA – left top", CREATED, savedId = "m-1.csv"),
        library = listOf(SavedEntry("m-1.csv", "Main PA – left top", CREATED)),
        visibleCurves = curves,
        eqSuggestion = EqDesigner.design(DemoMeasurement.result.frequencies, DemoMeasurement.result.fundamentalDb, EqSettings()),
    )

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun resultsPortrait() = captureLightAndDark("results-portrait") { AppScaffold(state(Page.RESULTS), NoActions) }

    @Test
    @Config(qualifiers = "w860dp-h400dp-land-xhdpi")
    fun resultsLandscape() = captureLightAndDark("results-landscape") {
        val curves = setOf(Curves.FUNDAMENTAL, Curves.THD, Curves.harmonic(2), Curves.harmonic(3), Curves.RUB_BUZZ_RMS, Curves.RUB_BUZZ_NOISE)
        AppScaffold(state(Page.RESULTS, curves), NoActions)
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun compare() = captureLightAndDark("compare") {
        // The demo speaker before EQ (open) and after the suggested EQ (compared).
        val r = DemoMeasurement.result
        val eq = EqDesigner.design(r.frequencies, r.fundamentalDb, EqSettings())
        val eqDb = DoubleArray(r.frequencies.size) { i -> Curves.interpolateLog(eq.frequencies, eq.eqDb, r.frequencies[i]).takeIf { it.isFinite() } ?: 0.0 }
        val after = MeasurementResult(
            r.settings, r.frequencies, DoubleArray(r.frequencies.size) { r.fundamentalDb[it] + eqDb[it] },
            r.thdDb, r.harmonics, r.rubBuzz, r.delayMs, r.inputPeakDbfs, r.irSnrDb, r.warnings,
        )
        val s = state(Page.RESULTS).copy(comparisons = listOf(Comparison("m-2.csv", "Main PA – after EQ", after, 0)))
        AppScaffold(s, NoActions)
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun eq() = captureLightAndDark("eq") { AppScaffold(state(Page.EQ), NoActions) }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun live() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        captureLightAndDark("live") {
            AppScaffold(state(Page.LIVE).copy(live = LiveUiState(running = true)), NoActions)
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun bpm() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        captureLightAndDark("bpm") {
            AppScaffold(state(Page.LIVE).copy(live = LiveUiState(mode = LiveMode.BPM, running = true)), NoActions)
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun measure() = captureLightAndDark("measure") { AppScaffold(state(Page.MEASURE), NoActions) }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun home() = captureLightAndDark("home") { AppScaffold(state(Page.HOME), NoActions) }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun sweepSettings() = captureLightAndDark("sweep-settings") { AppScaffold(state(Page.SWEEP_SETTINGS), NoActions) }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun settings() = captureLightAndDark("settings") { AppScaffold(state(Page.SETTINGS), NoActions) }

    /** Settings → Appearance: the theme switch and which colour means what. */
    @Test
    @Config(qualifiers = "w400dp-h420dp-xhdpi")
    fun appearance() = captureLightAndDark("appearance") {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppearanceSettings(Appearance(ThemeMode.SYSTEM), onChange = {})
            }
        }
    }

    /** Light as [name].png, dark as [name]-dark.png. */
    private fun captureLightAndDark(name: String, content: @Composable () -> Unit) {
        capture(name, dark = false, content)
        capture("$name-dark", dark = true, content)
    }

    private fun capture(name: String, dark: Boolean, content: @Composable () -> Unit) {
        val dir = File(System.getProperty("screenshots.dir") ?: "build/screenshots").apply { mkdirs() }
        captureRoboImage(File(dir, "$name.png").path) {
            PaAnalyzerTheme(dark = dark, dynamicColor = false) { content() }
        }
    }

    private object NoActions : AppActions {
        override fun selectPage(page: Page) {}
        override fun selectOutput(option: DeviceOption) {}
        override fun selectInput(option: DeviceOption) {}
        override fun updateForm(form: SettingsForm) {}
        override fun resetSettings() {}
        override fun start() {}
        override fun cancel() {}
        override fun dismissError() {}
        override fun toggleCurve(id: String) {}
        override fun messageShown() {}
        override fun saveCurrent(name: String) {}
        override fun loadSaved(id: String) {}
        override fun renameSaved(id: String, name: String) {}
        override fun deleteSaved(id: String) {}
        override fun averageSaved(ids: List<String>) {}
        override fun compareSaved(ids: List<String>) {}
        override fun removeComparison(id: String) {}
        override fun alignComparisons(align: Boolean) {}
        override fun loadCalibration(uri: Uri) {}
        override fun clearCalibration() {}
        override val liveFrames: StateFlow<LiveFrame?> by lazy { MutableStateFlow(DemoLive.frame) }
        override fun setLiveVisible(visible: Boolean) {}
        override fun pauseLive(paused: Boolean) {}
        override fun resetLivePeaks() {}
        override fun updateLiveSettings(settings: LiveSettings) {}
        override fun selectMicSource(source: MicSource) {}
        override fun selectLiveSource(source: LiveSource) {}
        override fun startPhoneCapture(resultCode: Int, data: Intent) {}
        override fun phoneCaptureDeclined() {}
        override val bpmFrames: StateFlow<BpmFrame?> by lazy { MutableStateFlow(demoBpmFrame()) }
        override fun selectLiveMode(mode: LiveMode) {}
        override fun selectBpmMethod(method: BpmMethod) {}
        override fun updateTempoSettings(settings: TempoSettings) {}
        override fun importFiles(uris: List<Uri>) {}
        override fun reanalyze(analysis: AnalysisSettings) {}
        override fun updateEqSettings(settings: EqSettings) {}
        override fun updateAppearance(appearance: Appearance) {}
        override fun exportCurrent(): ExportData? = null
    }

    private companion object {
        const val CREATED = 1_792_152_000_000L
    }
}
