package de.flkaiser.audioanalyzer.dsp

import kotlin.math.min
import kotlin.math.sqrt

/** User-adjustable settings of the tempo (BPM) detection. */
data class TempoSettings(
    /** High-pass cutoff in Hz, or null when disabled. */
    val highPassHz: Double? = null,
    /** Low-pass cutoff in Hz, or null when disabled. Default: kick drum and bass, which carry the beat in most music. */
    val lowPassHz: Double? = 200.0,
    /** Tempo search range. Narrowing it avoids "half" or "double" tempo results. */
    val minBpm: Double = 60.0,
    val maxBpm: Double = 200.0,
    /** Signals quieter than this (dB full scale, after filtering) are ignored. */
    val noiseGateDb: Double = -60.0,
) {
    /**
     * A copy with every value inside its allowed range and a consistent order
     * (min below max, at least one octave of tempo range, high-pass below low-pass).
     */
    fun normalized(): TempoSettings {
        var hp = highPassHz?.coerceIn(HIGH_PASS_MIN, HIGH_PASS_MAX)
        var lp = lowPassHz?.coerceIn(LOW_PASS_MIN, LOW_PASS_MAX)
        if (hp != null && lp != null && hp >= lp) {
            // Keep at least half an octave of pass band.
            lp = min(LOW_PASS_MAX, hp * SQRT2)
            if (hp >= lp) hp = lp / SQRT2
        }
        var lo = minBpm.coerceIn(BPM_LIMIT_MIN, BPM_LIMIT_MAX)
        var hi = maxBpm.coerceIn(BPM_LIMIT_MIN, BPM_LIMIT_MAX)
        if (lo > hi) lo = hi.also { hi = lo }
        // The range must hold at least one octave, otherwise some tempos have no representation in it.
        if (hi < lo * 2) {
            hi = min(BPM_LIMIT_MAX, lo * 2)
            lo = hi / 2
        }
        return TempoSettings(hp, lp, lo, hi, noiseGateDb.coerceIn(NOISE_GATE_MIN, NOISE_GATE_MAX))
    }

    companion object {
        // Slider limits. A high-pass at its minimum or a low-pass at its maximum means "off" in the UI.
        const val HIGH_PASS_MIN = 20.0
        const val HIGH_PASS_MAX = 5_000.0
        const val LOW_PASS_MIN = 60.0
        const val LOW_PASS_MAX = 16_000.0
        const val BPM_LIMIT_MIN = 30.0
        const val BPM_LIMIT_MAX = 300.0
        const val NOISE_GATE_MIN = -90.0
        const val NOISE_GATE_MAX = -20.0
        private val SQRT2 = sqrt(2.0)
    }
}

/** Filter presets for typical sources. Tempo range and noise gate are kept. */
enum class TempoFilterPreset(val label: String, val highPassHz: Double?, val lowPassHz: Double?) {
    FULL_RANGE("Full range", null, null),
    KICK_BASS("Kick & bass", null, 200.0),
    SNARE("Snare & claps", 150.0, 3_000.0),
    HI_HATS("Hi-hats", 5_000.0, null),
    ;

    fun applyTo(settings: TempoSettings) = settings.copy(highPassHz = highPassHz, lowPassHz = lowPassHz)

    fun matches(settings: TempoSettings) = settings.highPassHz == highPassHz && settings.lowPassHz == lowPassHz

    companion object {
        fun of(settings: TempoSettings): TempoFilterPreset? = entries.firstOrNull { it.matches(settings) }
    }
}
