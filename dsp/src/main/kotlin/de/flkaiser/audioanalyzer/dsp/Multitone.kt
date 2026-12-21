package de.flkaiser.audioanalyzer.dsp

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Settings of the multitone distortion measurement (sparse multitone after IEC 60268-21).
 *
 * The test signal is a periodic sum of sine tones, logarithmically spaced with
 * [tonesPerOctave] tones per octave between [startHz] and [endHz]. Every tone sits exactly on a
 * bin of an FFT that is one period long, so the response splits cleanly into the excited lines
 * (the fundamental) and everything in between (harmonic and intermodulation distortion plus noise).
 */
data class MultitoneSettings(
    val startHz: Double = 20.0,
    val endHz: Double = 20_000.0,
    /** Excited tones per octave (the relative resolution R). */
    val tonesPerOctave: Int = 6,
    /** RMS level of the whole signal. */
    val levelDbfs: Double = -20.0,
    /** Peak over RMS the phases are chosen for (reachable: about 10.5 to 14 dB). */
    val crestFactorDb: Double = 12.0,
    /** Length of one period; the period is the power of two of samples closest to it. */
    val periodSec: Double = 1.4,
    /** Periods averaged after the first one, which is played only to let the system and room settle. */
    val averages: Int = 4,
    val sampleRate: Int = 48_000,
) {
    /** Samples per period (a power of two, so one period is one FFT). */
    val periodSamples: Int get() = nearestPowerOfTwo(sampleRate * periodSec)

    /** Frequency resolution: the spacing of the FFT bins. */
    val binHz: Double get() = sampleRate.toDouble() / periodSamples

    /** Highest frequency a tone may have (the ADC's anti-aliasing filter and the resampler need room). */
    val maxHz: Double get() = MAX_FREQUENCY_FRACTION * sampleRate

    /** Length of the whole test in seconds (noise, settling, averaged periods and pauses). */
    val durationSec: Double get() = MultitonePlayback.totalSamples(this).toDouble() / sampleRate

    /**
     * These settings at the sample rate of the audio setup: the highest tone moves down if the rate
     * can't carry it (44.1 kHz: about 18.4 kHz), and the level down if level plus crest factor would clip.
     */
    fun forRate(rate: Int): MultitoneSettings = copy(
        sampleRate = rate,
        endHz = min(endHz, kotlin.math.floor(MAX_FREQUENCY_FRACTION * rate)),
        levelDbfs = min(levelDbfs, -crestFactorDb),
    )

    fun validate(): List<String> = buildList {
        if (sampleRate !in 8_000..192_000) add("Unsupported sample rate $sampleRate Hz.")
        if (startHz < MIN_HZ) add("The lowest tone must be at least ${MIN_HZ.roundToInt()} Hz.")
        if (endHz > maxHz) add("The highest tone must be below %.0f Hz at this sample rate.".format(maxHz))
        if (endHz < 2 * startHz) add("The range must span at least one octave.")
        if (tonesPerOctave !in 1..48) add("Tones per octave must be between 1 and 48.")
        if (averages !in AVERAGES_RANGE) add("Averages must be between ${AVERAGES_RANGE.first} and ${AVERAGES_RANGE.last}.")
        if (periodSec !in PERIOD_RANGE) add("The period must be between ${PERIOD_RANGE.start} and ${PERIOD_RANGE.endInclusive} s.")
        if (crestFactorDb !in CREST_RANGE) add("The crest factor must be between ${CREST_RANGE.start} and ${CREST_RANGE.endInclusive} dB.")
        if (levelDbfs !in LEVEL_RANGE) add("The level must be between ${LEVEL_RANGE.start} and ${LEVEL_RANGE.endInclusive} dBFS.")
        if (levelDbfs + crestFactorDb > 0.0) add("Level plus crest factor must stay below 0 dBFS, or the peaks clip.")
    }

    companion object {
        const val MIN_HZ = 10.0
        const val MAX_FREQUENCY_FRACTION = 0.418
        val TONES_PER_OCTAVE = listOf(3, 6, 12, 24)
        val PERIODS_SEC = listOf(0.7, 1.4, 2.7)
        /** Crest factors offered: the lowest these tones allow, about that of music, and higher. */
        val CREST_FACTORS_DB = listOf(10.0, 12.0, 14.0)
        val AVERAGES_RANGE = 2..16
        val PERIOD_RANGE = 0.3..6.0
        val CREST_RANGE = 6.0..18.0
        val LEVEL_RANGE = -60.0..-4.0

        /** The power of two closest to [samples] on a log scale. */
        fun nearestPowerOfTwo(samples: Double): Int {
            val exponent = (ln(max(samples, 2.0)) / ln(2.0)).roundToInt().coerceIn(8, 20)
            return 1 shl exponent
        }
    }
}

/**
 * One period of the multitone. [bins] are the excited FFT bins, all odd: then every even-order
 * product (2nd and 4th harmonic, f1 ± f2, ...) lands on an even bin, between the excited lines,
 * and can't hide in or bias the fundamental. All tones have the same amplitude, so with
 * logarithmic spacing the spectrum is pink like music. The phases are pseudo-random with fixed
 * seeds, chosen for the crest factor of the settings, so the same settings always give the same signal.
 */
class MultitoneSignal(val settings: MultitoneSettings) {

    val periodSamples: Int = settings.periodSamples
    val sampleRate: Int = settings.sampleRate

    /** Excited FFT bins, ascending. */
    val bins: IntArray = toneBins(settings)

    /** Frequencies of the tones in Hz. */
    val frequencies: DoubleArray = DoubleArray(bins.size) { bins[it] * settings.binHz }

    /** Peak amplitude of every tone (1.0 = full scale). */
    val toneAmplitude: Double

    /** Crest factor of the period actually played, in dB. */
    val crestFactorDb: Double

    /** RMS level actually played (lower than asked only if the crest factor couldn't be reached). */
    val levelDbfs: Double

    /** One period, starting at sample 0 of the FFT frame. */
    val period: FloatArray

    private val phases: DoubleArray

    init {
        val errors = settings.validate()
        require(errors.isEmpty()) { errors.first() }
        require(bins.size >= 3) { "The range holds fewer than three tones." }
        val (bestPhases, unit) = optimisePhases()
        phases = bestPhases
        val unitPeak = unit.maxOf { abs(it) }
        val unitRms = sqrt(bins.size / 2.0)
        var amplitude = 10.0.pow(settings.levelDbfs / 20.0) / unitRms
        if (amplitude * unitPeak > PEAK_LIMIT) amplitude = PEAK_LIMIT / unitPeak
        toneAmplitude = amplitude
        crestFactorDb = 20.0 * log10(unitPeak / unitRms)
        levelDbfs = 20.0 * log10(amplitude * unitRms)
        period = FloatArray(periodSamples) { (unit[it] * amplitude).toFloat() }
    }

    /** Phase of each tone at the start of the period, in radians. */
    fun phase(tone: Int): Double = phases[tone]

    /**
     * Phases for the crest factor of the settings. Random phases give 11 to 14 dB with these sparse,
     * logarithmically spaced tones (like music or pink noise); of [SEEDS] pseudo-random sets the one
     * closest to the target is taken. If all are above it, the lowest is improved with the clipping
     * algorithm (Van der Ouderaa et al.): clip the peaks, keep the phases the clipped signal has at
     * the excited bins, impose the original amplitudes again. With sparse tones this gains only
     * about 1 dB, so about 10 to 11 dB is the lowest crest factor reachable.
     */
    private fun optimisePhases(): Pair<DoubleArray, DoubleArray> {
        val n = periodSamples
        val fft = Fft(n)
        val rms = sqrt(bins.size / 2.0)
        val target = settings.crestFactorDb
        fun crestDb(x: DoubleArray) = 20 * log10(x.maxOf { abs(it) } / rms)
        val candidates = (0 until SEEDS).map { i ->
            val random = Random(SEED + i)
            val phases = DoubleArray(bins.size) { 2.0 * PI * random.nextDouble() }
            val signal = synthesize(fft, phases)
            Triple(phases, signal, crestDb(signal))
        }
        val closest = candidates.minBy { abs(it.third - target) }
        if (closest.third <= target + TOLERANCE_DB) return closest.first to closest.second
        var (current, signal, crest) = candidates.minBy { it.third }
        var best = Triple(current, signal, crest)
        // Each round costs two FFTs; long periods get fewer rounds.
        val rounds = (MAX_ROUNDS * 65_536 / n).coerceIn(8, MAX_ROUNDS)
        val clip = CLIP_RMS * rms
        for (round in 0 until rounds) {
            if (best.third <= target) break
            val re = DoubleArray(n) { signal[it].coerceIn(-clip, clip) }
            val im = DoubleArray(n)
            fft.forward(re, im)
            current = DoubleArray(bins.size) { atan2(im[bins[it]], re[bins[it]]) }
            signal = synthesize(fft, current)
            crest = crestDb(signal)
            if (crest < best.third) best = Triple(current, signal, crest)
        }
        return best.first to best.second
    }

    /** Sum of unit-amplitude cosines at [bins] with [phases], via one inverse FFT. */
    private fun synthesize(fft: Fft, phases: DoubleArray): DoubleArray {
        val n = periodSamples
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        val half = n / 2.0
        for ((i, k) in bins.withIndex()) {
            re[k] = half * cos(phases[i])
            im[k] = half * sin(phases[i])
            re[n - k] = re[k]
            im[n - k] = -im[k]
        }
        fft.inverse(re, im)
        return re
    }

    companion object {
        private const val SEED = 60268L
        private const val SEEDS = 16
        private const val TOLERANCE_DB = 0.3
        private const val MAX_ROUNDS = 60
        private const val CLIP_RMS = 2.0

        /** Highest sample value played; the rest is headroom for the output's own filters. */
        const val PEAK_LIMIT = 0.97

        /**
         * Tone bins: 1/R-octave steps from the start frequency, each rounded to the nearest odd bin;
         * where the steps are closer than two bins (low frequencies, short periods) duplicates are dropped.
         */
        fun toneBins(s: MultitoneSettings): IntArray {
            val n = s.periodSamples
            val bins = ArrayList<Int>()
            var i = 0
            while (true) {
                val f = s.startHz * 2.0.pow(i.toDouble() / s.tonesPerOctave)
                if (f > s.endHz * (1 + 1e-9)) break
                val x = f / s.binHz
                val k = 2 * ((x - 1) / 2).roundToInt() + 1
                if (k >= 3 && k < n / 2 && (bins.isEmpty() || k > bins.last())) bins += k
                i++
            }
            return bins.toIntArray()
        }
    }
}

/**
 * Where everything sits in the played signal and in the recording:
 *
 * ```
 * | lead | noise (NOISE_PERIODS periods of silence) | gap | settle period | averages periods | guard | tail |
 * ```
 * The silence in front is recorded as the noise floor. The tone runs for one period more than is
 * averaged, so the speaker, the room's reverberation and any limiter settle first, plus a short
 * [GUARD_SEC], so the analysis window may start a little late without running off the end.
 */
class MultitonePlayback(val signal: MultitoneSignal) {
    private val s = signal.settings
    private val n = signal.periodSamples
    private val fs = s.sampleRate

    val leadSamples = (LEAD_SEC * fs).roundToInt()
    val noiseSamples = NOISE_PERIODS * n
    val gapSamples = (GAP_SEC * fs).roundToInt()
    val toneSamples = (1 + s.averages) * n + (GUARD_SEC * fs).roundToInt()
    val tailSamples = (TAIL_SEC * fs).roundToInt()

    /** First sample of the tone in the played signal. */
    val toneStart = leadSamples + noiseSamples + gapSamples
    val totalSamples = toneStart + toneSamples + tailSamples

    /** The recording runs longer than the signal, for the output's latency (Bluetooth: up to about half a second). */
    val recordSamples = totalSamples + (LATENCY_ALLOWANCE_SEC * fs).roundToInt()

    fun render(): FloatArray {
        val out = FloatArray(totalSamples)
        val fade = (FADE_SEC * fs).roundToInt()
        for (i in 0 until toneSamples) {
            val gain = when {
                i < fade -> 0.5 * (1 - cos(PI * i / fade))
                i >= toneSamples - fade -> 0.5 * (1 - cos(PI * (toneSamples - 1 - i) / fade))
                else -> 1.0
            }
            out[toneStart + i] = (signal.period[i % n] * gain).toFloat()
        }
        return out
    }

    companion object {
        const val LEAD_SEC = 0.3
        const val NOISE_PERIODS = 2
        const val GAP_SEC = 0.25
        const val GUARD_SEC = 0.2
        const val TAIL_SEC = 0.3
        const val FADE_SEC = 0.01
        const val LATENCY_ALLOWANCE_SEC = 1.5

        fun totalSamples(s: MultitoneSettings): Int {
            val fs = s.sampleRate
            val n = s.periodSamples
            return (LEAD_SEC * fs).roundToInt() + NOISE_PERIODS * n + (GAP_SEC * fs).roundToInt() +
                (1 + s.averages) * n + (GUARD_SEC * fs).roundToInt() + (TAIL_SEC * fs).roundToInt() +
                (LATENCY_ALLOWANCE_SEC * fs).roundToInt()
        }
    }
}

/** Kaiser-windowed sinc interpolation, for reading a recording at positions between its samples. */
object SincInterpolator {
    /** Taps on each side; with [BETA] the passband reaches about 0.45 of the sample rate. */
    const val HALF = 24
    private const val PHASES = 512
    private const val BETA = 8.0

    private val table: Array<DoubleArray> = Array(PHASES + 1) { p ->
        val u = p.toDouble() / PHASES
        DoubleArray(2 * HALF) { t ->
            val d = t - HALF + 1 - u
            val z = d / HALF
            val window = if (abs(z) >= 1.0) 0.0 else besselI0(BETA * sqrt(1 - z * z)) / besselI0(BETA)
            val sinc = if (abs(d) < 1e-12) 1.0 else sin(PI * d) / (PI * d)
            sinc * window
        }
    }

    /**
     * [count] samples of [x] read at [start], [start] + [step], ... (positions in samples of [x]).
     * Outside [x] the signal is taken as silence.
     */
    fun resample(x: FloatArray, start: Double, step: Double, count: Int): DoubleArray {
        val out = DoubleArray(count)
        for (j in 0 until count) {
            val pos = start + j * step
            val i = kotlin.math.floor(pos).toInt()
            val p = (pos - i) * PHASES
            val pi = min(p.toInt(), PHASES - 1)
            val pf = p - pi
            val r0 = table[pi]
            val r1 = table[pi + 1]
            val first = i - HALF + 1
            var sum = 0.0
            if (first >= 0 && first + 2 * HALF <= x.size) {
                for (t in 0 until 2 * HALF) {
                    val w = r0[t] + pf * (r1[t] - r0[t])
                    sum += x[first + t] * w
                }
            } else {
                for (t in 0 until 2 * HALF) {
                    val idx = first + t
                    if (idx < 0 || idx >= x.size) continue
                    sum += x[idx] * (r0[t] + pf * (r1[t] - r0[t]))
                }
            }
            out[j] = sum
        }
        return out
    }

    private fun besselI0(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        val q = x * x / 4
        var k = 1
        while (term > 1e-16 * sum) {
            term *= q / (k.toDouble() * k)
            sum += term
            k++
        }
        return sum
    }
}
