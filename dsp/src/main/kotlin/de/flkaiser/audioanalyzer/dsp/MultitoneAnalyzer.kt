package de.flkaiser.audioanalyzer.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Result of a multitone measurement. All levels are in dB re full-scale out / full-scale in,
 * like the frequency response of the sweep: the fundamental is the transfer function at each
 * tone; distortion and noise are band levels on the same scale, so the distance between the
 * fundamental and the distortion curve is the relative distortion.
 */
class MultitoneResult(
    val settings: MultitoneSettings,
    /** Frequencies of the tones. */
    val frequencies: DoubleArray,
    /** Level of each excited line relative to the line played (transfer function magnitude). */
    val fundamentalDb: DoubleArray,
    /**
     * Multitone distortion: power of all unexcited bins between the neighbouring tones
     * (harmonics and intermodulation of all orders, plus noise). NaN for the first and last tone.
     */
    val distortionDb: DoubleArray,
    /** The noise floor summed over the same bins, from the silence before the tone. NaN where unknown. */
    val noiseDb: DoubleArray,
    /** Spectrum between the tones: the highest unexcited bin in each step of [spectrumHz]. */
    val spectrumHz: DoubleArray,
    val spectrumDb: DoubleArray,
    val noiseSpectrumDb: DoubleArray,
    /** Total multitone distortion ratio: all distortion between the lowest and highest tone over all tones, in percent. */
    val totalDistortionPercent: Double,
    /** What the total ratio would read if there were only the noise floor: the lowest distortion this measurement can show. */
    val noiseLimitPercent: Double,
    /** How much faster the output's clock ran than the microphone's, in ppm (corrected before the analysis; negative = slower). */
    val clockPpm: Double,
    val crestFactorDb: Double,
    /** RMS level of the signal played. */
    val levelDbfs: Double,
    val inputPeakDbfs: Double,
    val warnings: List<String>,
    /** Name of the microphone calibration applied, null if none. */
    val calibration: String? = null,
    /**
     * The tones relative to everything that changed from period to period (noise, dropouts, a wandering
     * clock), dB. Known for a fresh measurement only, NaN from a file; so is [excessNoiseDb].
     */
    val steadinessDb: Double = Double.NaN,
    /** How much more changed from period to period than the silence before the tone explains, dB. */
    val excessNoiseDb: Double = Double.NaN,
) {
    /** Distortion relative to the fundamental at each tone, in dB. */
    val relativeDistortionDb: DoubleArray by lazy { DoubleArray(frequencies.size) { distortionDb[it] - fundamentalDb[it] } }

    /** Noise floor relative to the fundamental: where the relative distortion can't go lower. */
    val relativeNoiseDb: DoubleArray by lazy { DoubleArray(frequencies.size) { noiseDb[it] - fundamentalDb[it] } }

    /** Relative distortion in percent. */
    val relativeDistortionPercent: DoubleArray get() = DoubleArray(frequencies.size) { relativeDistortionDb[it].let { d -> if (d.isNaN()) d else dbToPercent(d) } }

    /**
     * Total distortion of the tones between [fromHz] and [toHz], in percent: distortion power over
     * fundamental power. Each bin between two tones belongs to the bands of both, so the band
     * sums count it twice; over the whole range this matches [totalDistortionPercent] closely.
     */
    fun distortionPercent(fromHz: Double, toHz: Double): Double {
        var distortion = 0.0
        var fundamental = 0.0
        for (i in frequencies.indices) {
            if (frequencies[i] < fromHz || frequencies[i] > toHz || distortionDb[i].isNaN()) continue
            distortion += 10.0.pow(distortionDb[i] / 10) / 2
            fundamental += 10.0.pow(fundamentalDb[i] / 10)
        }
        return if (fundamental > 0) 100 * sqrt(distortion / fundamental) else Double.NaN
    }

    /** Where the relative distortion is at least [MARGIN_DB] above the noise floor, so it is distortion and not noise. */
    fun aboveNoise(i: Int): Boolean = noiseDb[i].isNaN() || distortionDb[i] - noiseDb[i] >= MARGIN_DB

    /** The part of [totalDistortionPercent] that lies around tones where it is clearly above the noise ([aboveNoise]). */
    fun distortionAboveNoisePercent(): Double {
        val clear = frequencies.indices.filter { !distortionDb[it].isNaN() && aboveNoise(it) }
        // Each bin between two tones belongs to the bands of both.
        val distortion = clear.sumOf { 10.0.pow(distortionDb[it] / 10) / 2 }
        return 100 * sqrt(distortion / fundamentalDb.sumOf { 10.0.pow(it / 10) })
    }

    /**
     * Corrects the levels by the microphone's deviation. Distortion and noise around a tone lie
     * within two tone spacings of it, so the deviation at the tone stands for them; relative
     * distortion doesn't change.
     */
    fun calibrated(c: MicCalibration): MultitoneResult {
        val atTone = DoubleArray(frequencies.size) { c.deviationAt(frequencies[it]) }
        return MultitoneResult(
            settings, frequencies,
            DoubleArray(frequencies.size) { fundamentalDb[it] - atTone[it] },
            DoubleArray(frequencies.size) { distortionDb[it] - atTone[it] },
            DoubleArray(frequencies.size) { noiseDb[it] - atTone[it] },
            spectrumHz,
            DoubleArray(spectrumHz.size) { spectrumDb[it] - c.deviationAt(spectrumHz[it]) },
            DoubleArray(spectrumHz.size) { noiseSpectrumDb[it] - c.deviationAt(spectrumHz[it]) },
            totalDistortionPercent, noiseLimitPercent, clockPpm, crestFactorDb, levelDbfs, inputPeakDbfs, warnings,
            calibration = c.name,
            steadinessDb = steadinessDb,
            excessNoiseDb = excessNoiseDb,
        )
    }

    companion object {
        /** Distortion closer than this to the noise floor is mostly noise. */
        const val MARGIN_DB = 6.0
    }
}

/**
 * Evaluates the recording of a [MultitonePlayback].
 *
 * 1. Finds where the tone starts (envelope) and skips the first period, so the analysis sees the
 *    steady state.
 * 2. Measures the clock offset between output and microphone. Bluetooth and network renderers play
 *    with their own clock, so a period arrives as N·(1 + ε) samples instead of N; uncorrected, the
 *    tones would fall between the FFT bins and their leakage would read as distortion. ε comes from
 *    the cross-correlation of the first and last period (to a fraction of a sample) and is refined
 *    with the phase drift of every tone from period to period. The recording is then resampled
 *    (windowed sinc) so that each period is exactly N samples again.
 * 3. Averages the periods (synchronous averaging: the periodic signal stays, noise drops by
 *    10·log10(M) dB) and takes one FFT of N points with no window: the excited lines are the
 *    fundamental, all other bins are distortion and noise.
 * 4. Measures the noise floor the same way in the silence before the tone.
 */
class MultitoneAnalyzer(private val signal: MultitoneSignal) {
    private val s = signal.settings
    private val n = signal.periodSamples
    private val m = s.averages
    private val fs = s.sampleRate.toDouble()
    private val bins = signal.bins
    private val fft = Fft(n)

    fun analyze(recording: FloatArray, progress: (Double) -> Unit = {}): MultitoneResult {
        val playback = MultitonePlayback(signal)
        val inputPeak = recording.maxOfOrNull { abs(it) }?.toDouble() ?: 0.0
        val onset = findOnset(recording)
        progress(0.1)

        // Clock offset: coarse from the correlation of the first and last period, then fine from the tone phases.
        val coarse = coarseRatio(recording, onset)
        var ratio = coarse.ratio
        progress(0.25)
        val firstPass = phaseDrift(resampled(recording, onset, ratio), maxBin = safeBin(1.0 / ((m - 1) * n)))
        ratio *= 1 + firstPass
        progress(0.4)
        ratio *= 1 + phaseDrift(resampled(recording, onset, ratio), maxBin = Int.MAX_VALUE)
        progress(0.55)

        // The averaged period and, per bin, how much the periods differ from it.
        val y = resampled(recording, onset, ratio)
        val spectra = PeriodSpectra(y, m)
        progress(0.75)
        val noise = noiseFloor(recording, onset, ratio, playback)
        progress(0.9)

        val reference = (signal.toneAmplitude * n / 2).pow(2)
        val power = DoubleArray(n / 2 + 1) { spectra.averagePower(it) / reference }
        val residual = DoubleArray(n / 2 + 1) { spectra.residualPower(it) / reference }
        val excited = BooleanArray(n / 2 + 1).also { e -> for (k in bins) e[k] = true }
        val betweenResidual = bandSum(residual, excited, bins.first() - 1, bins.last() + 1)
        val noisePower = noise?.let { p ->
            // Noise differs from period to period. If the silence was much louder than that (somebody
            // talked until the tone started), it must not hide the distortion.
            val silence = bandSum(p, excited, bins.first() - 1, bins.last() + 1) / reference
            val scale = if (silence > NOISE_TOLERANCE * betweenResidual) betweenResidual / silence else 1.0
            DoubleArray(p.size) { p[it] / reference * scale }
        }

        val k = bins.size
        val fundamental = DoubleArray(k) { powerToDb(power[bins[it]]) }
        val distortion = DoubleArray(k) { i -> if (i == 0 || i == k - 1) Double.NaN else powerToDb(bandSum(power, excited, bins[i - 1], bins[i + 1])) }
        val noiseDb = DoubleArray(k) { i ->
            if (noisePower == null || i == 0 || i == k - 1) Double.NaN else powerToDb(bandSum(noisePower, excited, bins[i - 1], bins[i + 1]))
        }

        val lineSum = bins.sumOf { power[it] }
        val distortionSum = bandSum(power, excited, bins.first() - 1, bins.last() + 1)
        val noiseSum = noisePower?.let { bandSum(it, excited, bins.first() - 1, bins.last() + 1) }
        val totalPercent = 100 * sqrt(distortionSum / lineSum)
        val noisePercent = noiseSum?.let { 100 * sqrt(it / lineSum) } ?: Double.NaN

        // Non-coherent parts: what changes between periods although the signal played is the same.
        val linesChanged = bins.sumOf { residual[it] }
        val changed = max(linesChanged + betweenResidual, POWER_FLOOR)
        val changedByNoise = noisePower?.let { p -> noiseSum!! + bins.sumOf { p[it] } }

        val spectrum = spectrumEnvelope(power, noisePower, excited)
        val warnings = buildList {
            if (inputPeak >= CLIP_LEVEL) {
                add("Input clipped (peak %.1f dBFS): the distortion is the microphone's. Lower the level or move the phone back.".format(20 * log10(inputPeak)))
            }
            if (coarse.correlation < WEAK_CORRELATION) {
                add("The tone barely repeats from period to period (too much noise or an unstable output). Results are unreliable.")
            }
            if (noisePower == null) add("No noise floor: the recording started too late.")
            val lineResidual = linesChanged / lineSum
            val lineNoise = noisePower?.let { p -> bins.sumOf { p[it] } / lineSum } ?: 0.0
            if (lineResidual > UNSTABLE_LINES && lineResidual > 10 * lineNoise) {
                add("The tones changed between the periods (dropouts, a limiter or a wandering clock). Distortion may read too high.")
            }
            if (noiseSum != null && betweenResidual > 4 * noiseSum && betweenResidual > 0.3 * distortionSum) {
                add("Much of the distortion does not repeat from period to period: likely a lossy Bluetooth codec or dropouts, not the speaker.")
            }
            if (noiseSum != null && noiseSum > 0.5 * distortionSum) {
                add("The distortion is close to the noise floor. Raise the level, measure closer or average more periods.")
            }
            val ppm = clockPpm(ratio)
            if (abs(ppm) > LARGE_CLOCK_PPM) add("Unusually large clock offset (%.0f ppm) between output and microphone.".format(ppm))
        }
        progress(1.0)
        return MultitoneResult(
            settings = s,
            frequencies = signal.frequencies.copyOf(),
            fundamentalDb = fundamental,
            distortionDb = distortion,
            noiseDb = noiseDb,
            spectrumHz = spectrum.hz,
            spectrumDb = spectrum.db,
            noiseSpectrumDb = spectrum.noiseDb,
            totalDistortionPercent = totalPercent,
            noiseLimitPercent = noisePercent,
            clockPpm = clockPpm(ratio),
            crestFactorDb = signal.crestFactorDb,
            levelDbfs = signal.levelDbfs,
            inputPeakDbfs = 20 * log10(max(inputPeak, 1e-10)),
            warnings = warnings,
            steadinessDb = 10 * log10(lineSum / changed),
            excessNoiseDb = if (changedByNoise == null) Double.NaN else 10 * log10(changed / max(changedByNoise, POWER_FLOOR)),
        )
    }

    /** Output clock relative to the microphone's: positive when the output runs fast (a period arrives in fewer samples). */
    private fun clockPpm(ratio: Double) = (1 / ratio - 1) * 1e6

    /** Sum of the unexcited bins strictly between [from] and [to]. */
    private fun bandSum(power: DoubleArray, excited: BooleanArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (b in max(1, from + 1) until min(power.size, to)) if (!excited[b]) sum += power[b]
        return sum
    }

    /**
     * Start of the tone in the recording: the first moment the short-term level stays above the
     * middle (in dB) between the silence and the tone for a quarter of a second.
     */
    internal fun findOnset(x: FloatArray): Int {
        val block = max(1, (fs / 200).toInt())
        val blocks = x.size / block
        if (blocks < 20) throw MeasurementException("The recording is too short.")
        val rms = DoubleArray(blocks) { b ->
            var sum = 0.0
            for (i in b * block until (b + 1) * block) sum += x[i].toDouble() * x[i]
            sqrt(sum / block)
        }
        val sorted = rms.sorted()
        val quiet = max(sorted[(0.1 * blocks).toInt()], 1e-9)
        val loud = sorted[(0.9 * blocks).toInt()]
        if (loud < quiet * 10.0.pow(MIN_SIGNAL_DB / 20)) {
            throw MeasurementException("No test signal in the recording. Is the output connected and turned up?")
        }
        val threshold = sqrt(quiet * loud)
        val run = max(4, (ONSET_RUN_SEC * fs / block).toInt())
        var b = 0
        while (b + run <= blocks) {
            if (rms[b] > threshold) {
                val above = (b until b + run).count { rms[it] > threshold }
                if (above >= 0.9 * run) return b * block
            }
            b++
        }
        throw MeasurementException("No steady test signal in the recording.")
    }

    private class Coarse(val ratio: Double, val correlation: Double)

    /**
     * Clock ratio from the shift between the first and the last analysed period: with the output
     * running ε faster, the last period arrives (M - 1)·N·ε samples early.
     */
    private fun coarseRatio(x: FloatArray, onset: Int): Coarse {
        val first = onset + n
        val apart = (m - 1) * n
        val d = ceil(MAX_CLOCK_PPM * 1e-6 * apart).toInt() + 4
        val bStart = first + apart - d
        if (bStart + n + 2 * d > x.size) throw MeasurementException("The recording ended before the test signal. Is the output's latency over a second?")
        val size = Fft.nextPowerOfTwo(n + 2 * d)
        val corrFft = Fft(size)
        val aRe = DoubleArray(size).also { for (i in 0 until n) it[i] = x[first + i].toDouble() }
        val aIm = DoubleArray(size)
        val bRe = DoubleArray(size).also { for (i in 0 until n + 2 * d) it[i] = x[bStart + i].toDouble() }
        val bIm = DoubleArray(size)
        corrFft.forward(aRe, aIm)
        corrFft.forward(bRe, bIm)
        val re = DoubleArray(size) { aRe[it] * bRe[it] + aIm[it] * bIm[it] }
        val im = DoubleArray(size) { aRe[it] * bIm[it] - aIm[it] * bRe[it] }
        corrFft.inverse(re, im)
        var best = 0
        for (l in 1..2 * d) if (re[l] > re[best]) best = l
        var shift = best.toDouble()
        if (best in 1 until 2 * d) {
            val y0 = re[best - 1]
            val y1 = re[best]
            val y2 = re[best + 1]
            val denom = y0 - 2 * y1 + y2
            if (denom < 0) shift += 0.5 * (y0 - y2) / denom
        }
        var energyA = 0.0
        var energyB = 0.0
        for (i in 0 until n) {
            energyA += x[first + i].toDouble() * x[first + i]
            val j = bStart + best + i
            energyB += x[j].toDouble() * x[j]
        }
        val correlation = re[best] / sqrt(max(energyA * energyB, 1e-30))
        if (correlation < NO_CORRELATION) throw MeasurementException("The test signal was not received cleanly: too much noise, or the output drops out.")
        return Coarse(1.0 + (shift - d) / apart, correlation)
    }

    /** The highest bin whose phase can't wrap within one period for a ratio error of [uncertainty]. */
    private fun safeBin(uncertainty: Double): Int = (PI / 4 / (2 * PI * uncertainty)).toInt().coerceAtLeast(bins.first())

    /** The [m] analysed periods, resampled so that each is exactly [n] samples. */
    private fun resampled(x: FloatArray, onset: Int, ratio: Double): DoubleArray {
        val start = onset + n * ratio
        if (start + m * n * ratio + SincInterpolator.HALF > x.size) {
            throw MeasurementException("The recording ended before the test signal. Is the output's latency over a second?")
        }
        return SincInterpolator.resample(x, start, ratio, m * n)
    }

    /**
     * Remaining relative clock error δ of resampled periods: with δ ≠ 0 the tone at bin k advances
     * by -2π·k·δ per period. Weighted least squares over the tones up to [maxBin].
     */
    private fun phaseDrift(y: DoubleArray, maxBin: Int): Double {
        val used = bins.filter { it <= maxBin }.ifEmpty { listOf(bins.first()) }
        val zRe = DoubleArray(used.size)
        val zIm = DoubleArray(used.size)
        var prevRe: DoubleArray? = null
        var prevIm: DoubleArray? = null
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (p in 0 until m) {
            System.arraycopy(y, p * n, re, 0, n)
            im.fill(0.0)
            fft.forward(re, im)
            val curRe = DoubleArray(used.size) { re[used[it]] }
            val curIm = DoubleArray(used.size) { im[used[it]] }
            if (prevRe != null && prevIm != null) {
                for (i in used.indices) {
                    // current · conj(previous)
                    zRe[i] += curRe[i] * prevRe[i] + curIm[i] * prevIm[i]
                    zIm[i] += curIm[i] * prevRe[i] - curRe[i] * prevIm[i]
                }
            }
            prevRe = curRe
            prevIm = curIm
        }
        var num = 0.0
        var den = 0.0
        for ((i, k) in used.withIndex()) {
            val w = sqrt(zRe[i] * zRe[i] + zIm[i] * zIm[i])
            val slope = atan2(zIm[i], zRe[i])
            num += w * slope * k
            den += w * k.toDouble() * k
        }
        return if (den > 0) -num / (2 * PI * den) else 0.0
    }

    /** Sum and spread of the period spectra, bin by bin. */
    private inner class PeriodSpectra(y: DoubleArray, periods: Int) {
        private val sumRe = DoubleArray(n / 2 + 1)
        private val sumIm = DoubleArray(n / 2 + 1)
        private val sumPower = DoubleArray(n / 2 + 1)
        private val count = periods

        init {
            val re = DoubleArray(n)
            val im = DoubleArray(n)
            for (p in 0 until periods) {
                System.arraycopy(y, p * n, re, 0, n)
                im.fill(0.0)
                fft.forward(re, im)
                for (b in 0..n / 2) {
                    sumRe[b] += re[b]
                    sumIm[b] += im[b]
                    sumPower[b] += re[b] * re[b] + im[b] * im[b]
                }
            }
        }

        /** |mean spectrum|²: the periodic part (fundamental and distortion) plus noise / M. */
        fun averagePower(b: Int): Double = (sumRe[b] * sumRe[b] + sumIm[b] * sumIm[b]) / (count.toDouble() * count)

        /** Estimated power of what differs between periods, as it remains in the average (variance / M). */
        fun residualPower(b: Int): Double {
            val spread = sumPower[b] - averagePower(b) * count
            return max(spread, 0.0) / (count.toDouble() * (count - 1))
        }
    }

    /**
     * Noise power per bin as it remains in the average of [m] periods: the mean power of the silent
     * periods before the tone, divided by [m]. Null if the recording holds less than one silent period.
     */
    private fun noiseFloor(x: FloatArray, onset: Int, ratio: Double, playback: MultitonePlayback): DoubleArray? {
        val end = onset - (playback.gapSamples - GAP_MARGIN_SEC * fs) * ratio
        val periods = min(MultitonePlayback.NOISE_PERIODS, ((end - SincInterpolator.HALF) / (n * ratio)).toInt())
        if (periods < 1) return null
        val start = end - periods * n * ratio
        val y = SincInterpolator.resample(x, start, ratio, periods * n)
        val power = DoubleArray(n / 2 + 1)
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (p in 0 until periods) {
            System.arraycopy(y, p * n, re, 0, n)
            im.fill(0.0)
            fft.forward(re, im)
            for (b in 0..n / 2) power[b] += (re[b] * re[b] + im[b] * im[b]) / periods
        }
        for (b in power.indices) power[b] /= m
        return power
    }

    private class Envelope(val hz: DoubleArray, val db: DoubleArray, val noiseDb: DoubleArray)

    /**
     * The spectrum between the tones for the chart: bins grouped into steps of 1/[SPECTRUM_FRACTION]
     * octave (single bins in the bass), each step showing its highest unexcited bin, so single
     * harmonics and intermodulation products stay visible.
     */
    private fun spectrumEnvelope(power: DoubleArray, noise: DoubleArray?, excited: BooleanArray): Envelope {
        val lo = max(1, (bins.first() / 2))
        val hi = min(n / 2 - 1, min((2 * bins.last()), (SPECTRUM_TOP_FRACTION * n).toInt()))
        val step = 2.0.pow(1.0 / SPECTRUM_FRACTION)
        val hz = ArrayList<Double>()
        val db = ArrayList<Double>()
        val noiseDb = ArrayList<Double>()
        var b = lo
        while (b <= hi) {
            val end = min(hi, max(b, (b * step).toInt()))
            var peak = -1.0
            var noisePeak = -1.0
            for (i in b..end) {
                if (excited[i]) continue
                peak = max(peak, power[i])
                if (noise != null) noisePeak = max(noisePeak, noise[i])
            }
            if (peak >= 0) {
                hz += sqrt(b.toDouble() * end) * fs / n
                db += powerToDb(peak)
                noiseDb += if (noise == null) Double.NaN else powerToDb(noisePeak)
            }
            b = end + 1
        }
        return Envelope(hz.toDoubleArray(), db.toDoubleArray(), noiseDb.toDoubleArray())
    }

    companion object {
        /** Search range for the clock offset. Real devices stay far below it (typically < 100 ppm). */
        const val MAX_CLOCK_PPM = 2_000.0
        const val LARGE_CLOCK_PPM = 1_000.0
        private const val CLIP_LEVEL = 0.99
        private const val MIN_SIGNAL_DB = 12.0
        private const val ONSET_RUN_SEC = 0.25
        private const val GAP_MARGIN_SEC = 0.05
        private const val NO_CORRELATION = 0.1
        private const val WEAK_CORRELATION = 0.5
        private const val UNSTABLE_LINES = 1e-4

        /** The silence may hold this much more noise power than the tone's periods; more is taken off. */
        private const val NOISE_TOLERANCE = 2.0
        private const val SPECTRUM_FRACTION = 96
        private const val SPECTRUM_TOP_FRACTION = 0.45
    }
}
