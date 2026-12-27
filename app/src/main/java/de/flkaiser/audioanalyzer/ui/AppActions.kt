package de.flkaiser.audioanalyzer.ui

import android.content.Intent
import android.net.Uri
import de.flkaiser.audioanalyzer.audio.DeviceOption
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.dsp.AnalysisSettings
import de.flkaiser.audioanalyzer.dsp.EqSettings
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.live.BpmFrame
import de.flkaiser.audioanalyzer.live.LiveFrame
import de.flkaiser.audioanalyzer.live.LiveSource
import kotlinx.coroutines.flow.StateFlow
import de.flkaiser.audioanalyzer.settings.Appearance
import de.flkaiser.audioanalyzer.settings.AudioSettings
import de.flkaiser.audioanalyzer.settings.SettingsForm

/** Everything the screens can ask for. Implemented by [MeasurementViewModel]; screenshot tests use a no-op. */
interface AppActions {
    fun selectPage(page: Page)
    fun selectOutput(option: DeviceOption)
    fun selectInput(option: DeviceOption)

    /** Looks for UPnP/DLNA renderers on the Wi-Fi and adds them to the outputs. */
    fun searchNetwork()

    /** Channel, sample rate and microphone processing, used by every tool; remembered. */
    fun updateAudio(audio: AudioSettings)
    fun updateForm(form: SettingsForm)
    fun resetSettings()
    fun start()
    fun cancel()
    fun dismissError()
    fun toggleCurve(id: String)
    fun messageShown()
    /** Saves the open measurement into the database ([target] object), or renames it if it is saved already. */
    fun saveCurrent(name: String, target: SaveTarget = SaveTarget.ACTIVE)
    fun loadSaved(id: String)
    fun renameSaved(id: String, name: String)
    fun deleteSaved(id: String)

    /** Averages saved measurements from several positions into a new saved measurement and opens it. */
    fun averageSaved(ids: List<String>)

    /** Draws saved measurements on top of the current one (replaces the previous comparison). */
    fun compareSaved(ids: List<String>)
    fun removeComparison(id: String)

    /** Shifts compared measurements to the current one's mid-band level. */
    fun alignComparisons(align: Boolean)
    /** Imports measurement CSV files, each with its WAV recording if a file of the same name was chosen too. */
    fun importFiles(uris: List<Uri>)

    /** Evaluates the current measurement's recording again with other analysis settings, corrected with [calibration] (see [CalibrationChoices]). */
    fun reanalyze(analysis: AnalysisSettings, calibration: MicCalibration?)

    /** Loads a microphone calibration file; it is applied to new measurements. */
    fun loadCalibration(uri: Uri)
    fun clearCalibration()

    /** Changes the EQ suggestion settings; the suggestion is recomputed automatically. */
    fun updateEqSettings(settings: EqSettings)

    /** Light, dark or system theme; applies at once and is remembered. */
    fun updateAppearance(appearance: Appearance)

    /** The current measurement as files for sharing, or null if none is open. */
    fun exportCurrent(): ExportData?

    // ---- Live analyzer ----

    /** Spectra of the live analyzer; a flow of its own, so 20 updates per second don't redraw the whole app. */
    val liveFrames: StateFlow<LiveFrame?>

    /** The live page is on screen and the app in the foreground: the analyzer runs while this is true. */
    fun setLiveVisible(visible: Boolean)
    fun pauseLive(paused: Boolean)
    fun resetLivePeaks()
    fun updateLiveSettings(settings: LiveSettings)

    /** Switches to the microphone (phone audio starts with [startPhoneCapture] after the system dialog). */
    fun selectLiveSource(source: LiveSource)

    /** The user allowed capturing the phone's audio in the system dialog. */
    fun startPhoneCapture(resultCode: Int, data: Intent)
    fun phoneCaptureDeclined()

    // ---- BPM counter (a mode of the live page) ----

    /** Tempo readings of the BPM counter's listen mode, about 20 per second. */
    val bpmFrames: StateFlow<BpmFrame?>

    fun selectLiveMode(mode: LiveMode)
    fun selectBpmMethod(method: BpmMethod)
    fun updateTempoSettings(settings: TempoSettings)
}

/** A measurement ready for sharing: the CSV and, if available, the recording as WAV. */
class ExportData(val name: String, val csv: String, val wav: ByteArray?)
