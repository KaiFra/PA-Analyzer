package de.flkaiser.audioanalyzer.dsp

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * Stepped measurements: the same measurement (sweep, multitone) is run again and again while one
 * parameter changes, after the stepping of Klippel's dB-Lab. After every step the results are
 * checked against abort limits; once one is reached, no further (louder) step is played.
 *
 * The stepping does not know the measurement. Each step is handed over as a [StepObservation]:
 * the response relative to the drive (for compression) and the numbers the measurement computes
 * itself (THD, multitone distortion, output level). [StepSeries] collects them, decides about the
 * next step and sums up the series.
 */

/** The measurements that can be stepped, and the numbers each of them measures (any of them can get a limit). */
enum class StepKind(val label: String, val metrics: List<StepMetric>) {
    SWEEP(
        "Sweep",
        listOf(
            StepMetric.COMPRESSION, StepMetric.COMPRESSION_LOW, StepMetric.COMPRESSION_MID, StepMetric.COMPRESSION_HIGH,
            StepMetric.THD, StepMetric.THD_MAX, StepMetric.H2, StepMetric.H3, StepMetric.H4, StepMetric.H5,
            StepMetric.RUB_BUZZ, StepMetric.RUB_BUZZ_PEAK, StepMetric.OUTPUT_LEVEL,
        ),
    ),
    MULTITONE(
        "Multitone",
        listOf(
            StepMetric.COMPRESSION, StepMetric.COMPRESSION_LOW, StepMetric.COMPRESSION_MID, StepMetric.COMPRESSION_HIGH,
            StepMetric.MULTITONE_DISTORTION, StepMetric.MULTITONE_DISTORTION_MAX, StepMetric.OUTPUT_LEVEL,
        ),
    ),
}

/** What changes from step to step. */
enum class StepParameter(val label: String, val unit: String) {
    /** The drive level rises step by step: compression, distortion and maximum level. */
    LEVEL("Level", "dBFS"),

    /** The same level again and again, with pauses: thermal compression, limiters that act over time. */
    REPEAT("Repeat", "s"),
}

/**
 * A number each step measures; limits stop the series at it. Higher is always worse. Distortion
 * ([isDistortion]) is measured as a ratio in percent and shown in the [DistortionUnit] chosen.
 * [short] is the column heading of the step table.
 */
enum class StepMetric(val label: String, val unit: String, val decimals: Int, val short: String, val description: String) {
    /** Level lost against the first step: median over the frequencies of the response's loss, dB. */
    COMPRESSION("Compression", "dB", 1, "Compr.", "Level lost against the first step, median over frequency."),
    COMPRESSION_LOW("Compression < 200 Hz", "dB", 1, "Low", "Level lost against the first step below 200 Hz."),
    COMPRESSION_MID("Compression 200 Hz-2 kHz", "dB", 1, "Mid", "Level lost against the first step from 200 Hz to 2 kHz."),
    COMPRESSION_HIGH("Compression > 2 kHz", "dB", 1, "High", "Level lost against the first step above 2 kHz."),

    /** THD of the sweep, energy average over the swept range. */
    THD("THD", "%", 1, "THD", "THD averaged over the swept range."),

    /** Highest THD at any frequency of the swept range. */
    THD_MAX("THD worst", "%", 1, "THD max", "Highest THD at any frequency."),

    /** Single harmonics, highest at any frequency. */
    H2("H2 worst", "%", 1, "H2", "Highest 2nd harmonic at any frequency."),
    H3("H3 worst", "%", 1, "H3", "Highest 3rd harmonic at any frequency."),
    H4("H4 worst", "%", 1, "H4", "Highest 4th harmonic at any frequency."),
    H5("H5 worst", "%", 1, "H5", "Highest 5th harmonic at any frequency."),

    /** Rub & buzz: high-order residual re fundamental, RMS and peak, highest at any frequency. */
    RUB_BUZZ("Rub & buzz", "%", 1, "R&B", "Rub & buzz (RMS of everything above the 10th harmonic), highest at any frequency."),
    RUB_BUZZ_PEAK("Rub & buzz peak", "%", 1, "R&B pk", "Peak of the rub & buzz residual, highest at any frequency: impulsive buzz and rattles."),

    /** Multitone: all distortion (harmonics and intermodulation) between the tones re the tones. */
    MULTITONE_DISTORTION("Multitone distortion", "%", 1, "Dist.", "All distortion between the tones, relative to the tones."),

    /** Multitone: the highest relative distortion around any tone. */
    MULTITONE_DISTORTION_MAX("Multitone distortion worst", "%", 1, "Dist. max", "Highest distortion around any single tone."),

    /** Level at the microphone, dB SPL with the sound level meter's calibration (an estimate without it). */
    OUTPUT_LEVEL("Output level", "dB SPL", 1, "Out", "Level at the microphone."),
    ;

    /** Measured in percent, shown in the [DistortionUnit] chosen. */
    val isDistortion: Boolean get() = unit == "%"

    /** Compression in one or all bands. */
    val isCompression: Boolean get() = this == COMPRESSION || this == COMPRESSION_LOW || this == COMPRESSION_MID || this == COMPRESSION_HIGH

    /** "3.0 dB", "112.0 dB SPL"; distortion as "-20.0 dB" or "10 %" by [distortion]. */
    fun format(v: Double, distortion: DistortionUnit = DistortionUnit.PERCENT): String = when {
        !v.isFinite() -> "-"
        isDistortion -> distortion.format(v)
        else -> "%.${decimals}f %s".format(v, unit)
    }
}

/** Stop the series once [metric] reaches [threshold] (distortion in percent). */
data class StepLimit(val metric: StepMetric, val threshold: Double, val enabled: Boolean = true) {
    val range: ClosedFloatingPointRange<Double> get() = rangeOf(metric)

    companion object {
        /** Distortion limits offered, as levels re fundamental: -60 dB (0.1 %) to -6 dB (50 %). */
        val DISTORTION_DB_RANGE = -60.0..-6.0

        /** Thresholds offered in the settings (distortion in percent, see [DISTORTION_DB_RANGE]). */
        fun rangeOf(metric: StepMetric): ClosedFloatingPointRange<Double> = when {
            metric.isCompression -> 0.5..6.0
            metric.isDistortion -> dbToPercent(DISTORTION_DB_RANGE.start)..dbToPercent(DISTORTION_DB_RANGE.endInclusive)
            else -> 70.0..135.0
        }

        /** Threshold of a newly added limit. */
        fun default(metric: StepMetric): StepLimit = StepLimit(
            metric,
            when (metric) {
                StepMetric.COMPRESSION, StepMetric.COMPRESSION_LOW, StepMetric.COMPRESSION_MID, StepMetric.COMPRESSION_HIGH -> 3.0
                StepMetric.THD, StepMetric.MULTITONE_DISTORTION -> 10.0
                StepMetric.THD_MAX, StepMetric.MULTITONE_DISTORTION_MAX -> dbToPercent(-10.0)
                StepMetric.H2, StepMetric.H3, StepMetric.H4, StepMetric.H5 -> dbToPercent(-30.0)
                StepMetric.RUB_BUZZ -> dbToPercent(-40.0)
                StepMetric.RUB_BUZZ_PEAK -> dbToPercent(-30.0)
                StepMetric.OUTPUT_LEVEL -> 110.0
            },
        )

        /** The limits of a new plan: compression, and the distortion of each measurement. */
        val DEFAULTS = listOf(
            StepLimit(StepMetric.COMPRESSION, 3.0),
            StepLimit(StepMetric.THD, 10.0),
            StepLimit(StepMetric.MULTITONE_DISTORTION, 10.0),
        )

        /** "COMPRESSION=3.0;THD=10.0", for the preferences. */
        fun encode(limits: List<StepLimit>): String = limits.filter { it.enabled }.joinToString(";") { "${it.metric.name}=${it.threshold}" }

        /** Reads [encode]d limits; unknown or unreadable entries are left out. */
        fun decode(text: String): List<StepLimit> = text.split(';').mapNotNull { part ->
            val (name, value) = part.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            val metric = StepMetric.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
            value.toDoubleOrNull()?.let { StepLimit(metric, it) }
        }.distinctBy { it.metric }
    }
}

/**
 * How a series steps. [LEVEL][StepParameter.LEVEL] rises from [startDbfs] to [stopDbfs] in steps of
 * [stepDb]; with [fineSteps] the step halves once a value comes close to its limit, so the last
 * steps before a limit are smaller. [REPEAT][StepParameter.REPEAT] plays [repeats] runs at
 * [repeatLevelDbfs] with [pauseSec] of silence between them.
 */
data class StepPlan(
    val parameter: StepParameter = StepParameter.LEVEL,
    val startDbfs: Double = -30.0,
    val stopDbfs: Double = 0.0,
    val stepDb: Double = 3.0,
    val fineSteps: Boolean = true,
    val repeatLevelDbfs: Double = -12.0,
    val repeats: Int = 10,
    val pauseSec: Double = 10.0,
    val limits: List<StepLimit> = StepLimit.DEFAULTS,
) {
    /** The steps when no value comes near a limit (levels for LEVEL, the run's level for REPEAT). */
    val plannedLevels: List<Double>
        get() = when (parameter) {
            StepParameter.LEVEL -> {
                val n = floor((stopDbfs - startDbfs) / stepDb + 1e-9).toInt()
                val levels = (0..n).map { startDbfs + it * stepDb }
                // The stop level is always measured, also when the range isn't a multiple of the step.
                if (stopDbfs - levels.last() > 0.05) levels + stopDbfs else levels
            }
            StepParameter.REPEAT -> List(repeats) { repeatLevelDbfs }
        }

    /** The limit of [metric] if it is switched on. */
    fun limit(metric: StepMetric): StepLimit? = limits.firstOrNull { it.metric == metric && it.enabled }

    fun withLimit(limit: StepLimit): StepPlan =
        copy(limits = if (limits.any { it.metric == limit.metric }) limits.map { if (it.metric == limit.metric) limit else it } else limits + limit)

    fun withoutLimit(metric: StepMetric): StepPlan = copy(limits = limits.filter { it.metric != metric })

    /** The limits that apply to [kind], in the order they were added. */
    fun limitsFor(kind: StepKind): List<StepLimit> = limits.filter { it.enabled && it.metric in kind.metrics }

    /** Problems for measurement [kind], whose loudest possible level is [maxLevelDbfs]; empty when it can run. */
    fun validate(kind: StepKind = StepKind.SWEEP, maxLevelDbfs: Double = 0.0): List<String> = buildList {
        when (parameter) {
            StepParameter.LEVEL -> {
                if (startDbfs < SweepSettings.MIN_LEVEL_DBFS || stopDbfs > maxLevelDbfs || stopDbfs <= startDbfs) {
                    add("Levels must rise from at least ${SweepSettings.MIN_LEVEL_DBFS.toInt()} to at most %.0f dBFS.".format(maxLevelDbfs))
                }
                if (stepDb !in STEP_RANGE) add("Step must be between ${STEP_RANGE.start} and ${STEP_RANGE.endInclusive} dB.")
                if (plannedLevels.size > MAX_PLANNED_STEPS) add("At most $MAX_PLANNED_STEPS steps.")
            }
            StepParameter.REPEAT -> {
                if (repeatLevelDbfs !in SweepSettings.MIN_LEVEL_DBFS..maxLevelDbfs) add("Level must be between ${SweepSettings.MIN_LEVEL_DBFS.toInt()} and %.0f dBFS.".format(maxLevelDbfs))
                if (repeats !in REPEATS_RANGE) add("Runs must be between ${REPEATS_RANGE.first} and ${REPEATS_RANGE.last}.")
                if (pauseSec !in PAUSE_RANGE) add("Pause must be between ${PAUSE_RANGE.start.toInt()} and ${PAUSE_RANGE.endInclusive.toInt()} s.")
            }
        }
        for (l in limitsFor(kind)) {
            // A little slack: distortion limits come from dB steps of the slider.
            if (l.threshold < l.range.start * 0.999 || l.threshold > l.range.endInclusive * 1.001) add("${l.metric.label} limit out of range.")
        }
        if (limitsFor(kind).isEmpty()) add("Add at least one limit.")
    }

    companion object {
        val STEP_RANGE = 1.0..10.0
        const val MIN_FINE_STEP_DB = 0.5
        const val MAX_PLANNED_STEPS = 24

        /** Fine steps can add a few; the series never plays more than this. */
        const val MAX_STEPS = 40
        val REPEATS_RANGE = 2..30
        val PAUSE_RANGE = 0.0..120.0

        /** A value counts as close to its limit from this fraction of the threshold on (fine steps). */
        const val NEAR_FRACTION = 0.5
    }
}

/** What one step measured, as the stepping needs it. Built by the measurement ([SweepSteps], multitone). */
class StepObservation(
    /** Level the step was played at, dBFS. */
    val levelDbfs: Double,
    /** Seconds since the first step started. */
    val timeSec: Double,
    /** Frequencies of [gainDb] (the swept range, or the tones). */
    val frequencies: DoubleArray,
    /** The response relative to the drive (transfer function), dB. Compression is its loss against the first step. */
    val gainDb: DoubleArray,
    /** Numbers the measurement computes itself (THD, distortion, output level). */
    val metrics: Map<StepMetric, Double>,
    /**
     * What a metric would read from the background noise alone. A limit is only taken as reached when
     * the value is clearly above it ([StepSeries.NOISE_MARGIN] times), so a quiet first step in a
     * noisy room doesn't stop the series.
     */
    val noiseLimits: Map<StepMetric, Double> = emptyMap(),
    val inputPeakDbfs: Double,
)

/** The evaluated step. [x] is the value of the stepped parameter: the level (dBFS) or the time (s). */
class StepPoint(
    /** 1 for the first step. */
    val number: Int,
    val levelDbfs: Double,
    val timeSec: Double,
    val x: Double,
    val metrics: Map<StepMetric, Double>,
    /** Compression below 200 Hz, 200 Hz to 2 kHz and above 2 kHz (NaN where nothing was measured). */
    val lowCompressionDb: Double,
    val midCompressionDb: Double,
    val highCompressionDb: Double,
    val inputPeakDbfs: Double,
    /** Metrics that are over their limit but within the noise, so they didn't stop the series. */
    val inNoise: Set<StepMetric> = emptySet(),
) {
    val clipped: Boolean get() = inputPeakDbfs > StepSeries.CLIP_DBFS

    operator fun get(metric: StepMetric): Double = metrics[metric] ?: Double.NaN
}

/** Why a series ended before its last planned step. [metric] null: the microphone clipped. */
data class StopReason(val metric: StepMetric?, val value: Double, val threshold: Double, val step: StepPoint) {
    fun describe(parameter: StepParameter, distortion: DistortionUnit = DistortionUnit.PERCENT): String {
        val at = formatX(step.x, parameter)
        return if (metric == null) "Microphone clipped at $at" else "${metric.label} ${metric.format(value, distortion)} at $at (limit ${metric.format(threshold, distortion)})"
    }
}

/** "-12 dBFS", "45 s". */
fun formatX(x: Double, parameter: StepParameter): String = when (parameter) {
    StepParameter.LEVEL -> (if (abs(x - Math.round(x)) < 0.05) "%.0f dBFS" else "%.1f dBFS").format(x)
    StepParameter.REPEAT -> "%.0f s".format(x)
}

/** The series in short. */
class StepSummary(
    val parameter: StepParameter,
    val points: List<StepPoint>,
    /** The last step before the first one over a limit (or clipped); null if already the first was over. */
    val lastClean: StepPoint?,
    /** Where each limit that was reached was crossed, interpolated linearly between the steps around it. */
    val reached: Map<StepMetric, Double>,
    val stop: StopReason?,
    /** True when every planned step was played (no limit, no manual stop). */
    val complete: Boolean,
)

/**
 * Collects the steps of one series, checks them against the limits of [plan] and says which level
 * comes next. Use: `while (true) { val level = series.nextLevel() ?: break; series.add(measure(level)) }`.
 * Microphone clipping always stops the series: the results of louder steps would be wrong.
 *
 * A series can be continued after it was interrupted (an error, Stop): [nextLevel] carries on after
 * the last step. A step can be measured again with [replace]; the series is then evaluated anew
 * (a new first step is a new reference for the compression of all steps).
 */
class StepSeries(val plan: StepPlan, val kind: StepKind = StepKind.SWEEP) {

    private val observations = ArrayList<StepObservation>()
    private var _points: List<StepPoint> = emptyList()
    val points: List<StepPoint> get() = _points

    /** Set once a step reached a limit (the first such step); no further step is played. */
    var stop: StopReason? = null
        private set

    private val activeLimits: List<StepLimit> get() = plan.limitsFor(kind)

    /** True when no further step will be played. */
    val finished: Boolean get() = nextLevel() == null

    /** Level of the next step, null when the series is complete or stopped. */
    fun nextLevel(): Double? {
        if (stop != null || _points.size >= StepPlan.MAX_STEPS) return null
        val last = _points.lastOrNull()
        return when (plan.parameter) {
            StepParameter.REPEAT -> if (_points.size < plan.repeats) plan.repeatLevelDbfs else null
            StepParameter.LEVEL -> when {
                last == null -> plan.startDbfs
                last.levelDbfs >= plan.stopDbfs - 1e-6 -> null
                else -> min(last.levelDbfs + stepAfter(last), plan.stopDbfs)
            }
        }
    }

    /** The step size after [point]: halved (down to 0.5 dB) when a value came close to its limit. */
    private fun stepAfter(point: StepPoint): Double {
        if (!plan.fineSteps) return plan.stepDb
        val near = activeLimits.any { l ->
            val v = point[l.metric]
            when {
                !v.isFinite() -> false
                // A level rises with the drive: would the next full step pass the target?
                l.metric == StepMetric.OUTPUT_LEVEL -> v + plan.stepDb >= l.threshold
                else -> v >= StepPlan.NEAR_FRACTION * l.threshold
            }
        }
        return if (near) max(plan.stepDb / 2, StepPlan.MIN_FINE_STEP_DB) else plan.stepDb
    }

    /** Adds the measurement of the next step and checks it against the limits. */
    fun add(observation: StepObservation): StepPoint {
        observations += observation
        evaluate()
        return _points.last()
    }

    /**
     * Replaces step [number] (1 for the first) with a new measurement of it, e.g. after a dropout or
     * a noise burst, and evaluates the series again. Returns the new point.
     */
    fun replace(number: Int, observation: StepObservation): StepPoint {
        require(number in 1..observations.size) { "No step $number." }
        observations[number - 1] = observation
        evaluate()
        return _points[number - 1]
    }

    /**
     * The same steps under another [plan] of the same parameter, e.g. with a limit changed: points,
     * stop and the next level are evaluated anew, so a series can go on with the new limits.
     */
    fun withPlan(plan: StepPlan): StepSeries {
        require(plan.parameter == this.plan.parameter) { "A series can't change what it steps." }
        return StepSeries(plan, kind).also { it.observations.addAll(observations); it.evaluate() }
    }

    /**
     * The same steps with [db] added to the output level: the sound level calibration of their microphone
     * was changed. An output limit is checked again.
     */
    fun withOutputShift(db: Double): StepSeries = StepSeries(plan, kind).also { s ->
        observations.mapTo(s.observations) { o ->
            val output = o.metrics[StepMetric.OUTPUT_LEVEL] ?: return@mapTo o
            StepObservation(o.levelDbfs, o.timeSec, o.frequencies, o.gainDb, o.metrics + (StepMetric.OUTPUT_LEVEL to output + db), o.noiseLimits, o.inputPeakDbfs)
        }
        s.evaluate()
    }

    /** Points and stop from the observations: compression against the first step, limits in order. */
    private fun evaluate() {
        val ref = observations.firstOrNull() ?: run { _points = emptyList(); stop = null; return }
        _points = observations.mapIndexed { i, o -> point(i + 1, o, ref) }
        stop = null
        for ((i, p) in _points.withIndex()) {
            val o = observations[i]
            stop = when {
                p.clipped -> StopReason(null, o.inputPeakDbfs, CLIP_DBFS, p)
                else -> activeLimits.firstOrNull { overLimit(p, it) }?.let { StopReason(it.metric, p[it.metric], it.threshold, p) }
            }
            if (stop != null) break
        }
    }

    private fun point(number: Int, observation: StepObservation, ref: StepObservation): StepPoint {
        val f = observation.frequencies
        val refGain = if (ref.frequencies.size == f.size) ref.gainDb else PositionAverage.interpolate(ref.frequencies, ref.gainDb, f)
        fun compression(keep: (Double) -> Boolean): Double {
            val losses = f.indices.filter { keep(f[it]) && refGain[it].isFinite() && observation.gainDb[it].isFinite() }
                .map { refGain[it] - observation.gainDb[it] }
                .sorted()
            // Median: robust against noise and dips in single points.
            return if (losses.isEmpty()) Double.NaN else losses[losses.size / 2]
        }
        val metrics = HashMap(observation.metrics)
        val low = compression { it < LOW_HZ }
        val mid = compression { it in LOW_HZ..HIGH_HZ }
        val high = compression { it > HIGH_HZ }
        metrics[StepMetric.COMPRESSION] = compression { true }
        metrics[StepMetric.COMPRESSION_LOW] = low
        metrics[StepMetric.COMPRESSION_MID] = mid
        metrics[StepMetric.COMPRESSION_HIGH] = high
        // Over the limit, but not clearly above what the noise alone would read: doesn't count.
        val inNoise = activeLimits.filter { l ->
            val v = metrics[l.metric] ?: Double.NaN
            val noise = observation.noiseLimits[l.metric]
            v.isFinite() && v >= l.threshold && noise != null && noise.isFinite() && v < NOISE_MARGIN * noise
        }.map { it.metric }.toSet()
        return StepPoint(
            number = number,
            levelDbfs = observation.levelDbfs,
            timeSec = observation.timeSec,
            x = if (plan.parameter == StepParameter.LEVEL) observation.levelDbfs else observation.timeSec,
            metrics = metrics,
            lowCompressionDb = low,
            midCompressionDb = mid,
            highCompressionDb = high,
            inputPeakDbfs = observation.inputPeakDbfs,
            inNoise = inNoise,
        )
    }

    private fun overLimit(p: StepPoint, l: StepLimit): Boolean = l.metric !in p.inNoise && p[l.metric] >= l.threshold

    fun summary(): StepSummary {
        val pts = points.toList()
        val firstBad = pts.indexOfFirst { p -> p.clipped || activeLimits.any { overLimit(p, it) } }
        val lastClean = when (firstBad) {
            -1 -> pts.lastOrNull()
            0 -> null
            else -> pts[firstBad - 1]
        }
        val reached = LinkedHashMap<StepMetric, Double>()
        for (l in activeLimits) crossing(pts, l)?.let { reached[l.metric] = it }
        return StepSummary(plan.parameter, pts, lastClean, reached, stop, complete = stop == null && nextLevel() == null)
    }

    /** Where [limit] was first reached, linearly between the steps around it; the first step's x if already there. */
    private fun crossing(pts: List<StepPoint>, limit: StepLimit): Double? {
        val i = pts.indexOfFirst { overLimit(it, limit) }
        if (i < 0) return null
        if (i == 0) return pts[0].x
        val a = pts[i - 1]
        val b = pts[i]
        val va = a[limit.metric]
        val vb = b[limit.metric]
        if (!va.isFinite() || abs(vb - va) < 1e-12) return b.x
        val t = ((limit.threshold - va) / (vb - va)).coerceIn(0.0, 1.0)
        return a.x + t * (b.x - a.x)
    }

    companion object {
        /** Input peak from which the microphone counts as clipped. */
        const val CLIP_DBFS = -0.5

        /** A value must be this many times its noise-only reading to count as over a limit. */
        const val NOISE_MARGIN = 2.0
        const val LOW_HZ = 200.0
        const val HIGH_HZ = 2_000.0
    }
}
