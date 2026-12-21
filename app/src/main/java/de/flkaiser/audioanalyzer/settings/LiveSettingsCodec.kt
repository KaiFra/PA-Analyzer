package de.flkaiser.audioanalyzer.settings

import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.PeakHold
import de.flkaiser.audioanalyzer.dsp.WindowFunction
import de.flkaiser.audioanalyzer.live.LiveSource

/** Stores the live analyzer's settings as key/value pairs ("live." keys); invalid values fall back to the defaults. */
object LiveSettingsCodec {

    /** The sample rate and microphone source are global now (see AudioSettingsCodec). */
    fun encode(s: LiveSettings, source: LiveSource): Map<String, String> = mapOf(
        "live.fftSize" to s.fftSize.toString(),
        "live.decimations" to s.decimations.toString(),
        "live.window" to s.window.name,
        "live.intervalMs" to s.intervalMs.toString(),
        "live.averaging" to s.averaging.toString(),
        "live.peakHold" to s.peakHold.name,
        "live.source" to source.name,
    )

    fun decodeSettings(values: Map<String, String>): LiveSettings {
        val d = LiveSettings()
        val s = LiveSettings(
            fftSize = values["live.fftSize"]?.toIntOrNull() ?: d.fftSize,
            decimations = values["live.decimations"]?.toIntOrNull() ?: d.decimations,
            window = WindowFunction.entries.firstOrNull { it.name == values["live.window"] } ?: d.window,
            intervalMs = values["live.intervalMs"]?.toIntOrNull() ?: d.intervalMs,
            averaging = values["live.averaging"]?.toDoubleOrNull() ?: d.averaging,
            peakHold = PeakHold.entries.firstOrNull { it.name == values["live.peakHold"] } ?: d.peakHold,
        )
        return if (s.validate().isEmpty()) s else d
    }

    fun decodeSource(values: Map<String, String>): LiveSource =
        LiveSource.entries.firstOrNull { it.name == values["live.source"] } ?: LiveSource.MICROPHONE
}
