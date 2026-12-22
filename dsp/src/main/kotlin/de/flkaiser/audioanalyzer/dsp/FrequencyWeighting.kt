package de.flkaiser.audioanalyzer.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Frequency weightings of sound level meters (IEC 61672-1).
 *
 * The analog definitions have real poles at f1 = 20.6 Hz (double), f2 = 107.7 Hz, f3 = 737.9 Hz
 * and f4 = 12 194 Hz (double), with four (A) or two (C) zeros at 0 Hz. All weightings read 0 dB
 * at 1 kHz.
 */
enum class FrequencyWeighting(val label: String, val unit: String) {
    A("A", "dB(A)"),
    C("C", "dB(C)"),
    Z("Z", "dB(Z)"),
    ;

    /** Exact analog weighting at [frequencyHz], in dB (IEC 61672-1, equations E.6 and E.1). */
    fun analogDb(frequencyHz: Double): Double {
        if (this == Z) return 0.0
        if (frequencyHz <= 0.0) return Double.NEGATIVE_INFINITY
        return rawDb(frequencyHz) - rawDb(1000.0)
    }

    private fun rawDb(f: Double): Double {
        val f2 = f * f
        val c = when (this) {
            A -> F4 * F4 * f2 * f2 / ((f2 + F1 * F1) * sqrt((f2 + F2 * F2) * (f2 + F3 * F3)) * (f2 + F4 * F4))
            C -> F4 * F4 * f2 / ((f2 + F1 * F1) * (f2 + F4 * F4))
            Z -> 1.0
        }
        return 20.0 * log10(c)
    }

    /** Poles (Hz) of the analog filter and the number of zeros at 0 Hz. */
    internal val poles: DoubleArray
        get() = when (this) {
            A -> doubleArrayOf(F1, F1, F2, F3, F4, F4)
            C -> doubleArrayOf(F1, F1, F4, F4)
            Z -> DoubleArray(0)
        }

    internal val zerosAtDc: Int
        get() = when (this) {
            A -> 4
            C -> 2
            Z -> 0
        }

    /** A new digital filter for this weighting at [sampleRate]. */
    fun filter(sampleRate: Double): WeightingFilter = WeightingFilter(this, sampleRate)

    companion object {
        const val F1 = 20.598997
        const val F2 = 107.65265
        const val F3 = 737.86223
        const val F4 = 12194.217
    }
}

/**
 * Digital version of a [FrequencyWeighting]: a cascade of first-order sections from the
 * bilinear transform (without pre-warping, which would lift the 4 to 10 kHz range). Zeros at
 * 0 Hz map to z = 1, the remaining zeros at infinity to z = −1 (Nyquist). The gain is set so
 * 1 kHz reads exactly 0 dB. At 44.1 and 48 kHz the result is within 0.1 dB of the analog
 * weighting up to 5 kHz and within the IEC 61672-1 class 1 tolerances up to 16 kHz.
 *
 * Not thread-safe: one instance per stream.
 */
class WeightingFilter(val weighting: FrequencyWeighting, val sampleRate: Double) {

    /** Per section H(z) = (1 + b1 z⁻¹) / (1 + a1 z⁻¹), i.e. y[n] = x[n] + b1 x[n−1] − a1 y[n−1]. */
    private val b1: DoubleArray
    private val a1: DoubleArray
    private val x1: DoubleArray
    private val y1: DoubleArray
    private val gain: Double

    init {
        val poles = weighting.poles
        val n = poles.size
        b1 = DoubleArray(n) { if (it < weighting.zerosAtDc) -1.0 else 1.0 }
        a1 = DoubleArray(n) { i ->
            // Analog pole −w, mapped by the bilinear transform to z = (1 − w/2fs)/(1 + w/2fs).
            val k = PI * poles[i] / sampleRate
            -(1.0 - k) / (1.0 + k)
        }
        x1 = DoubleArray(n)
        y1 = DoubleArray(n)
        gain = if (n == 0) 1.0 else 1.0 / unnormalizedMagnitude(1000.0)
    }

    private fun unnormalizedMagnitude(frequencyHz: Double): Double {
        val w = 2.0 * PI * frequencyHz / sampleRate
        val c = cos(w)
        val s = sin(w)
        var magnitude = 1.0
        for (i in b1.indices) {
            // |1 + b1 e^-jw| / |1 + a1 e^-jw|
            val nr = 1.0 + b1[i] * c
            val ni = -b1[i] * s
            val dr = 1.0 + a1[i] * c
            val di = -a1[i] * s
            magnitude *= sqrt((nr * nr + ni * ni) / (dr * dr + di * di))
        }
        return magnitude
    }

    /** Magnitude response of the digital filter in dB. */
    fun responseDb(frequencyHz: Double): Double = 20.0 * log10(gain * unnormalizedMagnitude(frequencyHz))

    fun process(x: Double): Double {
        var v = x * gain
        for (i in b1.indices) {
            val y = v + b1[i] * x1[i] - a1[i] * y1[i]
            x1[i] = v
            y1[i] = y
            v = y
        }
        return v
    }

    fun reset() {
        x1.fill(0.0)
        y1.fill(0.0)
    }
}
