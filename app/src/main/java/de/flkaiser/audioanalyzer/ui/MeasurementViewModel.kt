package de.flkaiser.audioanalyzer.ui

import de.flkaiser.audioanalyzer.dsp.OctaveBands
import android.app.Application
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.audio.MicSource
import de.flkaiser.audioanalyzer.audio.DeviceOption
import de.flkaiser.audioanalyzer.audio.DeviceSelection
import de.flkaiser.audioanalyzer.audio.upnp.UpnpDiscovery
import de.flkaiser.audioanalyzer.audio.upnp.UpnpRenderer
import de.flkaiser.audioanalyzer.data.CalibrationStore
import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.data.DatabasesState
import de.flkaiser.audioanalyzer.data.ImportFile
import de.flkaiser.audioanalyzer.data.ImportPlan
import de.flkaiser.audioanalyzer.data.LeftOut
import de.flkaiser.audioanalyzer.data.MissingRecordException
import de.flkaiser.audioanalyzer.data.MeasurementDatabases
import de.flkaiser.audioanalyzer.data.MeasurementRepository
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.data.SavedEntry
import de.flkaiser.audioanalyzer.dsp.AnalysisSettings
import de.flkaiser.audioanalyzer.dsp.EqDesigner
import de.flkaiser.audioanalyzer.dsp.EqSettings
import de.flkaiser.audioanalyzer.dsp.EqSuggestion
import de.flkaiser.audioanalyzer.dsp.MeasurementAnalyzer
import de.flkaiser.audioanalyzer.dsp.MeasurementDocument
import de.flkaiser.audioanalyzer.dsp.MeasurementFileException
import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import de.flkaiser.audioanalyzer.dsp.PositionAverage
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.LiveSpectrumAnalyzer
import de.flkaiser.audioanalyzer.dsp.TempoDetector
import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.dsp.TempoSmoother
import de.flkaiser.audioanalyzer.live.BpmFrame
import de.flkaiser.audioanalyzer.live.LiveInput
import de.flkaiser.audioanalyzer.audio.AudioException
import de.flkaiser.audioanalyzer.live.LiveFrame
import de.flkaiser.audioanalyzer.live.LiveSource
import de.flkaiser.audioanalyzer.live.PlaybackCapture
import android.content.Intent
import android.media.projection.MediaProjection
import android.os.Build
import de.flkaiser.audioanalyzer.live.WaterfallHistory
import java.util.concurrent.atomic.AtomicBoolean
import de.flkaiser.audioanalyzer.dsp.PreparedMeasurement
import de.flkaiser.audioanalyzer.dsp.WavFile
import de.flkaiser.audioanalyzer.settings.AppSettings
import de.flkaiser.audioanalyzer.settings.AudioSettings
import de.flkaiser.audioanalyzer.settings.LastSweep
import de.flkaiser.audioanalyzer.settings.LastSweepStore
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.settings.Appearance
import de.flkaiser.audioanalyzer.settings.SettingsForm
import de.flkaiser.audioanalyzer.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Screens of the app. [HOME] is the welcome page with the tool tiles; back goes there from every tool. */
enum class Page { HOME, MEASURE, RESULTS, EQ, LIVE, SETTINGS, SWEEP_SETTINGS, SPL, ALIGN, FEEDBACK, STEPPED, MULTITONE, TRANSFER, ROOM, WIKI, DATABASE, RECORD, COMPARE }

sealed interface Phase {
    data object Idle : Phase
    data class Measuring(val progress: Double) : Phase
    data class Analyzing(val progress: Double) : Phase
    data class Failed(val message: String) : Phase
}

/**
 * The measurement shown on the results page; [savedId] is null until it is saved.
 * [recording] is the raw microphone signal, needed to change analysis settings later
 * (null for measurements saved by older versions or imported without their WAV file).
 */
data class CurrentMeasurement(
    val result: MeasurementResult,
    val name: String,
    val createdAtMillis: Long,
    val savedId: String?,
    val recording: FloatArray? = null,
) {
    val curves: List<Curve> by lazy { Curves.build(result) }
}

/** What the live page shows: the spectrum analyzer or the tempo (BPM) counter. */
enum class LiveMode(val label: String) { SPECTRUM("Spectrum"), BPM("BPM") }

/** How the BPM counter gets the tempo: detected from the audio, or tapped along by the user. */
enum class BpmMethod(val label: String) { LISTEN("Listen"), TAP("Tap") }

/** State of the live analyzer page (the spectra themselves come through [AppActions.liveFrames]). */
data class LiveUiState(
    val mode: LiveMode = LiveMode.SPECTRUM,
    val bpmMethod: BpmMethod = BpmMethod.LISTEN,
    /** Filters, tempo range and noise gate of the BPM detection. */
    val tempo: TempoSettings = TempoSettings(),
    val settings: LiveSettings = LiveSettings(),
    val source: LiveSource = LiveSource.MICROPHONE,
    val paused: Boolean = false,
    val running: Boolean = false,
    val error: String? = null,
    /** The phone-audio capture is allowed and running (the system asks again for every new capture). */
    val phoneCaptureActive: Boolean = false,
)

data class UiState(
    val page: Page = Page.HOME,
    val form: SettingsForm,
    val formErrors: List<String> = emptyList(),
    val outputs: List<DeviceOption> = emptyList(),
    val selectedOutput: DeviceOption? = null,
    val inputs: List<DeviceOption> = emptyList(),
    val selectedInput: DeviceOption? = null,
    /** Media renderers found on the network (UPnP/DLNA), offered as outputs. */
    val networkRenderers: List<UpnpRenderer> = emptyList(),
    val networkSearching: Boolean = false,
    /** Channel, sample rate and microphone processing: global, used by every tool. */
    val audio: AudioSettings = AudioSettings(),
    /** Microphone sources (processing) this phone offers. */
    val micSources: List<MicSource> = MicSource.entries,
    /** What [AudioSettings.micSource] means on this phone, e.g. "unprocessed". */
    val micSource: String = "",
    /** The sweep a tool played last, offered to the others ("Copy settings from last run"). */
    val lastSweep: LastSweep? = null,
    val phase: Phase = Phase.Idle,
    val current: CurrentMeasurement? = null,
    val library: List<SavedEntry> = emptyList(),
    /** The open measurement database: where every tool saves (see [MeasurementDatabases]). */
    val database: ActiveDatabase? = null,
    val visibleCurves: Set<String> = Curves.DEFAULT_VISIBLE,
    /** Saved measurements drawn on top of the current one. */
    val comparisons: List<Comparison> = emptyList(),
    val alignComparisons: Boolean = false,
    /** Microphone calibration applied to new measurements, null if none is loaded. */
    val calibration: MicCalibration? = null,
    val live: LiveUiState = LiveUiState(),
    val eqSettings: EqSettings = EqSettings(),
    /** EQ suggestion for the current measurement, recomputed when it or [eqSettings] change. */
    val eqSuggestion: EqSuggestion? = null,
    val eqError: String? = null,
    /** True while the current measurement is being evaluated again with new analysis settings. */
    val reanalyzing: Boolean = false,
    /** One-off message for a snackbar. */
    val message: String? = null,
    /** Light or dark theme and wallpaper colours. */
    val appearance: Appearance = Appearance(),
) {
    val busy: Boolean get() = phase is Phase.Measuring || phase is Phase.Analyzing

    /** Devices and audio settings as every tool gets them. */
    val audioSetup: AudioSetup get() = AudioSetup(selectedOutput, selectedInput, audio.channel, audio.sampleRate, audio.micSource)
}

class MeasurementViewModel(application: Application) : AndroidViewModel(application), AppActions {

    companion object {
        /** Name of the frequency response tool, for "Copy settings from last run". */
        const val TOOL = "Frequency response"

        /** Files named in the message after an import; more are only counted. */
    }

    private val engine = AudioEngine(application)
    private val discovery = UpnpDiscovery(application)
    private var discoveryJob: Job? = null
    private val store = SettingsStore(application)
    private val repository = MeasurementRepository(application)
    private val databases = MeasurementDatabases.get(application)
    private val calibrationStore = CalibrationStore(application)
    private val lastSweepStore = LastSweepStore.get(application)
    private var job: Job? = null
    private val initialAudio = store.loadAudio().let { a -> a.copy(micSource = a.micSource.takeIf { it in engine.micSources } ?: MicSource.AUTO) }

    /** Deconvolved form of the current recording, so analysis changes don't redo the slow part. */
    private var prepared: PreparedMeasurement? = null

    private val _state = MutableStateFlow(
        UiState(
            form = SettingsForm.from(store.load()).copy(sampleRate = initialAudio.sampleRate),
            audio = initialAudio,
            micSources = engine.micSources,
            micSource = engine.micSourceLabel(initialAudio.micSource),
            visibleCurves = store.loadCurves() ?: Curves.DEFAULT_VISIBLE,
            eqSettings = store.loadEq(),
            calibration = calibrationStore.load(),
            appearance = store.loadAppearance(),
            live = LiveUiState(
                mode = store.loadLiveMode(),
                bpmMethod = store.loadBpmMethod(),
                tempo = store.loadTempoSettings(),
                settings = store.loadLiveSettings().copy(sampleRate = initialAudio.sampleRate),
                source = store.loadLiveSource(),
            ),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val audioManager = application.getSystemService(AudioManager::class.java)
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refreshDevices()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refreshDevices()
    }

    init {
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        refreshDevices()
        searchNetwork()
        viewModelScope.launch { databases.state.collect(::onDatabaseChanged) }
        viewModelScope.launch { lastSweepStore.last.collect { last -> _state.update { it.copy(lastSweep = last) } } }
        // Keep the EQ suggestion in step with the current measurement and the EQ settings.
        viewModelScope.launch {
            _state.map { it.current?.result to it.eqSettings }
                .distinctUntilChanged { a, b -> a.first === b.first && a.second == b.second }
                .collectLatest { (result, settings) ->
                    if (result == null) {
                        _state.update { it.copy(eqSuggestion = null, eqError = null) }
                        return@collectLatest
                    }
                    val outcome = withContext(Dispatchers.Default) {
                        runCatching { EqDesigner.design(result.frequencies, result.fundamentalDb, settings) }
                    }
                    _state.update {
                        it.copy(eqSuggestion = outcome.getOrNull(), eqError = outcome.exceptionOrNull()?.let { e -> e.message ?: e.javaClass.simpleName })
                    }
                }
        }
    }

    override fun updateEqSettings(settings: EqSettings) {
        if (settings.validate().isNotEmpty()) return
        _state.update { it.copy(eqSettings = settings) }
        store.saveEq(settings)
    }

    override fun updateAppearance(appearance: Appearance) {
        _state.update { it.copy(appearance = appearance) }
        store.saveAppearance(appearance)
    }

    override fun onCleared() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        stopPhoneCapture()
    }

    override fun selectPage(page: Page) {
        _state.update { it.copy(page = page) }
        if (page != Page.LIVE) {
            stopLive()
            // Don't keep capturing the phone's audio (and showing the capture notice) away from the live page.
            stopPhoneCapture()
        }
    }

    // ---- Devices and settings ----

    fun refreshDevices() {
        val inputs = DeviceSelection.visibleInputs(engine.inputDevices().map { it.toOption() })
        val recording = _state.value.audioSetup.recordingKey
        _state.update {
            val outputs = DeviceSelection.visibleOutputs(engine.outputDevices().map { o -> o.toOption() }, it.networkRenderers)
            it.copy(
                outputs = outputs,
                selectedOutput = DeviceSelection.chooseOutput(outputs, it.selectedOutput?.id, it.audio.outputKey),
                inputs = inputs,
                selectedInput = DeviceSelection.chooseInput(inputs, it.selectedInput?.id, it.audio.inputKey),
            )
        }
        if (liveVisible && recording != _state.value.audioSetup.recordingKey) restartLive()
    }

    override fun selectOutput(option: DeviceOption) {
        _state.update { it.copy(selectedOutput = option) }
        updateAudio(_state.value.audio.copy(outputKey = option.key))
    }

    override fun searchNetwork() {
        if (discoveryJob?.isActive == true) return
        _state.update { it.copy(networkSearching = true) }
        discoveryJob = viewModelScope.launch {
            val found = runCatching { discovery.search() }.getOrDefault(emptyList())
            _state.update { s ->
                // Keep the chosen renderer listed even if it didn't answer this time (it may be busy).
                val kept = s.selectedOutput?.renderer?.takeIf { r -> found.none { it.udn == r.udn } }
                s.copy(networkRenderers = found + listOfNotNull(kept), networkSearching = false)
            }
            refreshDevices()
        }
    }

    override fun selectInput(option: DeviceOption) {
        val old = _state.value.audioSetup.recordingKey
        _state.update { it.copy(selectedInput = option) }
        updateAudio(_state.value.audio.copy(inputKey = option.key))
        if (old != _state.value.audioSetup.recordingKey) restartLive()
    }

    override fun updateAudio(audio: AudioSettings) {
        val before = _state.value
        val micSource = audio.micSource.takeIf { it in engine.micSources } ?: MicSource.AUTO
        val a = audio.copy(sampleRate = audio.sampleRate.takeIf { it in AudioSettings.SAMPLE_RATES } ?: before.audio.sampleRate, micSource = micSource)
        _state.update {
            it.copy(
                audio = a,
                micSource = engine.micSourceLabel(a.micSource),
                live = it.live.copy(settings = it.live.settings.copy(sampleRate = a.sampleRate)),
            )
        }
        store.saveAudio(a)
        // The sweep's sample rate is the global one.
        if (before.form.sampleRate != a.sampleRate) updateForm(_state.value.form.copy(sampleRate = a.sampleRate))
        if (before.audio.sampleRate != a.sampleRate || before.audio.micSource != a.micSource) restartLive()
    }

    override fun updateForm(form: SettingsForm) {
        val parsed = form.parse()
        _state.update { it.copy(form = form, formErrors = parsed.errors) }
        parsed.settings?.let { store.save(it) }
    }

    override fun resetSettings() = updateForm(SettingsForm.from(AppSettings()).copy(sampleRate = _state.value.audio.sampleRate))

    // ---- Measuring ----

    override fun start() {
        if (_state.value.busy) return
        stopLive()
        val parsed = _state.value.form.parse()
        val appSettings = parsed.settings ?: run {
            _state.update { it.copy(phase = Phase.Failed(parsed.errors.joinToString("\n"))) }
            return
        }
        val audio = _state.value.audioSetup
        lastSweepStore.record(LastSweep.of(TOOL, appSettings.sweep))
        _state.update { it.copy(phase = Phase.Measuring(0.0)) }
        job = viewModelScope.launch {
            try {
                val analyzer = MeasurementAnalyzer(appSettings.sweep)
                val plan = analyzer.plan
                val signal = withContext(Dispatchers.Default) { plan.render() }
                val recording = engine.playAndRecord(
                    signal = signal,
                    sampleRate = appSettings.sweep.sampleRate,
                    recordSamples = plan.recordSamples,
                    channel = audio.channel,
                    output = audio.output,
                    input = audio.input,
                    micSource = audio.micSource,
                ) { p -> _state.update { it.copy(phase = Phase.Measuring(p)) } }
                _state.update { it.copy(phase = Phase.Analyzing(0.0)) }
                val (preparedMeasurement, result) = withContext(Dispatchers.Default) {
                    val p = analyzer.prepare(recording) { f -> _state.update { it.copy(phase = Phase.Analyzing(0.85 * f)) } }
                    p to calibrated(p.evaluate { f -> _state.update { it.copy(phase = Phase.Analyzing(0.85 + 0.15 * f)) } })
                }
                prepared = preparedMeasurement
                val now = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        phase = Phase.Idle,
                        current = CurrentMeasurement(result, defaultName(now), now, savedId = null, recording = recording),
                        page = Page.RESULTS,
                    )
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(phase = Phase.Idle) }
                throw e
            } catch (e: OutOfMemoryError) {
                _state.update { it.copy(phase = Phase.Failed("Not enough memory; use a shorter sweep or fewer averages.")) }
            } catch (e: Exception) {
                _state.update { it.copy(phase = Phase.Failed(e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    override fun cancel() {
        job?.cancel()
    }

    override fun dismissError() = _state.update { if (it.phase is Phase.Failed) it.copy(phase = Phase.Idle) else it }

    // ---- Results ----

    override fun toggleCurve(id: String) {
        val updated = _state.value.visibleCurves.let { if (id in it) it - id else it + id }
        _state.update { it.copy(visibleCurves = updated) }
        store.saveCurves(updated)
    }

    override fun messageShown() = _state.update { it.copy(message = null) }

    /** Saves the current measurement under [name], or renames it if it is already saved. */
    override fun saveCurrent(name: String, target: SaveTarget) {
        val current = _state.value.current ?: return
        val cleanName = name.trim().ifEmpty { current.name }
        launchIo("Could not save the measurement") {
            val message: String
            val entry = if (current.savedId == null) {
                val objectId = target.newObjectName?.let { databases.addObject(it) } ?: target.objectId
                repository.save(current.result, cleanName, current.createdAtMillis, current.recording, objectId).also { e ->
                    val db = databases.state.value.active
                    val obj = db?.records?.firstOrNull { it.id.toString() == e.id }?.let { db.objectName(it.objectId) }.orEmpty()
                    message = "Saved “${e.name}” in $obj"
                }
            } else {
                repository.rename(current.savedId, cleanName).also { message = "Renamed to “${it.name}”" }
            }
            // The analysis or another measurement may have come in between.
            fun CurrentMeasurement.saved() = if (createdAtMillis == current.createdAtMillis) copy(name = entry.name, savedId = entry.id) else this
            analysing = analysing?.saved()
            _state.update { it.copy(current = it.current?.saved(), message = message) }
            _state.value.current?.takeIf { it.savedId == entry.id && it.result !== current.result }?.let { updateSaved(entry.id, it) }
        }
    }

    override fun loadSaved(id: String) = launchIo("Could not open the measurement") {
        val doc = repository.load(id)
        val recording = runCatching { repository.loadRecording(id) }.getOrNull()
        show(doc, id, recording)
    }

    override fun renameSaved(id: String, name: String) = launchIo("Could not rename the measurement") {
        val entry = repository.rename(id, name.trim().ifEmpty { "Measurement" })
        _state.update { s ->
            val current = s.current?.takeIf { it.savedId == id }?.copy(name = entry.name)
            s.copy(current = current ?: s.current)
        }
        refreshLibrary()
    }

    override fun deleteSaved(id: String) = launchIo("Could not delete the measurement") {
        repository.delete(id)
        // A deleted measurement stays on screen, but is no longer saved.
        _state.update { s ->
            s.copy(
                current = s.current?.let { if (it.savedId == id) it.copy(savedId = null) else it },
                comparisons = s.comparisons.filter { it.id != id },
            )
        }
        refreshLibrary()
    }

    override fun averageSaved(ids: List<String>) = launchIo("Could not average the measurements") {
        if (ids.size < PositionAverage.MIN_POSITIONS) return@launchIo
        val docs = withContext(Dispatchers.IO) { ids.map { repository.load(it) } }
        val result = withContext(Dispatchers.Default) { PositionAverage.average(docs.map { it.result }) }
        val now = System.currentTimeMillis()
        val name = "Average of ${docs.size} positions"
        val entry = repository.save(result, name, now, null)
        show(MeasurementDocument(entry.name, now, result), entry.id, null)
        _state.update {
            it.copy(message = "Averaged ${docs.size} positions (levels aligned at 200 Hz – 2 kHz): " + docs.joinToString(", ") { d -> d.name })
        }
        refreshLibrary()
    }

    override fun compareSaved(ids: List<String>) = launchIo("Could not open the measurements to compare") {
        if (ids.isEmpty()) return@launchIo
        // Without an open measurement, the first ticked one is opened and the others are compared with it.
        if (_state.value.current == null) {
            val first = ids.first()
            val doc = withContext(Dispatchers.IO) { repository.load(first) }
            val recording = runCatching { repository.loadRecording(first) }.getOrNull()
            show(doc, first, recording)
        }
        val currentId = _state.value.current?.savedId
        val chosen = ids.filter { it != currentId }.take(Compare.MAX)
        val docs = withContext(Dispatchers.IO) { chosen.map { it to repository.load(it) } }
        val comparisons = docs.mapIndexed { i, (id, doc) -> Comparison(id, doc.name.ifBlank { defaultName(doc.createdAtMillis) }, doc.result, i) }
        _state.update { it.copy(comparisons = comparisons, page = Page.RESULTS) }
        if (ids.size > chosen.size + (if (currentId in ids) 1 else 0)) {
            _state.update { it.copy(message = "At most ${Compare.MAX} measurements can be compared at once.") }
        }
    }

    override fun removeComparison(id: String) = _state.update { s -> s.copy(comparisons = s.comparisons.filter { it.id != id }) }

    override fun alignComparisons(align: Boolean) = _state.update { it.copy(alignComparisons = align) }

    override fun importFiles(uris: List<Uri>) = launchIo("Could not import the files") {
        val leftOut = ArrayList<LeftOut>()
        val plan = withContext(Dispatchers.IO) {
            ImportPlan(uris.mapNotNull { uri ->
                val name = runCatching { displayNameWithExtension(uri) }.getOrNull() ?: uri.lastPathSegment.orEmpty()
                try {
                    ImportFile(uri, name, isWav(uri))
                } catch (e: Exception) {
                    leftOut += LeftOut(name, e.message ?: "it could not be read")
                    null
                }
            })
        }
        if (plan.measurements.isEmpty() && leftOut.isEmpty()) throw MeasurementFileException("Choose the measurement's CSV file (optionally together with its WAV file).")
        leftOut += plan.leftOut
        var first: SavedEntry? = null
        var count = 0
        var withoutRecording = 0
        // One after another: many recordings at once would not fit into memory.
        for (pair in plan.measurements) {
            try {
                val recording = pair.wav?.let { withContext(Dispatchers.IO) { read(it.source) } }
                val text = withContext(Dispatchers.IO) { read(pair.csv.source) }.toString(Charsets.UTF_8)
                val (entry, doc) = repository.import(text, pair.csv.baseName.ifBlank { "Imported measurement" }, recording)
                if (first == null) {
                    first = entry
                    // Right away: its id is only valid until another database is opened.
                    show(doc, entry.id, recording?.let { WavFile.read(it).samples })
                }
                count++
                if (recording == null) withoutRecording++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = e.message ?: e.javaClass.simpleName
                if (uris.size == 1) throw e
                leftOut += LeftOut(pair.csv.name, reason)
            }
        }
        if (first == null) throw MeasurementFileException(leftOut.joinToString(", "))
        val imported = when {
            count > 1 && withoutRecording > 0 -> "Imported $count measurements, $withoutRecording of them without recording"
            count > 1 -> "Imported $count measurements"
            withoutRecording > 0 -> "Imported “${first.name}” (without recording)"
            else -> "Imported “${first.name}”"
        }
        _state.update { it.copy(message = imported + if (leftOut.isEmpty()) "" else ". Left out: " + leftOut.joinToString(", ")) }
        refreshLibrary()
    }

    private fun read(uri: Uri): ByteArray = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw MeasurementFileException("The file could not be read.")

    private fun isWav(uri: Uri): Boolean = getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
        val head = ByteArray(4)
        var n = 0
        while (n < head.size) n += input.read(head, n, head.size - n).also { if (it <= 0) return@use false }
        String(head, Charsets.US_ASCII) == "RIFF"
    } ?: false

    /** The measurement [reanalyze] works on, kept in step with the database also while another one is shown. */
    private var analysing: CurrentMeasurement? = null

    private suspend fun updateSaved(id: String, m: CurrentMeasurement) =
        repository.update(id, MeasurementDocument(m.name, m.createdAtMillis, m.result), databaseFile ?: throw MissingRecordException())

    override fun reanalyze(analysis: AnalysisSettings, calibration: MicCalibration?) {
        val current = _state.value.current ?: return
        val recording = current.recording
        if (recording == null) {
            _state.update { it.copy(message = "This measurement has no stored recording, so it can't be analysed again.") }
            return
        }
        if (_state.value.reanalyzing) return
        _state.update { it.copy(reanalyzing = true) }
        analysing = current
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val p = prepared?.takeIf { it.recording === recording }
                        ?: MeasurementAnalyzer(current.result.settings).prepare(recording).also { prepared = it }
                    val evaluated = p.evaluate(analysis)
                    calibration?.apply(evaluated) ?: evaluated
                }
                // It may have been saved, renamed or deleted meanwhile, and another one opened.
                val updated = (analysing ?: current).copy(result = result)
                _state.update { s ->
                    val shown = s.current?.takeIf { it.recording === recording || it.savedId != null && it.savedId == updated.savedId }
                    s.copy(current = shown?.copy(result = result) ?: s.current, reanalyzing = false)
                }
                // A saved measurement keeps the new analysis; its recording is unchanged.
                updated.savedId?.let { updateSaved(it, updated) }
            } catch (e: CancellationException) {
                _state.update { it.copy(reanalyzing = false) }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(reanalyzing = false, message = "Could not analyse again: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                analysing = null
            }
        }
    }

    override fun loadCalibration(uri: Uri) = launchIo("Could not load the calibration file") {
        val app = getApplication<Application>()
        val name = displayNameWithExtension(uri) ?: "Calibration"
        val calibration = withContext(Dispatchers.IO) {
            val text = app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: throw MeasurementFileException("The file could not be read.")
            MicCalibration.parse(text, name).also { calibrationStore.save(it) }
        }
        _state.update {
            it.copy(
                calibration = calibration,
                message = "Loaded “${calibration.name}” (${calibration.size} points). It applies to new measurements; saved ones keep theirs.",
            )
        }
    }

    override fun clearCalibration() {
        calibrationStore.clear()
        _state.update { it.copy(calibration = null, message = "Microphone calibration removed.") }
    }

    /** Applies the loaded microphone calibration to a new recording. */
    private fun calibrated(result: MeasurementResult): MeasurementResult = _state.value.calibration?.apply(result) ?: result

    override fun exportCurrent(): ExportData? {
        val current = _state.value.current ?: return null
        val csv = repository.export(MeasurementDocument(current.name, current.createdAtMillis, current.result))
        val wav = current.recording?.let { WavFile.write(it, current.result.settings.sampleRate) }
        return ExportData(current.name, csv, wav)
    }

    // ---- Live analyzer ----

    private val _liveFrames = MutableStateFlow<LiveFrame?>(null)
    override val liveFrames: StateFlow<LiveFrame?> = _liveFrames.asStateFlow()
    private val _bpmFrames = MutableStateFlow<BpmFrame?>(null)
    override val bpmFrames: StateFlow<BpmFrame?> = _bpmFrames.asStateFlow()
    private var liveVisible = false
    private var liveJob: Job? = null
    private var liveStop: Job? = null
    private var waterfall: WaterfallHistory? = null
    private val resetPeaksRequested = AtomicBoolean(false)

    override fun setLiveVisible(visible: Boolean) {
        liveVisible = visible
        liveStop?.cancel()
        if (visible) {
            startLive()
        } else {
            // Turning the phone recreates the screen; the short delay keeps the input running through that.
            liveStop = viewModelScope.launch {
                delay(LIVE_STOP_DELAY_MS)
                stopLive()
            }
        }
    }

    override fun pauseLive(paused: Boolean) {
        _state.update { it.copy(live = it.live.copy(paused = paused)) }
        if (paused) stopLive() else startLive()
    }

    override fun resetLivePeaks() = resetPeaksRequested.set(true)

    override fun updateLiveSettings(requested: LiveSettings) {
        // The sample rate is global (see updateAudio).
        val settings = requested.copy(sampleRate = _state.value.audio.sampleRate)
        if (settings.validate().isNotEmpty()) return
        val old = _state.value.live.settings
        _state.update { it.copy(live = it.live.copy(settings = settings)) }
        store.saveLive(settings, _state.value.live.source)
        // Averaging and peak hold apply on the fly; everything else needs a new analyzer.
        if (old.copy(averaging = settings.averaging, peakHold = settings.peakHold) != settings) restartLive()
    }

    override fun selectLiveMode(mode: LiveMode) {
        if (mode == _state.value.live.mode) return
        _state.update { it.copy(live = it.live.copy(mode = mode)) }
        saveTempo()
        restartLive()
    }

    override fun selectBpmMethod(method: BpmMethod) {
        if (method == _state.value.live.bpmMethod) return
        _state.update { it.copy(live = it.live.copy(bpmMethod = method)) }
        saveTempo()
        // Tapping needs no audio: the input is released while the tap pad is shown.
        restartLive()
    }

    override fun updateTempoSettings(settings: TempoSettings) {
        _state.update { it.copy(live = it.live.copy(tempo = settings.normalized())) }
        saveTempo()
        // The running detector picks the new settings up itself (see runTempo).
    }

    private fun saveTempo() {
        val live = _state.value.live
        store.saveTempo(live.tempo, live.mode, live.bpmMethod)
    }

    private fun restartLive() {
        val job = liveJob
        liveJob = null
        viewModelScope.launch {
            job?.cancelAndJoin()
            startLive()
        }
    }

    /** True while this app ends the capture itself (leaving the page, switching to the microphone). */
    private var stoppingCapture = false

    @Suppress("unused") // Runs for the ViewModel's lifetime; declared after the state it uses.
    private val captureFollower = viewModelScope.launch { followPlaybackCapture() }

    override fun selectLiveSource(source: LiveSource) {
        if (source == LiveSource.PHONE || _state.value.live.source == source) return
        setLiveSource(source)
        stopPhoneCapture()
        restartLive()
    }

    override fun startPhoneCapture(resultCode: Int, data: Intent) {
        stopLive()
        setLiveSource(LiveSource.PHONE)
        PlaybackCapture.start(getApplication(), resultCode, data)
        // The analyzer starts when the service hands over the capture (see init).
    }

    override fun phoneCaptureDeclined() =
        _state.update { it.copy(message = "Phone audio needs the permission to capture what the phone plays.") }

    private fun setLiveSource(source: LiveSource) {
        _state.update { it.copy(live = it.live.copy(source = source, error = null)) }
        store.saveLive(_state.value.live.settings, source)
    }

    private fun stopPhoneCapture() {
        if (PlaybackCapture.projection.value == null) return
        stoppingCapture = true
        PlaybackCapture.stop(getApplication())
    }

    /** Follows the phone-audio capture: start analysing when it is granted, stop when it ends. */
    private suspend fun followPlaybackCapture() {
        var previous: MediaProjection? = null
        PlaybackCapture.projection.collect { projection ->
            val intended = stoppingCapture
            if (projection == null) stoppingCapture = false
            val ended = previous != null && projection == null
            previous = projection
            _state.update { it.copy(live = it.live.copy(phoneCaptureActive = projection != null)) }
            if (_state.value.live.source != LiveSource.PHONE) return@collect
            if (projection != null) {
                restartLive()
            } else {
                stopLive()
                if (ended && !intended) _state.update { it.copy(message = "Phone audio capture ended.") }
            }
        }
    }

    private fun stopLive() {
        liveJob?.cancel()
        liveJob = null
    }

    private fun startLive() {
        val s = _state.value
        if (!liveVisible || s.page != Page.LIVE || s.live.paused || s.busy || liveJob?.isActive == true) return
        val live = s.live
        if (live.mode == LiveMode.BPM && live.bpmMethod == BpmMethod.TAP) return
        val projection = PlaybackCapture.projection.value
        // Phone audio waits for the user to allow the capture (the page shows a button for it).
        if (live.source == LiveSource.PHONE && projection == null) return
        val calibration = if (live.source == LiveSource.MICROPHONE) s.calibration else null
        val input = s.selectedInput?.let { option -> engine.inputDevices().firstOrNull { it.id == option.id } }
        val history = waterfall?.takeIf { it.fits(live.settings) } ?: WaterfallHistory.create(live.settings).also { waterfall = it }
        liveJob = viewModelScope.launch {
            _state.update { it.copy(live = it.live.copy(running = true, error = null)) }
            try {
                withContext(Dispatchers.IO) {
                    when (live.mode) {
                        LiveMode.SPECTRUM -> runLive(live.settings, live.source, input, projection, calibration, history)
                        LiveMode.BPM -> runTempo(live.settings.sampleRate, live.source, input, projection)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(live = it.live.copy(error = e.message ?: e.javaClass.simpleName)) }
            } finally {
                // A newer input may have started while this one was still closing (settings opened and closed again).
                if (liveJob == null || liveJob === coroutineContext[Job]) _state.update { it.copy(live = it.live.copy(running = false)) }
            }
        }
    }

    private suspend fun runLive(
        settings: LiveSettings,
        source: LiveSource,
        input: AudioDeviceInfo?,
        projection: MediaProjection?,
        calibration: MicCalibration?,
        history: WaterfallHistory,
    ) {
        val analyzer = LiveSpectrumAnalyzer(settings, calibration)
        val thirds = OctaveBands.create(3)
        val octaves = OctaveBands.create(1)
        openLiveInput(settings.sampleRate, source, input, projection).use {
            val buffer = FloatArray(settings.sampleRate / 100)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = it.read(buffer)
                val tuning = _state.value.live.settings
                analyzer.averaging = tuning.averaging
                analyzer.peakHold = tuning.peakHold
                if (resetPeaksRequested.getAndSet(false)) analyzer.resetPeaks()
                val spectrum = analyzer.process(buffer, 0, n) ?: continue
                history.add(spectrum)
                _liveFrames.value = LiveFrame(
                    spectrum, history, settings, source, calibration?.name,
                    thirds = analyzer.bandLevels(spectrum, thirds),
                    octaves = analyzer.bandLevels(spectrum, octaves),
                )
            }
        }
    }

    private fun openLiveInput(sampleRate: Int, source: LiveSource, input: AudioDeviceInfo?, projection: MediaProjection?): LiveInput = when (source) {
        LiveSource.MICROPHONE -> engine.openLiveMic(sampleRate, input, _state.value.audio.micSource)
        LiveSource.PHONE -> if (projection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            engine.openPlaybackCapture(projection, sampleRate)
        } else {
            throw AudioException("Capturing phone audio needs Android 10 or newer.")
        }
    }

    /** The BPM counter's listen mode: onset envelope and autocorrelation, an estimate twice a second. */
    private suspend fun runTempo(sampleRate: Int, source: LiveSource, input: AudioDeviceInfo?, projection: MediaProjection?) {
        val detector = TempoDetector(sampleRate.toDouble(), _state.value.live.tempo)
        val smoother = TempoSmoother()
        val framesPerEstimate = (TEMPO_UPDATE_SECONDS * detector.envelopeRate).toInt()
        val graphFrames = (TEMPO_GRAPH_SECONDS * detector.envelopeRate).toInt()
        var nextEstimate = framesPerEstimate
        var bpm: Double? = null
        var confidence = 0.0
        var beats = _bpmFrames.value?.beats ?: 0
        _bpmFrames.value = null
        openLiveInput(sampleRate, source, input, projection).use {
            val buffer = FloatArray(sampleRate / 100)
            var block = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = it.read(buffer)
                val wanted = _state.value.live.tempo
                if (wanted != detector.settings) {
                    detector.settings = wanted
                    if (detector.framesProcessed == 0) {
                        // A new filter restarts the analysis.
                        smoother.reset()
                        bpm = null
                        confidence = 0.0
                        nextEstimate = framesPerEstimate
                    }
                }
                beats += detector.addSamples(buffer, 0, n)
                if (detector.framesProcessed >= nextEstimate) {
                    val estimate = detector.estimate()
                    confidence = estimate?.confidence ?: 0.0
                    bpm = smoother.add(estimate)
                    nextEstimate = detector.framesProcessed + framesPerEstimate
                }
                // The level and the graph update about 20 times a second.
                if (++block % 5 == 0) {
                    _bpmFrames.value = BpmFrame(
                        bpm = bpm,
                        confidence = confidence,
                        warmUp = detector.warmUp,
                        levelDb = detector.levelDb,
                        envelope = detector.recentEnvelope(graphFrames),
                        beats = beats,
                        source = source,
                    )
                }
            }
        }
    }

    private fun show(doc: MeasurementDocument, id: String, recording: FloatArray?) {
        prepared = null
        _state.update {
            it.copy(
                current = CurrentMeasurement(doc.result, doc.name.ifBlank { defaultName(doc.createdAtMillis) }, doc.createdAtMillis, id, recording),
                page = Page.RESULTS,
                // The opened measurement is no longer drawn as a comparison to itself.
                comparisons = it.comparisons.filter { c -> c.id != id },
            )
        }
    }

    private fun refreshLibrary() {
        _state.update { it.copy(library = repository.list()) }
    }

    /** Database file of the last update, to notice a switch to another database. */
    private var databaseFile: String? = null

    /**
     * Keeps the library, the open measurement and the comparisons in step with the database:
     * after a switch to another database (or a deletion there) the open measurement is no longer saved.
     */
    private fun onDatabaseChanged(db: DatabasesState) {
        val active = db.active ?: return
        val switched = databaseFile != null && databaseFile != active.fileName
        databaseFile = active.fileName
        val records = active.records.associateBy { it.id.toString() }
        fun CurrentMeasurement.following(): CurrentMeasurement {
            if (savedId == null) return this
            val saved = if (switched) null else records[savedId]
            return if (saved == null) copy(savedId = null) else copy(name = saved.name)
        }
        analysing = analysing?.following()
        _state.update { s ->
            s.copy(
                library = repository.list(db),
                database = active,
                current = s.current?.following(),
                comparisons = if (switched) emptyList() else s.comparisons.filter { it.id in records },
            )
        }
    }

    private fun launchIo(failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(message = "$failure: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    private fun displayNameWithExtension(uri: Uri): String? {
        val app = getApplication<Application>()
        return app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    private fun defaultName(millis: Long): String =
        "Measurement " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(millis))
}

private const val LIVE_STOP_DELAY_MS = 600L
private const val TEMPO_UPDATE_SECONDS = 0.5
private const val TEMPO_GRAPH_SECONDS = 2.0

private fun AudioDeviceInfo.toOption() = DeviceOption(id = id, type = type, name = productName?.toString().orEmpty().ifBlank { "Device $id" })
