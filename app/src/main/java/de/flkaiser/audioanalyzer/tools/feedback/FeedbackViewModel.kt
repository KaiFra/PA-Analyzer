package de.flkaiser.audioanalyzer.tools.feedback

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.data.saveToolRecord
import de.flkaiser.audioanalyzer.dsp.FeedbackRecords
import de.flkaiser.audioanalyzer.dsp.FeedbackCandidate
import de.flkaiser.audioanalyzer.dsp.FeedbackFinder
import de.flkaiser.audioanalyzer.dsp.FeedbackSettings
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.LiveSpectrumAnalyzer
import de.flkaiser.audioanalyzer.dsp.RingingFrequency
import de.flkaiser.audioanalyzer.dsp.WindowFunction
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.audio.LiveJob
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentLinkedQueue

data class FeedbackUiState(
    val settings: FeedbackSettings = FeedbackSettings(),
    val running: Boolean = false,
    val frequencies: DoubleArray = DoubleArray(0),
    val levelDb: DoubleArray = DoubleArray(0),
    val candidates: List<FeedbackCandidate> = emptyList(),
    val found: List<RingingFrequency> = emptyList(),
    /** The newest frequency that started ringing, for a highlight. */
    val latest: RingingFrequency? = null,
    val error: String? = null,
)

interface FeedbackActions {
    fun setVisible(visible: Boolean)
    fun updateSettings(settings: FeedbackSettings)
    fun clear()
    fun remove(frequencyHz: Double)

    /** Saves the result into the open database ([target] object). */
    fun save(name: String, target: SaveTarget)
}

/** Ringing out: the live spectrum through the [FeedbackFinder]. */
class FeedbackViewModel(application: Application) : AndroidViewModel(application), FeedbackActions {
    private val engine = AudioEngine(application)
    private val prefs = ToolPrefs(application)
    private val _state = MutableStateFlow(FeedbackUiState(settings = load()))
    val state: StateFlow<FeedbackUiState> = _state.asStateFlow()
    private val listening = LiveJob(viewModelScope)
    private var visible = false
    /** Input, sample rate and microphone processing from the global settings; a change restarts the microphone. */
    var audio = AudioSetup()
        set(value) {
            val restart = visible && value.recordingKey != field.recordingKey
            field = value
            if (restart) {
                listening.stop()
                start()
            }
        }
    private val finder = FeedbackFinder(_state.value.settings)
    /** Changes to the finder, applied on the audio thread (it is not thread-safe). */
    private val pending = ConcurrentLinkedQueue<(FeedbackFinder) -> Unit>()

    private fun load(): FeedbackSettings {
        val d = FeedbackSettings()
        return d.copy(
            prominenceDb = prefs.double("fb.prominence", d.prominenceDb),
            holdSec = prefs.double("fb.hold", d.holdSec),
            minLevelDb = prefs.double("fb.minLevel", d.minLevelDb),
            firstDepthDb = prefs.double("fb.depth", d.firstDepthDb),
            maxDepthDb = prefs.double("fb.maxDepth", d.maxDepthDb),
            notchQ = prefs.double("fb.q", d.notchQ),
        ).takeIf { it.validate().isEmpty() } ?: d
    }

    override fun updateSettings(settings: FeedbackSettings) {
        if (settings.validate().isNotEmpty()) return
        prefs.edit {
            put("fb.prominence", settings.prominenceDb)
            put("fb.hold", settings.holdSec)
            put("fb.minLevel", settings.minLevelDb)
            put("fb.depth", settings.firstDepthDb)
            put("fb.maxDepth", settings.maxDepthDb)
            put("fb.q", settings.notchQ)
        }
        _state.update { it.copy(settings = settings) }
        pending.add { it.settings = settings }
    }

    override fun clear() {
        pending.add { it.clear() }
        _state.update { it.copy(found = emptyList(), candidates = emptyList(), latest = null) }
        if (!listening.isActive) drain()
    }

    override fun save(name: String, target: SaveTarget) {
        val s = _state.value
        val record = FeedbackRecords.from(s.found, s.frequencies, s.levelDb, s.settings, name, System.currentTimeMillis())
        viewModelScope.launch { saveToolRecord(getApplication(), record, target) }
    }

    override fun remove(frequencyHz: Double) {
        pending.add { it.remove(frequencyHz) }
        _state.update { s -> s.copy(found = s.found.filterNot { FeedbackFinder.sameFrequency(it.frequencyHz, frequencyHz) }) }
        if (!listening.isActive) drain()
    }

    private fun drain() {
        while (true) (pending.poll() ?: return).invoke(finder)
    }

    override fun setVisible(visible: Boolean) {
        this.visible = visible
        if (visible) start() else listening.stop()
    }

    private fun start() {
        val audio = audio
        val input = audio.input(engine)
        listening.start(onEnd = { _state.update { it.copy(running = false) } }) {
            _state.update { it.copy(running = true, error = null) }
            try {
                withContext(Dispatchers.IO) { run(audio, input) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Replaced meanwhile (another microphone): its error is not the new recording's.
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private suspend fun run(audio: AudioSetup, input: android.media.AudioDeviceInfo?) {
        val settings = LiveSettings(
            sampleRate = audio.sampleRate, fftSize = 8_192, decimations = 2, window = WindowFunction.BLACKMAN_HARRIS, intervalMs = 50, averaging = 0.3,
        )
        val analyzer = LiveSpectrumAnalyzer(settings)
        engine.openLiveMic(settings.sampleRate, input, audio.micSource).use { mic ->
            val buffer = FloatArray(settings.sampleRate / 100)
            while (true) {
                val n = mic.read(buffer)
                // After the read: a stopped input must not touch the finder of the next one.
                currentCoroutineContext().ensureActive()
                drain()
                val spectrum = analyzer.process(buffer, 0, n) ?: continue
                val started = finder.process(spectrum)
                _state.update {
                    it.copy(
                        frequencies = spectrum.frequencies,
                        levelDb = spectrum.levelDb,
                        candidates = finder.candidates,
                        found = if (started.isEmpty() && finder.found.size == it.found.size) it.found else finder.found,
                        latest = started.lastOrNull() ?: it.latest,
                    )
                }
            }
        }
    }

    override fun onCleared() {
        listening.stop()
    }
}
