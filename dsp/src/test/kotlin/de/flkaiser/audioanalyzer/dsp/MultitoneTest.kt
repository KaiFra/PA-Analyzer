package de.flkaiser.audioanalyzer.dsp

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MultitoneTest {

    /** Short periods and few averages keep the tests fast. */
    private val settings = MultitoneSettings(periodSec = 0.7, averages = 3, levelDbfs = -18.0)

    /**
     * The microphone recording of a simulated speaker. The output plays with its own clock: one played
     * sample lasts [ratio] recorded samples (Bluetooth: 1 ± 1e-4). The tone is synthesised exactly
     * at the drifted times, then [system] (memoryless, so it commutes with the clock) and white noise.
     */
    private fun record(
        signal: MultitoneSignal,
        ratio: Double = 1.0,
        latencySec: Double = 0.18,
        noiseDbfs: Double = -110.0,
        seed: Long = 7,
        dropAt: Int = -1,
        dropSamples: Int = 0,
        system: (Double) -> Double = { it },
    ): FloatArray {
        val playback = MultitonePlayback(signal)
        val fs = signal.sampleRate.toDouble()
        val n = signal.periodSamples
        val size = playback.recordSamples
        val out = DoubleArray(size)
        val latency = latencySec * fs
        val fade = (MultitonePlayback.FADE_SEC * fs)
        // Rotating phasors per tone; the playback position advances by 1/ratio per recorded sample.
        val k = signal.bins.size
        val firstJ = kotlin.math.ceil(latency + playback.toneStart * ratio).toInt()
        val lastJ = kotlin.math.floor(latency + (playback.toneStart + playback.toneSamples - 1) * ratio).toInt().coerceAtMost(size - 1)
        val re = DoubleArray(k)
        val im = DoubleArray(k)
        val stepRe = DoubleArray(k)
        val stepIm = DoubleArray(k)
        fun reset(j: Int) {
            val t = (j - latency) / ratio - playback.toneStart
            for (i in 0 until k) {
                val phase = 2 * PI * signal.bins[i] * t / n + signal.phase(i)
                re[i] = cos(phase)
                im[i] = sin(phase)
                val step = 2 * PI * signal.bins[i] / (n * ratio)
                stepRe[i] = cos(step)
                stepIm[i] = sin(step)
            }
        }
        for (j in firstJ..lastJ) {
            if ((j - firstJ) % 4_096 == 0) reset(j)
            var x = 0.0
            for (i in 0 until k) {
                x += re[i]
                val r = re[i] * stepRe[i] - im[i] * stepIm[i]
                im[i] = re[i] * stepIm[i] + im[i] * stepRe[i]
                re[i] = r
            }
            val t = (j - latency) / ratio - playback.toneStart
            val gain = when {
                t < fade -> 0.5 * (1 - cos(PI * t / fade))
                t > playback.toneSamples - 1 - fade -> 0.5 * (1 - cos(PI * (playback.toneSamples - 1 - t) / fade))
                else -> 1.0
            }
            out[j] = system(x * signal.toneAmplitude * gain)
        }
        val random = Random(seed)
        val sigma = 10.0.pow(noiseDbfs / 20)
        val noisy = FloatArray(size) { (out[it] + sigma * random.nextGaussian()).coerceIn(-1.0, 1.0).toFloat() }
        if (dropSamples <= 0) return noisy
        // A dropout: a block of samples never arrives, everything after it comes early.
        return FloatArray(size) { i -> if (i < dropAt) noisy[i] else noisy.getOrElse(i + dropSamples) { 0f } }
    }

    @Test
    fun signalHasOddLogSpacedTonesAtTheRequestedLevel() {
        val signal = MultitoneSignal(settings)
        val bins = signal.bins
        assertTrue(bins.all { it % 2 == 1 }, "all tones on odd bins")
        assertTrue(bins.toList().zipWithNext().all { (a, b) -> b > a })
        assertEquals(20.0, signal.frequencies.first(), 1.0)
        assertTrue(signal.frequencies.last() <= 20_000.0 + settings.binHz)
        // About 6 tones per octave over 10 octaves; the bass loses a few to the bin grid.
        assertTrue(bins.size in 50..61, "${bins.size} tones")
        val rms = sqrt(signal.period.sumOf { it.toDouble() * it } / signal.period.size)
        assertEquals(-18.0, 20 * log10(rms), 0.01)
        val peak = signal.period.maxOf { abs(it) }.toDouble()
        assertEquals(signal.crestFactorDb, 20 * log10(peak / rms), 0.01)
        assertEquals(12.0, signal.crestFactorDb, 0.3)
        // Same settings, same signal.
        assertTrue(signal.period.contentEquals(MultitoneSignal(settings).period))
    }

    @Test
    fun crestFactorFollowsTheSettings() {
        val low = MultitoneSignal(settings.copy(crestFactorDb = 10.0))
        assertTrue(low.crestFactorDb <= 11.0, "lowest reached ${low.crestFactorDb} dB")
        val music = MultitoneSignal(settings.copy(crestFactorDb = 12.0))
        assertEquals(12.0, music.crestFactorDb, 0.3)
        val high = MultitoneSignal(settings.copy(crestFactorDb = 14.0))
        assertEquals(14.0, high.crestFactorDb, 0.7)
        assertTrue(low.crestFactorDb < music.crestFactorDb && music.crestFactorDb < high.crestFactorDb)
        // A crest factor that can't be reached never pushes the peaks over full scale.
        val loud = MultitoneSignal(settings.copy(crestFactorDb = 6.0, levelDbfs = -6.0))
        assertTrue(loud.period.maxOf { abs(it) } <= MultitoneSignal.PEAK_LIMIT + 1e-6)
        assertTrue(loud.levelDbfs < -6.0)
    }

    @Test
    fun bluetoothClockOffsetIsCorrectedSoALinearSystemShowsNoDistortion() {
        val signal = MultitoneSignal(settings)
        for (ppm in listOf(-180.0, 0.0, 95.0)) {
            // The output runs ppm fast: a played sample lasts 1 / (1 + ppm) recorded samples.
            val ratio = 1 / (1 + ppm * 1e-6)
            val recording = record(signal, ratio = ratio) { 0.5 * it }
            val r = MultitoneAnalyzer(signal).analyze(recording)
            assertEquals(ppm, r.clockPpm, 0.05, "clock offset")
            for (i in r.frequencies.indices) {
                assertEquals(-6.02, r.fundamentalDb[i], 0.05, "fundamental at ${r.frequencies[i]} Hz ($ppm ppm)")
            }
            val worst = r.relativeDistortionDb.filter { !it.isNaN() }.max()
            assertTrue(worst < -60, "leakage looks like distortion: $worst dB ($ppm ppm)")
            assertTrue(r.totalDistortionPercent < 0.05, "TMDR ${r.totalDistortionPercent} % ($ppm ppm)")
            // Only the note that there is no distortion above the noise.
            assertTrue(r.warnings.all { "noise floor" in it }, r.warnings.toString())
        }
    }

    @Test
    fun withoutClockCorrectionLeakageWouldReadAsDistortion() {
        // The reason for the correction: 100 ppm off and analysed as if the clocks matched.
        val signal = MultitoneSignal(settings)
        val n = signal.periodSamples
        val recording = record(signal, ratio = 1 / (1 + 100e-6))
        val onset = MultitoneAnalyzer(signal).findOnset(recording)
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (p in 0 until settings.averages) for (i in 0 until n) re[i] += recording[onset + (p + 1) * n + i].toDouble() / settings.averages
        Fft(n).forward(re, im)
        val power = DoubleArray(n / 2 + 1) { re[it] * re[it] + im[it] * im[it] }
        val lines = signal.bins.sumOf { power[it] }
        val between = (signal.bins.first()..signal.bins.last()).filter { it !in signal.bins }.sumOf { power[it] }
        assertTrue(100 * sqrt(between / lines) > 5.0, "uncorrected leakage only ${100 * sqrt(between / lines)} %")
    }

    @Test
    fun harmonicAndIntermodulationDistortionMatchTheTruth() {
        val signal = MultitoneSignal(settings)
        val a2 = 0.3
        val a3 = 0.6
        val system = { x: Double -> 0.8 * (x + a2 * x * x + a3 * x * x * x) }
        val r = MultitoneAnalyzer(signal).analyze(record(signal, ratio = 1 / (1 + 60e-6), noiseDbfs = -105.0, system = system))

        // Ground truth: the same nonlinearity on one exact period, no clock offset, no noise.
        val n = signal.periodSamples
        val re = DoubleArray(n) { system(signal.period[it].toDouble()) }
        val im = DoubleArray(n)
        Fft(n).forward(re, im)
        val reference = (signal.toneAmplitude * n / 2).pow(2)
        val power = DoubleArray(n / 2 + 1) { (re[it] * re[it] + im[it] * im[it]) / reference }
        val bins = signal.bins
        val excited = bins.toSet()
        fun band(lo: Int, hi: Int) = (lo + 1 until hi).filter { it !in excited }.sumOf { power[it] }
        var compared = 0
        for (i in 1 until bins.size - 1) {
            val truth = powerToDb(band(bins[i - 1], bins[i + 1]))
            if (truth - r.noiseDb[i] < 20) continue
            assertEquals(truth, r.distortionDb[i], 0.3, "distortion at ${r.frequencies[i]} Hz")
            compared++
        }
        assertTrue(compared > 40, "only $compared tones well above the noise")
        val truthTotal = 100 * sqrt(band(bins.first() - 1, bins.last() + 1) / bins.sumOf { power[it] })
        assertEquals(truthTotal, r.totalDistortionPercent, truthTotal * 0.02)
        assertTrue(r.totalDistortionPercent > 1.0, "TMDR ${r.totalDistortionPercent} %")
        assertTrue(r.noiseLimitPercent < r.totalDistortionPercent / 10)
        // The band version over the whole range agrees with the total.
        assertEquals(r.totalDistortionPercent, r.distortionPercent(0.0, 30_000.0), r.totalDistortionPercent * 0.1)
        assertTrue(r.distortionPercent(200.0, 2_000.0).isFinite())
    }

    @Test
    fun noiseFloorMatchesTheBackgroundNoise() {
        val signal = MultitoneSignal(settings)
        val noiseDbfs = -70.0
        val r = MultitoneAnalyzer(signal).analyze(record(signal, ratio = 1 / (1 - 40e-6), noiseDbfs = noiseDbfs))
        // White noise σ²: per bin N·σ² in one period, N·σ²/M in the average, relative to the line (a·N/2)².
        val n = signal.periodSamples
        val sigma2 = 10.0.pow(noiseDbfs / 10)
        val perBin = n * sigma2 / settings.averages / (signal.toneAmplitude * n / 2).pow(2)
        val deviations = (1 until signal.bins.size - 1).map { i ->
            val bins = (signal.bins[i - 1] + 1 until signal.bins[i + 1]).count { it != signal.bins[i] }
            r.noiseDb[i] - powerToDb(perBin * bins)
        }
        val median = deviations.sorted()[deviations.size / 2]
        assertEquals(0.0, median, 1.0, "noise floor vs expected")
        // With no distortion, what is measured between the tones is that same noise.
        val gaps = (1 until signal.bins.size - 1).map { r.distortionDb[it] - r.noiseDb[it] }.sorted()
        assertEquals(0.0, gaps[gaps.size / 2], 1.0)
        assertTrue(r.warnings.any { "noise floor" in it }, r.warnings.toString())
    }

    @Test
    fun silenceIsReportedInsteadOfAnalysed() {
        val signal = MultitoneSignal(settings)
        val random = Random(3)
        val silence = FloatArray(MultitonePlayback(signal).recordSamples) { (1e-3 * random.nextGaussian()).toFloat() }
        val e = assertFailsWith<MeasurementException> { MultitoneAnalyzer(signal).analyze(silence) }
        assertTrue("No test signal" in e.message.orEmpty())
    }

    @Test
    fun clippedMicrophoneIsFlagged() {
        val signal = MultitoneSignal(settings)
        val r = MultitoneAnalyzer(signal).analyze(record(signal) { 6.0 * it })
        assertTrue(r.warnings.any { "clipped" in it }, r.warnings.toString())
    }

    @Test
    fun dropoutIsFlagged() {
        val signal = MultitoneSignal(settings)
        val playback = MultitonePlayback(signal)
        val middle = playback.toneStart + (2.5 * signal.periodSamples).toInt()
        for (lost in listOf(40, 300)) {
            val recording = record(signal, dropAt = middle, dropSamples = lost)
            val outcome = runCatching { MultitoneAnalyzer(signal).analyze(recording) }
            outcome.onSuccess { r ->
                assertTrue(r.warnings.any { "changed between the periods" in it || "does not repeat" in it }, "$lost lost: ${r.warnings}")
            }
            outcome.onFailure { e -> assertTrue(e is MeasurementException && "drops out" in e.message.orEmpty(), "$lost lost: $e") }
        }
    }

    @Test
    fun fileRoundTrip() {
        val signal = MultitoneSignal(settings)
        val r = MultitoneAnalyzer(signal).analyze(record(signal, noiseDbfs = -80.0) { 0.7 * it + 0.1 * it * it })
        val text = MultitoneFile.write(MultitoneDocument("Top L, 1 m", 1_766_000_000_000L, r))
        assertTrue(MultitoneFile.isMultitone(text))
        assertTrue(!MultitoneFile.isMultitone("# Audio Analyzer measurement\n"))
        val back = MultitoneFile.read(text)
        assertEquals("Top L, 1 m", back.name)
        assertEquals(1_766_000_000_000L, back.createdAtMillis)
        assertEquals(r.settings, back.result.settings)
        assertEquals("Top L, 1 m" to 1_766_000_000_000L, MultitoneFile.readHeader(text))
        val b = back.result
        fun same(a: DoubleArray, c: DoubleArray) {
            assertEquals(a.size, c.size)
            for (i in a.indices) {
                if (a[i].isNaN()) assertTrue(c[i].isNaN()) else assertEquals(a[i], c[i], abs(a[i]) * 1e-4 + 1e-9)
            }
        }
        same(r.frequencies, b.frequencies)
        same(r.fundamentalDb, b.fundamentalDb)
        same(r.distortionDb, b.distortionDb)
        same(r.noiseDb, b.noiseDb)
        same(r.spectrumHz, b.spectrumHz)
        same(r.spectrumDb, b.spectrumDb)
        assertEquals(r.totalDistortionPercent, b.totalDistortionPercent, 1e-9)
        assertEquals(r.clockPpm, b.clockPpm, 1e-9)
        assertEquals(r.warnings, b.warnings)
    }

    @Test
    fun calibrationShiftsLevelsButNotTheRelativeDistortion() {
        val signal = MultitoneSignal(settings)
        val r = MultitoneAnalyzer(signal).analyze(record(signal, noiseDbfs = -90.0) { 0.7 * it + 0.1 * it * it })
        val cal = MicCalibration("UMIK-1", doubleArrayOf(10.0, 1_000.0, 20_000.0), doubleArrayOf(0.0, 2.0, 4.0))
        val c = r.calibrated(cal)
        assertEquals("UMIK-1", c.calibration)
        val i = r.frequencies.indices.minBy { abs(r.frequencies[it] - 1_000.0) }
        assertEquals(r.fundamentalDb[i] - cal.deviationAt(r.frequencies[i]), c.fundamentalDb[i], 1e-9)
        for (j in 1 until r.frequencies.size - 1) assertEquals(r.relativeDistortionDb[j], c.relativeDistortionDb[j], 1e-9)
    }

    @Test
    fun settingsAreValidated() {
        assertTrue(MultitoneSettings().validate().isEmpty())
        assertTrue(MultitoneSettings(endHz = 21_000.0, sampleRate = 48_000).validate().isNotEmpty())
        assertTrue(MultitoneSettings(levelDbfs = -6.0, crestFactorDb = 12.0).validate().isNotEmpty())
        assertEquals(65_536, MultitoneSettings(periodSec = 1.4).periodSamples)
        assertEquals(32_768, MultitoneSettings(periodSec = 0.7).periodSamples)
        assertEquals(131_072, MultitoneSettings(periodSec = 2.7).periodSamples)
        assertEquals(131_072, MultitoneSettings(periodSec = 1.4, sampleRate = 96_000).periodSamples)
        // Default: about 13 s in total.
        assertTrue(MultitoneSettings().durationSec in 11.0..15.0, "${MultitoneSettings().durationSec} s")
    }
}
