package de.flkaiser.audioanalyzer.screenshots

import de.flkaiser.audioanalyzer.settings.LastSweep
import android.Manifest
import android.content.Intent
import de.flkaiser.audioanalyzer.live.LiveSource
import android.media.AudioDeviceInfo
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.live.LiveFrame
import de.flkaiser.audioanalyzer.live.BpmFrame
import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.ui.BpmMethod
import de.flkaiser.audioanalyzer.ui.LiveMode
import de.flkaiser.audioanalyzer.ui.LiveUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import android.net.Uri
import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import de.flkaiser.audioanalyzer.audio.DeviceOption
import de.flkaiser.audioanalyzer.audio.MicSource
import de.flkaiser.audioanalyzer.data.SavedEntry
import de.flkaiser.audioanalyzer.dsp.AnalysisSettings
import de.flkaiser.audioanalyzer.dsp.EqDesigner
import de.flkaiser.audioanalyzer.dsp.EqSettings
import de.flkaiser.audioanalyzer.settings.AppSettings
import de.flkaiser.audioanalyzer.settings.Appearance
import de.flkaiser.audioanalyzer.settings.ThemeMode
import de.flkaiser.audioanalyzer.ui.AppearanceSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.settings.SettingsForm
import de.flkaiser.audioanalyzer.ui.AppActions
import de.flkaiser.audioanalyzer.ui.Comparison
import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.ui.AppScaffold
import de.flkaiser.audioanalyzer.ui.DatabaseHost
import de.flkaiser.audioanalyzer.ui.ExportData
import de.flkaiser.audioanalyzer.ui.CurrentMeasurement
import de.flkaiser.audioanalyzer.ui.Curves
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerTheme
import de.flkaiser.audioanalyzer.ui.Page
import de.flkaiser.audioanalyzer.ui.UiState
import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import de.flkaiser.audioanalyzer.dsp.BandSelection
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import de.flkaiser.audioanalyzer.dsp.RoomQuantity
import de.flkaiser.audioanalyzer.room.PositionSource
import de.flkaiser.audioanalyzer.room.TrackingStatus
import de.flkaiser.audioanalyzer.ui.RoomActions
import de.flkaiser.audioanalyzer.ui.RoomMeasureRequest
import de.flkaiser.audioanalyzer.ui.RoomScreen
import de.flkaiser.audioanalyzer.ui.RoomSweep
import de.flkaiser.audioanalyzer.ui.RoomUiState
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

    private val output = DeviceOption(30, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Active speaker")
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
        current = CurrentMeasurement(DemoMeasurement.result, "Left speaker, 1 m", CREATED, savedId = "m-1.csv"),
        library = listOf(SavedEntry("m-1.csv", "Left speaker, 1 m", CREATED)),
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
        val s = state(Page.RESULTS).copy(comparisons = listOf(Comparison("m-2.csv", "Left speaker, after EQ", after, 0)))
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
    fun home() = captureLightAndDark("home") { AppScaffold(state(Page.HOME).copy(database = DemoDatabase.active), NoActions) }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun sweepSettings() = captureLightAndDark("sweep-settings") {
        // Another tool played a different sweep last: its settings can be copied.
        val last = LastSweep("Sub/top alignment", startHz = 20.0, endHz = 20_000.0, durationSec = 5.0, levelDbfs = -20.0)
        AppScaffold(state(Page.SWEEP_SETTINGS).copy(lastSweep = last), NoActions)
    }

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

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun database() = captureLightAndDark("database") {
        AppScaffold(state(Page.DATABASE).copy(database = DemoDatabase.active), NoActions, database = DatabaseHost(DemoDatabase.list()))
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun databaseRecord() = captureLightAndDark("database-record") {
        AppScaffold(state(Page.RECORD).copy(database = DemoDatabase.active), NoActions, database = DatabaseHost(DemoDatabase.record()))
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun databaseCompare() = captureLightAndDark("database-compare") {
        AppScaffold(state(Page.COMPARE).copy(database = DemoDatabase.active), NoActions, database = DatabaseHost(DemoDatabase.comparison()))
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun wiki() = captureLightAndDark("wiki") { AppScaffold(state(Page.WIKI), NoActions) }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun wikiArticle() = captureLightAndDark("wiki-article") {
        AppScaffold(state(Page.WIKI), NoActions, initialWikiPath = "harmonic-distortion")
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun wikiSweep() = captureLightAndDark("wiki-sweep") {
        AppScaffold(state(Page.WIKI), NoActions, initialWikiPath = "sweep")
    }

    private fun roomState(quantity: RoomQuantity, band: BandSelection = BandSelection.Overall, selected: Int? = null) = RoomUiState(
        survey = DemoRoom.survey,
        surveyId = "room-1.csv",
        quantity = quantity,
        band = band,
        selectedPointId = selected,
    )

    private fun roomApp(room: RoomUiState, landscape: Boolean = false): @Composable () -> Unit = {
        AppScaffold(state(Page.ROOM), NoActions) { _, _, _ ->
            RoomScreen(room, NoRoomActions, state(Page.ROOM), landscape, showSettings = false, onShowSettings = {}, cameraPreview = { CameraPlaceholder(it) })
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun roomLevel() = captureLightAndDark("room-level", roomApp(roomState(RoomQuantity.LEVEL)))

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun roomReverberation() = captureLightAndDark("room-rt60", roomApp(roomState(RoomQuantity.RT60, selected = 11)))

    @Test
    @Config(qualifiers = "w400dp-h820dp-xhdpi")
    fun roomMode() {
        val mode = DemoRoom.survey.modes().first()
        captureLightAndDark("room-mode", roomApp(roomState(RoomQuantity.LEVEL, BandSelection.Tone(mode.frequencyHz))))
    }

    @Test
    @Config(qualifiers = "w860dp-h400dp-land-xhdpi")
    fun roomLandscape() = captureLightAndDark("room-landscape", roomApp(roomState(RoomQuantity.C80), landscape = true))

    private fun capture(name: String, dark: Boolean, content: @Composable () -> Unit) {
        val dir = File(System.getProperty("screenshots.dir") ?: "build/screenshots").apply { mkdirs() }
        captureRoboImage(File(dir, "$name.png").path) {
            AudioAnalyzerTheme(dark = dark, dynamicColor = false) { content() }
        }
    }

    /** Stands in for the camera image, which needs a real camera. */
    @Composable
    private fun CameraPlaceholder(modifier: Modifier) {
        Box(modifier.background(Brush.verticalGradient(listOf(Color(0xFF3A3F47), Color(0xFF1C1F24)))), contentAlignment = Alignment.Center) {
            Text("Camera", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
        }
    }

    private object NoRoomActions : RoomActions {
        override val tracking: StateFlow<TrackingStatus> =
            MutableStateFlow(TrackingStatus.Tracking(FloorPosition(1.6, 0.6), headingX = -0.45, headingY = -0.89))
        override fun setPositionSource(source: PositionSource) {}
        override fun resumeTracking(activity: Activity) {}
        override fun pauseTracking() {}
        override fun restartTracking() {}
        override fun placeManually(position: FloorPosition) {}
        override fun selectPoint(id: Int?) {}
        override fun measure(request: RoomMeasureRequest) {}
        override fun cancel() {}
        override fun dismissError() {}
        override fun markSpeaker() {}
        override fun deletePoint(id: Int) {}
        override fun renamePoint(id: Int, label: String) {}
        override fun alignToPoint(id: Int) {}
        override fun selectQuantity(quantity: RoomQuantity) {}
        override fun selectBand(band: BandSelection) {}
        override fun updateSweep(sweep: RoomSweep) {}
        override fun newSurvey(name: String) {}
        override fun openSurvey(id: String) {}
        override fun renameSurvey(name: String) {}
        override fun deleteSurvey(id: String) {}
        override fun exportSurvey() = ExportData("", "", null)
        override fun messageShown() {}
    }

    private companion object {
        const val CREATED = 1_792_152_000_000L
    }
}
