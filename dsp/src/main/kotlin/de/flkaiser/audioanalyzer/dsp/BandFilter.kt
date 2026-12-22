package de.flkaiser.audioanalyzer.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Band-pass made of a 4th-order Butterworth high-pass followed by a 4th-order Butterworth
 * low-pass (24 dB/octave on both sides), as two cascaded biquads per side. A cutoff of null
 * disables that side of the band.
 */
class BandFilter(val sampleRate: Double, highPassHz: Double?, lowPassHz: Double?) {

    private val sections: List<Section> = buildList {
        if (highPassHz != null) for (q in BUTTERWORTH4_Q) add(Section.highPass(sampleRate, highPassHz, q))
        if (lowPassHz != null) for (q in BUTTERWORTH4_Q) add(Section.lowPass(sampleRate, lowPassHz, q))
    }

    /** Filters [count] samples of [samples] from [offset] in place. */
    fun processInPlace(samples: DoubleArray, offset: Int = 0, count: Int = samples.size - offset) {
        for (section in sections) {
            for (i in offset until offset + count) samples[i] = section.process(samples[i])
        }
    }

    /** Linear gain of the whole filter at [frequency] Hz. */
    fun magnitudeAt(frequency: Double): Double = sections.fold(1.0) { gain, s -> gain * s.magnitudeAt(sampleRate, frequency) }

    fun reset() = sections.forEach { it.reset() }

    /** A second-order IIR section (direct form I), designed with the formulas of the "Audio EQ Cookbook". */
    internal class Section(private val b0: Double, private val b1: Double, private val b2: Double, private val a1: Double, private val a2: Double) {
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }

        fun magnitudeAt(sampleRate: Double, frequency: Double): Double {
            val w = 2 * PI * frequency / sampleRate
            val numRe = b0 + b1 * cos(w) + b2 * cos(2 * w)
            val numIm = -b1 * sin(w) - b2 * sin(2 * w)
            val denRe = 1 + a1 * cos(w) + a2 * cos(2 * w)
            val denIm = -a1 * sin(w) - a2 * sin(2 * w)
            return sqrt((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm))
        }

        fun reset() {
            x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        }

        companion object {
            fun lowPass(sampleRate: Double, cutoff: Double, q: Double = SQRT1_2): Section {
                val w = omega(sampleRate, cutoff)
                val alpha = sin(w) / (2 * q)
                val c = cos(w)
                val a0 = 1 + alpha
                return Section((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
            }

            fun highPass(sampleRate: Double, cutoff: Double, q: Double = SQRT1_2): Section {
                val w = omega(sampleRate, cutoff)
                val alpha = sin(w) / (2 * q)
                val c = cos(w)
                val a0 = 1 + alpha
                return Section((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
            }

            /** Keeps the cutoff strictly inside (0, Nyquist) so the design stays stable. */
            private fun omega(sampleRate: Double, cutoff: Double): Double {
                val f = cutoff.coerceIn(1.0, sampleRate / 2 * 0.99)
                return 2 * PI * f / sampleRate
            }

            private val SQRT1_2 = sqrt(0.5)
        }
    }

    private companion object {
        /** Q values of the two sections of a 4th-order Butterworth filter. */
        val BUTTERWORTH4_Q = doubleArrayOf(0.5411961001461970, 1.3065629648763766)
    }
}
