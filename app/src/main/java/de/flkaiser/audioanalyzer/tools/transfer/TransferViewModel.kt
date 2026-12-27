package de.flkaiser.audioanalyzer.tools.transfer

import android.app.Application
import android.media.projection.MediaProjection
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.data.saveToolRecord
import de.flkaiser.audioanalyzer.dsp.RecordText
import de.flkaiser.audioanalyzer.dsp.SetupEntry
import de.flkaiser.audioanalyzer.dsp.TransferRecords
import de.flkaiser.audioanalyzer.audio.AudioException
import de.flkaiser.audioanalyzer.dsp.DelayEstimate
import de.flkaiser.audioanalyzer.dsp.LiveTransferFunction
import de.flkaiser.audioanalyzer.dsp.TransferEstimate
import de.flkaiser.audioanalyzer.live.PlaybackCapture
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.audio.LiveJob
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TransferSettings(
    val fftSize: Int = 16_384,
    val averaging: Double = 0.9,
    /** Smoothing as 1/n octave. */
    val smoothing: Int = 6,
    val minCoherence: Double = TransferEstimate.MIN_COHERENCE,
) {
    companion object {
        val FFT_SIZES = listOf(8_192, 16_384, 32_768)
        val SMOOTHINGS = listOf(3, 6, 12, 24)
    }
}

data class TransferUiState(
    val settings: TransferSettings = TransferSettings(),
    val running: Boolean = false,
    /** The phone-audio capture is granted (Android 10+). */
    val captureActive: Boolean = false,
    val searchingDelay: Boolean = false,
    val delay: DelayEstimate? = null,
    val estimate: TransferEstimate? = null,
    val error: String? = null,
)

interface TransferActions {
    fun setVisible(visible: Boolean)
    fun updateSettings(settings: TransferSettings)
    /** Searches the delay again (e.g. after moving the microphone) and restarts the average. */
    fun findDelay()
    fun resetAverage()

    /** Saves the current average (magnitude, phase, coherence, delay) into the open database ([target] object). */
    fun save(name: String, target: SaveTarget)
}

/** Live transfer function: what the phone sends to the speaker against what the microphone hears. */
class TransferViewModel(application: Application) : AndroidViewModel(application), TransferActions {
    private val engine = AudioEngine(application)
    private val prefs = ToolPrefs(application)
    private val _state = MutableStateFlow(TransferUiState(settings = load()))
    val state: StateFlow<TransferUiState> = _state.asStateFlow()
    private val listening = LiveJob(viewModelScope)
    private var visible = false
    /** Input, sample rate and microphone processing from the global settings; a change restarts the microphone. */
    var audio = AudioSetup()
        set(value) {
            val restart = visible && value.recordingKey != field.recordingKey
            field = value
            if (restart) {
                listening.stop()
                PlaybackCapture.projection.value?.let { start(it) }
            }
        }
    private val lock = Any()
    private var tf: LiveTransferFunction? = null
    @Volatile private var delayRequested = true
    @Volatile private var resetRequested = false

    init {
        viewModelScope.launch {
            PlaybackCapture.projection.collect { p ->
                _state.update { it.copy(captureActive = p != null) }
                listening.stop()
                if (visible && p != null) start(p)
            }
        }
    }

    private fun load() = TransferSettings(
        fftSize = prefs.int("tf.fft", 16_384).takeIf { it in TransferSettings.FFT_SIZES } ?: 16_384,
        averaging = prefs.double("tf.avg", 0.9),
        smoothing = prefs.int("tf.smooth", 6).takeIf { it in TransferSettings.SMOOTHINGS } ?: 6,
    )

    override fun updateSettings(settings: TransferSettings) {
        val restart = settings.fftSize != _state.value.settings.fftSize || settings.smoothing != _state.value.settings.smoothing
        prefs.edit {
            put("tf.fft", settings.fftSize)
            put("tf.avg", settings.averaging)
            put("tf.smooth", settings.smoothing)
        }
        _state.update { it.copy(settings = settings) }
        synchronized(lock) { tf?.averaging = settings.averaging }
        if (restart && listening.isActive) {
            listening.stop()
            PlaybackCapture.projection.value?.let { start(it) }
        }
    }

    override fun findDelay() {
        delayRequested = true
    }

    override fun save(name: String, target: SaveTarget) {
        val estimate = _state.value.estimate ?: return
        val s = _state.value.settings
        val setup = listOf(
            SetupEntry("Signal", "phone audio against the microphone"),
            SetupEntry("FFT size", "${s.fftSize} points"),
            SetupEntry("Averaging", RecordText.num(s.averaging, 2)),
            SetupEntry("Smoothing", "1/${s.smoothing} octave"),
            SetupEntry("Sample rate", "${audio.sampleRate} Hz"),
        )
        val record = TransferRecords.from(estimate, s.minCoherence, name, System.currentTimeMillis(), setup)
        viewModelScope.launch { saveToolRecord(getApplication(), record, target) }
    }

    override fun resetAverage() {
        resetRequested = true
    }

    override fun setVisible(visible: Boolean) {
        this.visible = visible
        val p = PlaybackCapture.projection.value
        if (visible && p != null) start(p) else listening.stop()
    }

    private fun start(projection: MediaProjection) {
        if (listening.isActive) return
        val s = _state.value.settings
        val audio = audio
        val input = audio.input(engine)
        delayRequested = true
        listening.start(onEnd = { _state.update { it.copy(running = false, searchingDelay = false) } }) {
            _state.update { it.copy(running = true, error = null, estimate = null, delay = null) }
            try {
                withContext(Dispatchers.IO) { run(projection, audio, input, s) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Replaced meanwhile (another microphone): its error is not the new recording's.
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private suspend fun run(projection: MediaProjection, audio: AudioSetup, input: android.media.AudioDeviceInfo?, s: TransferSettings) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw AudioException("Capturing phone audio needs Android 10 or newer.")
        val rate = audio.sampleRate
        val transfer = LiveTransferFunction(rate, s.fftSize, s.averaging, s.smoothing)
        synchronized(lock) { tf = transfer }
        engine.openPlaybackCapture(projection, rate).use { phone ->
            engine.openLiveMic(rate, input, audio.micSource).use { mic ->
                coroutineScope {
                    launch(Dispatchers.IO) {
                        val buffer = FloatArray(rate / 100)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = phone.read(buffer)
                            synchronized(lock) { transfer.addReference(buffer, 0, n) }
                        }
                    }
                    val buffer = FloatArray(rate / 100)
                    var collected = 0
                    var lastUpdate = 0L
                    while (true) {
                        val n = mic.read(buffer)
                        // After the read: a stopped input must not answer the next one's search for the delay.
                        currentCoroutineContext().ensureActive()
                        collected += n
                        val updated = synchronized(lock) {
                            if (resetRequested) {
                                resetRequested = false
                                transfer.reset()
                            }
                            transfer.addMeasurement(buffer, 0, n)
                        }
                        if (delayRequested && collected >= DELAY_AUDIO_SEC * rate) {
                            _state.update { it.copy(searchingDelay = true) }
                            val found = synchronized(lock) { transfer.findDelay(DELAY_AUDIO_SEC - 1.0) }
                            currentCoroutineContext().ensureActive() // the search takes a while
                            if (found != null) {
                                delayRequested = false
                                collected = 0
                                _state.update { it.copy(searchingDelay = false, delay = found) }
                            }
                        }
                        val now = System.currentTimeMillis()
                        if (updated && now - lastUpdate > UPDATE_MS) {
                            lastUpdate = now
                            val e = synchronized(lock) { transfer.estimate() }
                            _state.update { it.copy(estimate = e) }
                        }
                    }
                }
            }
        }
    }

    override fun onCleared() {
        listening.stop()
    }

    companion object {
        const val DELAY_AUDIO_SEC = 4.0
        const val UPDATE_MS = 200L
    }
}
