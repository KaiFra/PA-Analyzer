package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FrequencyWeightingTest {

    /** Exact mid-band frequency of the 1/3-octave band n bands above 1 kHz (base-10 system). */
    private fun exact(n: Int) = 1000.0 * 10.0.pow(n / 10.0)

    // IEC 61672-1 Table 3: band offset from 1 kHz to (A, C) in dB.
    private val table = mapOf(
        -15 to (-39.4 to -3.0), // 31.5 Hz
        -12 to (-26.2 to -0.8), // 63 Hz
        -9 to (-16.1 to -0.2), // 125 Hz
        -6 to (-8.6 to 0.0), // 250 Hz
        -3 to (-3.2 to 0.0), // 500 Hz
        0 to (0.0 to 0.0),
        3 to (1.2 to -0.2), // 2 kHz
        6 to (1.0 to -0.8), // 4 kHz
        9 to (-1.1 to -3.0), // 8 kHz
        12 to (-6.6 to -8.5), // 16 kHz
    )

    // Class 1 tolerance limits (+, −) at the same frequencies.
    private val tolerance = mapOf(
        -15 to (1.5 to 1.5), -12 to (1.0 to 1.0), -9 to (1.0 to 1.0), -6 to (1.0 to 1.0), -3 to (1.0 to 1.0),
        0 to (0.7 to 0.7), 3 to (1.0 to 1.0), 6 to (1.0 to 1.0), 9 to (1.5 to 2.5), 12 to (2.5 to 16.0),
    )

    @Test
    fun analogWeightingsMatchTheStandardTable() {
        for ((n, values) in table) {
            assertEquals(values.first, FrequencyWeighting.A.analogDb(exact(n)), 0.1, "A at ${exact(n)} Hz")
            assertEquals(values.second, FrequencyWeighting.C.analogDb(exact(n)), 0.1, "C at ${exact(n)} Hz")
            assertEquals(0.0, FrequencyWeighting.Z.analogDb(exact(n)), 0.0)
        }
    }

    @Test
    fun digitalFiltersReadZeroAtOneKilohertz() {
        for (rate in listOf(44_100.0, 48_000.0, 96_000.0)) {
            for (w in FrequencyWeighting.entries) assertEquals(0.0, w.filter(rate).responseDb(1000.0), 1e-9, "$w at $rate")
        }
    }

    @Test
    fun digitalFiltersStayWithinClassOneTolerances() {
        for (rate in listOf(44_100.0, 48_000.0)) {
            for (w in listOf(FrequencyWeighting.A, FrequencyWeighting.C)) {
                val filter = w.filter(rate)
                for ((n, tol) in tolerance) {
                    val f = exact(n)
                    val error = filter.responseDb(f) - w.analogDb(f)
                    assertTrue(error <= tol.first && error >= -tol.second, "$w at $f Hz, $rate: error $error dB")
                }
            }
        }
    }

    @Test
    fun digitalFilterIsAccurateInTheMidRange() {
        val a = FrequencyWeighting.A.filter(48_000.0)
        for (f in listOf(40.0, 100.0, 315.0, 3150.0, 5000.0)) {
            assertEquals(FrequencyWeighting.A.analogDb(f), a.responseDb(f), 0.1, "A at $f Hz")
        }
    }

    @Test
    fun filteredSineHasTheExpectedLevel() {
        val fs = 48_000.0
        for ((w, f) in listOf(FrequencyWeighting.A to 100.0, FrequencyWeighting.A to 4000.0, FrequencyWeighting.C to 50.0)) {
            val filter = w.filter(fs)
            var sum = 0.0
            val n = 96_000
            for (i in 0 until n) {
                val y = filter.process(sin(2 * PI * f * i / fs))
                if (i >= n / 2) sum += y * y
            }
            val rmsDb = 20 * log10(sqrt(sum / (n / 2)) * sqrt(2.0))
            assertEquals(filter.responseDb(f), rmsDb, 0.05, "$w at $f Hz")
        }
    }

    @Test
    fun resetClearsTheState() {
        val filter = FrequencyWeighting.A.filter(48_000.0)
        val first = DoubleArray(100) { filter.process(if (it == 0) 1.0 else 0.0) }
        filter.reset()
        val second = DoubleArray(100) { filter.process(if (it == 0) 1.0 else 0.0) }
        for (i in first.indices) assertEquals(first[i], second[i], 0.0)
    }

    @Test
    fun zWeightingPassesSamplesUnchanged() {
        val filter = FrequencyWeighting.Z.filter(48_000.0)
        for (x in listOf(0.3, -0.7, 1.0)) assertEquals(x, filter.process(x), 0.0)
    }
}
