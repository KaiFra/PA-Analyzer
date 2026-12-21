package de.flkaiser.audioanalyzer.settings

import de.flkaiser.audioanalyzer.audio.MicSource
import de.flkaiser.audioanalyzer.audio.OutputChannel
import de.flkaiser.audioanalyzer.dsp.SweepSettings

/**
 * Audio settings that every tool uses: chosen once in the global settings and kept across restarts.
 * The devices themselves are only remembered by [outputKey] and [inputKey] (see DeviceOption.key),
 * because Android hands out new ids when a device reconnects.
 */
data class AudioSettings(
    val channel: OutputChannel = OutputChannel.BOTH,
    val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    val micSource: MicSource = MicSource.AUTO,
    /** The output chosen last, picked again when it shows up (also a network renderer). */
    val outputKey: String? = null,
    val inputKey: String? = null,
) {
    companion object {
        const val DEFAULT_SAMPLE_RATE = 48_000
        val SAMPLE_RATES: List<Int> = SweepSettings.SAMPLE_RATES
    }
}

/** Stores [AudioSettings] as key/value pairs ("audio." keys); takes over the values of older versions. */
object AudioSettingsCodec {

    fun encode(s: AudioSettings): Map<String, String> = buildMap {
        put("audio.channel", s.channel.name)
        put("audio.sampleRate", s.sampleRate.toString())
        put("audio.micSource", s.micSource.name)
        // An empty value clears a remembered device.
        put("audio.output", s.outputKey.orEmpty())
        put("audio.input", s.inputKey.orEmpty())
    }

    /**
     * Missing or unreadable values fall back to the defaults. Before the audio settings were global,
     * the channel and sample rate were stored with the sweep ("channel", "sampleRate") and the
     * microphone source with the live analyzer ("live.micSource"); those are taken over.
     */
    fun decode(values: Map<String, String>): AudioSettings {
        val d = AudioSettings()
        fun first(vararg keys: String) = keys.firstNotNullOfOrNull { values[it]?.trim()?.takeIf(String::isNotEmpty) }
        return AudioSettings(
            channel = OutputChannel.entries.firstOrNull { it.name == first("audio.channel", "channel") } ?: d.channel,
            sampleRate = first("audio.sampleRate", "sampleRate")?.toIntOrNull()?.takeIf { it in AudioSettings.SAMPLE_RATES } ?: d.sampleRate,
            micSource = MicSource.entries.firstOrNull { it.name == first("audio.micSource", "live.micSource") } ?: d.micSource,
            outputKey = first("audio.output"),
            inputKey = first("audio.input"),
        )
    }
}
