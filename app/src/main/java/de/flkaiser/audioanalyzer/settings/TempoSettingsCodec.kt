package de.flkaiser.audioanalyzer.settings

import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.ui.BpmMethod
import de.flkaiser.audioanalyzer.ui.LiveMode

/** Stores the BPM counter's settings and the live page's mode as key/value pairs; invalid values fall back to the defaults. */
object TempoSettingsCodec {

    private const val OFF = "off"

    fun encode(s: TempoSettings, mode: LiveMode, method: BpmMethod): Map<String, String> = mapOf(
        "bpm.highPassHz" to (s.highPassHz?.toString() ?: OFF),
        "bpm.lowPassHz" to (s.lowPassHz?.toString() ?: OFF),
        "bpm.minBpm" to s.minBpm.toString(),
        "bpm.maxBpm" to s.maxBpm.toString(),
        "bpm.noiseGateDb" to s.noiseGateDb.toString(),
        "bpm.method" to method.name,
        "live.mode" to mode.name,
    )

    fun decodeSettings(values: Map<String, String>): TempoSettings {
        val d = TempoSettings()
        fun cutoff(key: String, default: Double?): Double? = when (val v = values[key]) {
            null -> default
            OFF -> null
            else -> v.toDoubleOrNull()?.takeIf { it.isFinite() } ?: default
        }
        fun number(key: String, default: Double) = values[key]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: default
        return TempoSettings(
            highPassHz = cutoff("bpm.highPassHz", d.highPassHz),
            lowPassHz = cutoff("bpm.lowPassHz", d.lowPassHz),
            minBpm = number("bpm.minBpm", d.minBpm),
            maxBpm = number("bpm.maxBpm", d.maxBpm),
            noiseGateDb = number("bpm.noiseGateDb", d.noiseGateDb),
        ).normalized()
    }

    fun decodeMode(values: Map<String, String>): LiveMode =
        LiveMode.entries.firstOrNull { it.name == values["live.mode"] } ?: LiveMode.SPECTRUM

    fun decodeMethod(values: Map<String, String>): BpmMethod =
        BpmMethod.entries.firstOrNull { it.name == values["bpm.method"] } ?: BpmMethod.LISTEN
}
