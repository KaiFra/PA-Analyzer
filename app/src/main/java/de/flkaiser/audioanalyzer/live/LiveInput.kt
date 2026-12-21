package de.flkaiser.audioanalyzer.live

import de.flkaiser.audioanalyzer.dsp.BandLevels
import android.media.AudioRecord
import de.flkaiser.audioanalyzer.audio.AudioException
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.LiveSpectrum

/** Where the live analyzer listens. */
enum class LiveSource(val label: String) {
    MICROPHONE("Microphone"),

    /** What the phone plays (other apps' media audio), captured digitally. */
    PHONE("Phone audio"),
}

/** One update of the live analyzer for the UI. */
class LiveFrame(
    val spectrum: LiveSpectrum,
    val waterfall: WaterfallHistory,
    val settings: LiveSettings,
    val source: LiveSource,
    /** Name of the microphone calibration applied, null if none. */
    val calibration: String?,
    /** Energy per third-octave and octave band, for the RTA view. */
    val thirds: BandLevels? = null,
    val octaves: BandLevels? = null,
)

/** A started recording that delivers mono samples (−1..1). */
class LiveInput(private val record: AudioRecord, private val float: Boolean) : AutoCloseable {
    private var shorts: ShortArray? = null

    init {
        try {
            record.startRecording()
        } catch (e: IllegalStateException) {
            record.release()
            throw AudioException("The audio input could not be started.")
        }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            record.release()
            throw AudioException("The audio input could not be started. Is another app recording?")
        }
    }

    /** Blocks until samples arrive; returns how many were read into [buffer]. */
    fun read(buffer: FloatArray): Int {
        val n = if (float) {
            record.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
        } else {
            val s = shorts?.takeIf { it.size >= buffer.size } ?: ShortArray(buffer.size).also { shorts = it }
            val count = record.read(s, 0, buffer.size, AudioRecord.READ_BLOCKING)
            for (i in 0 until count) buffer[i] = s[i] / 32_768f
            count
        }
        if (n < 0) throw AudioException("Recording failed (error $n).")
        return n
    }

    override fun close() {
        runCatching { record.stop() }
        record.release()
    }
}

/** One update of the BPM counter's listen mode for the UI. */
class BpmFrame(
    /** Smoothed tempo, null until there is a confident estimate. */
    val bpm: Double?,
    /** Confidence of the latest estimate, 0..1. */
    val confidence: Double,
    /** 0..1: how much of the audio needed for the first estimate has arrived. */
    val warmUp: Double,
    /** Level of the filtered signal in dBFS. */
    val levelDb: Double,
    /** Onset envelope of the last two seconds (dB rises), oldest first. */
    val envelope: DoubleArray,
    /** Beats detected so far; the beat indicator flashes when it changes. */
    val beats: Int,
    val source: LiveSource,
)
