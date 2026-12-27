package de.flkaiser.audioanalyzer.screenshots

import android.app.Activity
import android.content.Intent
import android.net.Uri
import de.flkaiser.audioanalyzer.audio.DeviceOption
import de.flkaiser.audioanalyzer.settings.AudioSettings
import de.flkaiser.audioanalyzer.dsp.AnalysisSettings
import de.flkaiser.audioanalyzer.dsp.BandSelection
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import de.flkaiser.audioanalyzer.dsp.RoomQuantity
import de.flkaiser.audioanalyzer.room.PositionSource
import de.flkaiser.audioanalyzer.room.TrackingStatus
import de.flkaiser.audioanalyzer.ui.RoomActions
import de.flkaiser.audioanalyzer.ui.RoomMeasureRequest
import de.flkaiser.audioanalyzer.ui.RoomSweep
import de.flkaiser.audioanalyzer.dsp.EqSettings
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.live.BpmFrame
import de.flkaiser.audioanalyzer.live.LiveFrame
import de.flkaiser.audioanalyzer.live.LiveSource
import de.flkaiser.audioanalyzer.settings.Appearance
import de.flkaiser.audioanalyzer.settings.SettingsForm
import de.flkaiser.audioanalyzer.ui.AppActions
import de.flkaiser.audioanalyzer.ui.BpmMethod
import de.flkaiser.audioanalyzer.ui.ExportData
import de.flkaiser.audioanalyzer.ui.LiveMode
import de.flkaiser.audioanalyzer.ui.Page
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** App actions that do nothing, with demo frames for the live pages. */
internal object NoActions : AppActions {
    override fun selectPage(page: Page) {}
    override fun selectOutput(option: DeviceOption) {}
    override fun selectInput(option: DeviceOption) {}
    override fun searchNetwork() {}
    override fun updateForm(form: SettingsForm) {}
    override fun resetSettings() {}
    override fun start() {}
    override fun cancel() {}
    override fun dismissError() {}
    override fun toggleCurve(id: String) {}
    override fun messageShown() {}
    override fun saveCurrent(name: String, target: de.flkaiser.audioanalyzer.data.SaveTarget) {}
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
    override fun updateAudio(audio: AudioSettings) {}
    override fun selectLiveSource(source: LiveSource) {}
    override fun startPhoneCapture(resultCode: Int, data: Intent) {}
    override fun phoneCaptureDeclined() {}
    override val bpmFrames: StateFlow<BpmFrame?> by lazy { MutableStateFlow(demoBpmFrame()) }
    override fun selectLiveMode(mode: LiveMode) {}
    override fun selectBpmMethod(method: BpmMethod) {}
    override fun updateTempoSettings(settings: TempoSettings) {}
    override fun importFiles(uris: List<Uri>) {}
    override fun reanalyze(analysis: AnalysisSettings, calibration: MicCalibration?) {}
    override fun updateEqSettings(settings: EqSettings) {}
    override fun updateAppearance(appearance: Appearance) {}
    override fun exportCurrent(): ExportData? = null
}

/** Room map actions that do nothing, with the phone standing in the demo room. */
internal object NoRoomActions : RoomActions {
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
    override fun useWithoutAligning() {}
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
