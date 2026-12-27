package de.flkaiser.audioanalyzer

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.flkaiser.audioanalyzer.data.DatabasesState
import de.flkaiser.audioanalyzer.data.UnreadableDatabase
import de.flkaiser.audioanalyzer.dsp.MeasurementDocument
import de.flkaiser.audioanalyzer.dsp.MeasurementFile
import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import de.flkaiser.audioanalyzer.screenshots.DemoDatabase
import de.flkaiser.audioanalyzer.screenshots.DemoMeasurement
import de.flkaiser.audioanalyzer.screenshots.NoActions
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerTheme
import de.flkaiser.audioanalyzer.ui.CalibrationChoice
import de.flkaiser.audioanalyzer.ui.CalibrationChoices
import de.flkaiser.audioanalyzer.ui.CalibrationOption
import de.flkaiser.audioanalyzer.ui.DatabaseActions
import de.flkaiser.audioanalyzer.ui.DatabaseScreen
import de.flkaiser.audioanalyzer.ui.DatabaseUiState
import de.flkaiser.audioanalyzer.ui.NoDatabaseActions
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The questions the database and results pages ask before saved measurements are changed or deleted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h820dp-xhdpi")
class SavedMeasurementsTest {

    @get:Rule
    val compose = createComposeRule()

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    // ---- Database page ----

    private val database = MutableStateFlow(DemoDatabase.list().copy(selection = emptyList()))
    private val deleted = ArrayList<String>()

    private fun showDatabase() = compose.setContent {
        val state: DatabaseUiState by database.collectAsState()
        val actions = object : DatabaseActions by NoDatabaseActions {
            override fun deleteDatabase(fileName: String) { deleted += fileName }
        }
        AudioAnalyzerTheme(dark = false, dynamicColor = false) { DatabaseScreen(state, actions, NoActions) }
    }

    @Test
    fun deletingAnObjectNamesAllItsMeasurementsWhateverIsFiltered() {
        showDatabase()
        // The hall holds a transfer function and a room map.
        compose.onNode(hasText("Room map 1")).performClick()
        compose.onAllNodesWithContentDescription("Object actions for Hall")[0].performClick()
        click("Delete")
        compose.onNodeWithText("“Hall” and its 2 measurements will be deleted.").assertExists()
    }

    @Test
    fun theFilterEndsWithItsLastMeasurement() {
        showDatabase()
        compose.onNode(hasText("Room map 1")).performClick()
        compose.onNodeWithText("Top left, FOH").assertDoesNotExist()
        val active = database.value.databases.active!!
        database.value = database.value.copy(databases = database.value.databases.copy(active = active.copy(records = active.records.filterNot { it.id == 4L })))
        compose.onNodeWithText("Top left, FOH").assertExists()
        compose.onNodeWithText("All 4").assertIsSelected()
    }

    @Test
    fun theFilterEndsWhenItsTypeIsTheOnlyOne() {
        showDatabase()
        compose.onNode(hasText("Room map 1")).performClick()
        val active = database.value.databases.active!!
        database.value = database.value.copy(databases = database.value.databases.copy(active = active.copy(records = active.records.filter { it.name == "Hall, empty" })))
        // Objects without measurements are shown again, too.
        compose.onNodeWithText("Subs").assertExists()
    }

    @Test
    fun withoutADatabaseThePageSaysWhy() {
        val file = UnreadableDatabase("db-7.aadb", 1_792_152_000_000, "The file is damaged.")
        database.value = DatabaseUiState(databases = DatabasesState(unreadable = listOf(file), problem = "The phone's storage is full."))
        showDatabase()
        compose.onNodeWithText("The phone's storage is full.", substring = true).assertExists()
        compose.onNodeWithText("Try again").assertExists()
        compose.onNodeWithText("Share file").assertExists()
    }

    @Test
    fun aDamagedFileCanBeDeletedOnlyAfterAQuestion() {
        val file = UnreadableDatabase("db-7.aadb", 1_792_152_000_000, "The file is damaged.")
        database.value = database.value.copy(databases = database.value.databases.copy(unreadable = listOf(file)))
        showDatabase()
        compose.onNodeWithText("A database can't be opened").assertExists()
        click("Delete")
        assertEquals(emptyList<String>(), deleted)
        compose.onNodeWithText("db-7.aadb will be removed", substring = true).assertExists()
        compose.onAllNodes(hasText("Delete")).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        assertEquals(listOf("db-7.aadb"), deleted)
    }

    // ---- Analysing again ----

    private val umik = MicCalibration("UMIK.txt", doubleArrayOf(20.0, 20_000.0), doubleArrayOf(-1.0, 2.0))
    private val other = MicCalibration("Other.txt", doubleArrayOf(20.0, 20_000.0), doubleArrayOf(0.0, 5.0))
    private var chosen by mutableStateOf<CalibrationOption?>(null)

    /** The dialog around it has text fields, whose cursor never lets a Robolectric test go on. */
    private fun showChoice(result: MeasurementResult, loaded: MicCalibration?) {
        val choices = CalibrationChoices.of(result, loaded)
        chosen = choices.preselected
        compose.setContent { AudioAnalyzerTheme(dark = false, dynamicColor = false) { CalibrationChoice(choices, chosen, {}) { chosen = it } } }
    }

    @Test
    fun theCalibrationOfTheMeasurementIsKeptUnlessAnotherIsChosen() {
        showChoice(umik.apply(DemoMeasurement.result), loaded = other)
        compose.onNodeWithText("“UMIK.txt”, as before").assertIsSelected()
        assertEquals(umik, chosen?.calibration)
        click("“Other.txt”, loaded now")
        compose.onNodeWithText("“Other.txt”, loaded now").assertIsSelected()
        compose.onNodeWithText("“UMIK.txt”, as before").assertIsNotSelected()
        compose.onNodeWithText("To go back, load “UMIK.txt” again.", substring = true).assertExists()
        assertEquals(other, chosen?.calibration)
    }

    @Test
    fun anOldMeasurementAsksBeforeItsCalibrationIsReplaced() {
        val file = MeasurementFile.write(MeasurementDocument("m", 1, umik.apply(DemoMeasurement.result)))
        val old = MeasurementFile.read(file.lines().filterNot { it.startsWith("# calibration_curve=") }.joinToString("\n")).result
        showChoice(old, loaded = other)
        compose.onNodeWithText("Measured with “UMIK.txt”", substring = true).assertExists()
        assertNull(chosen)
        click("None")
        compose.onNodeWithText("None").assertIsSelected()
        assertEquals(CalibrationOption(null, "None"), chosen)
    }
}
