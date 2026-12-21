package de.flkaiser.paanalyzer.screenshots

import android.content.Intent
import android.net.Uri
import de.flkaiser.paanalyzer.audio.DeviceOption
import de.flkaiser.paanalyzer.settings.AudioSettings
import de.flkaiser.paanalyzer.dsp.AnalysisSettings
import de.flkaiser.paanalyzer.dsp.EqSettings
import de.flkaiser.paanalyzer.dsp.LiveSettings
import de.flkaiser.paanalyzer.dsp.TempoSettings
import de.flkaiser.paanalyzer.live.BpmFrame
import de.flkaiser.paanalyzer.live.LiveFrame
import de.flkaiser.paanalyzer.live.LiveSource
import de.flkaiser.paanalyzer.settings.Appearance
import de.flkaiser.paanalyzer.settings.SettingsForm
import de.flkaiser.paanalyzer.ui.AppActions
import de.flkaiser.paanalyzer.ui.BpmMethod
import de.flkaiser.paanalyzer.ui.ExportData
import de.flkaiser.paanalyzer.ui.LiveMode
import de.flkaiser.paanalyzer.ui.Page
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
    override fun saveCurrent(name: String, target: de.flkaiser.paanalyzer.data.SaveTarget) {}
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
    override fun reanalyze(analysis: AnalysisSettings) {}
    override fun updateEqSettings(settings: EqSettings) {}
    override fun updateAppearance(appearance: Appearance) {}
    override fun exportCurrent(): ExportData? = null
}
