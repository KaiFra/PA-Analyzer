package de.flkaiser.audioanalyzer.dsp

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Synthetic test signals for the tempo detector. */
internal object TempoSignals {

    /**
     * A drum-like pattern: a decaying low "kick" on every beat, optionally a high "hi-hat" on
     * the off-beats, plus white noise.
     */
    fun drumLoop(
        bpm: Double,
        seconds: Double,
        sampleRate: Double = 44_100.0,
        kickHz: Double = 60.0,
        kickLevel: Double = 0.8,
        hatLevel: Double = 0.0,
        noiseLevel: Double = 0.02,
        offBeatHatsPerBeat: Double = 2.0,
        seed: Int = 1,
    ): DoubleArray {
        val random = Random(seed)
        val beat = 60 / bpm
        return DoubleArray((seconds * sampleRate).roundToInt()) { i ->
            val t = i / sampleRate
            val sinceBeat = t % beat
            var v = kickLevel * exp(-sinceBeat * 25) * sin(2 * PI * kickHz * sinceBeat)
            if (hatLevel > 0) {
                val hatPeriod = beat / offBeatHatsPerBeat
                val sinceHat = (t + hatPeriod / 2) % hatPeriod
                v += hatLevel * exp(-sinceHat * 80) * (random.nextDouble() * 2 - 1)
            }
            v + noiseLevel * (random.nextDouble() * 2 - 1)
        }
    }

    fun sine(hz: Double, seconds: Double, sampleRate: Double = 44_100.0, amplitude: Double = 0.5) =
        DoubleArray((seconds * sampleRate).roundToInt()) { amplitude * sin(2 * PI * hz * it / sampleRate) }

    fun whiteNoise(seconds: Double, sampleRate: Double = 44_100.0, amplitude: Double = 0.3, seed: Int = 7): DoubleArray {
        val random = Random(seed)
        return DoubleArray((seconds * sampleRate).roundToInt()) { amplitude * (random.nextDouble() * 2 - 1) }
    }

    fun rms(samples: DoubleArray, skip: Int = 0): Double {
        var sum = 0.0
        for (i in skip until samples.size) sum += samples[i] * samples[i]
        return sqrt(sum / (samples.size - skip))
    }
}
