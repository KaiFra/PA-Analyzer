package de.flkaiser.audioanalyzer.tools.multitone

import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.audio.SilentMicrophoneException
import de.flkaiser.audioanalyzer.dsp.MeasurementException
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import de.flkaiser.audioanalyzer.dsp.MultitoneAnalyzer
import de.flkaiser.audioanalyzer.dsp.MultitonePlayback
import de.flkaiser.audioanalyzer.dsp.MultitoneResult
import de.flkaiser.audioanalyzer.dsp.MultitoneSettings
import de.flkaiser.audioanalyzer.dsp.MultitoneSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a multitone run is doing, for the progress line. */
enum class MultitoneStage(val label: String) {
    PREPARING("Preparing the signal"),
    PLAYING("Playing"),
    ANALYZING("Analysing"),
}

/** A finished run: the result and the raw recording (to store it or analyse it again). */
class MultitoneRun(val result: MultitoneResult, val recording: FloatArray, val sampleRate: Int, val createdAtMillis: Long)

/**
 * One multitone measurement from start to result, on the global audio setup. The tool uses it,
 * and anything that steps a parameter (e.g. the level) can call [run] once per step.
 */
class MultitoneRunner(private val engine: AudioEngine) {
    private var cached: MultitoneSignal? = null

    /** The signal for [settings]; building it takes a moment (phase optimisation), so the last one is kept. */
    suspend fun signal(settings: MultitoneSettings): MultitoneSignal = withContext(Dispatchers.Default) {
        cached?.takeIf { it.settings == settings } ?: MultitoneSignal(settings).also { cached = it }
    }

    /**
     * Plays the multitone of [settings] (sample rate and highest tone adapted to [audio]) and
     * analyses the recording. [calibration], if given, corrects the levels for the microphone.
     */
    suspend fun run(
        settings: MultitoneSettings,
        audio: AudioSetup,
        calibration: MicCalibration? = null,
        onProgress: (MultitoneStage, Double) -> Unit = { _, _ -> },
    ): MultitoneRun {
        val effective = settings.forRate(audio.sampleRate)
        effective.validate().firstOrNull()?.let { throw MeasurementException(it) }
        onProgress(MultitoneStage.PREPARING, 0.0)
        val signal = signal(effective)
        val playback = MultitonePlayback(signal)
        val created = System.currentTimeMillis()
        val recording = engine.playAndRecord(
            playback.render(), effective.sampleRate, playback.recordSamples,
            audio.channel, audio.output, audio.input, audio.micSource,
        ) { onProgress(MultitoneStage.PLAYING, it) }
        SilentMicrophoneException.check(recording)
        onProgress(MultitoneStage.ANALYZING, 0.0)
        val result = withContext(Dispatchers.Default) {
            MultitoneAnalyzer(signal).analyze(recording) { onProgress(MultitoneStage.ANALYZING, it) }
        }
        return MultitoneRun(calibration?.let { result.calibrated(it) } ?: result, recording, effective.sampleRate, created)
    }
}
