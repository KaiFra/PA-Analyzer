package de.flkaiser.audioanalyzer.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Time-domain filters for simulated systems in tests (RBJ cookbook biquads). */
object TestFilters {

    class Section(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        fun run(x: DoubleArray): DoubleArray {
            val y = DoubleArray(x.size)
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
            for (i in x.indices) {
                val v = b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                x2 = x1; x1 = x[i]; y2 = y1; y1 = v
                y[i] = v
            }
            return y
        }
    }

    private fun section(lowPass: Boolean, f: Double, fs: Double, q: Double): Section {
        val w = 2 * PI * f / fs
        val c = cos(w)
        val alpha = sin(w) / (2 * q)
        val a0 = 1 + alpha
        return if (lowPass) Section((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
        else Section((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
    }

    /** Linkwitz-Riley 4th order (two Butterworth sections): low and high pass sum flat and in phase. */
    fun lr4(lowPass: Boolean, f: Double, fs: Double): (DoubleArray) -> DoubleArray = { x ->
        val s = section(lowPass, f, fs, 1 / sqrt(2.0))
        s.run(s.run(x))
    }

    /** Linkwitz-Riley 2nd order: low and high pass need opposite polarity to sum flat. */
    fun lr2(lowPass: Boolean, f: Double, fs: Double): (DoubleArray) -> DoubleArray = { x ->
        section(lowPass, f, fs, 0.5).run(x)
    }

    fun delay(samples: Int): (DoubleArray) -> DoubleArray = { x -> DoubleArray(x.size) { if (it >= samples) x[it - samples] else 0.0 } }

    fun gain(g: Double): (DoubleArray) -> DoubleArray = { x -> DoubleArray(x.size) { x[it] * g } }

    infix fun ((DoubleArray) -> DoubleArray).then(next: (DoubleArray) -> DoubleArray): (DoubleArray) -> DoubleArray = { next(this(it)) }
}
