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

/** The measurements that can be stepped, and the numbers each of them measures. */
enum class StepKind(val label: String, val metrics: List<StepMetric>) {
    SWEEP("Sweep", listOf(StepMetric.COMPRESSION, StepMetric.THD, StepMetric.THD_MAX, StepMetric.OUTPUT_LEVEL)),
    MULTITONE("Multitone", listOf(StepMetric.COMPRESSION, StepMetric.MULTITONE_DISTORTION, StepMetric.OUTPUT_LEVEL)),
}

/** What changes from step to step. */
enum class StepParameter(val label: String, val unit: String) {
    /** The drive level rises step by step: compression, distortion and maximum level. */
    LEVEL("Level", "dBFS"),

    /** The same level again and again, with pauses: thermal compression, limiters that act over time. */
    REPEAT("Repeat", "s"),
}

/** A number each step measures; limits stop the series at it. Higher is always worse. */
enum class StepMetric(val label: String, val unit: String, val decimals: Int) {
    /** Level lost against the first step: median over the frequencies of the response's loss, dB. */
    COMPRESSION("Compression", "dB", 1),

    /** THD of the sweep, energy average over the swept range, percent. */
    THD("THD", "%", 1),

    /** Highest THD at any frequency of the swept range, percent. */
    THD_MAX("THD worst", "%", 1),

    /** Multitone: all distortion (harmonics and intermodulation) between the tones re the tones, percent. */
    MULTITONE_DISTORTION("Multitone distortion", "%", 1),

    /** Level at the microphone, dB SPL with the sound level meter's calibration (an estimate without it). */
    OUTPUT_LEVEL("Output level", "dB SPL", 1),
    ;

    fun format(v: Double): String = if (v.isFinite()) "%.${decimals}f %s".format(v, unit) else "-"
}

/** Stop the series once [metric] reaches [threshold]. */
data class StepLimit(val metric: StepMetric, val threshold: Double, val enabled: Boolean = true) {
    val range: ClosedFloatingPointRange<Double> get() = RANGES.getValue(metric)

    companion object {
        /** Thresholds offered in the settings. */
        val RANGES = mapOf(
            StepMetric.COMPRESSION to 0.5..6.0,
            StepMetric.THD to 1.0..30.0,
            StepMetric.THD_MAX to 1.0..50.0,
            StepMetric.MULTITONE_DISTORTION to 1.0..30.0,
            StepMetric.OUTPUT_LEVEL to 70.0..135.0,
        )

        val DEFAULTS = listOf(
            StepLimit(StepMetric.COMPRESSION, 3.0),
            StepLimit(StepMetric.THD, 10.0),
            StepLimit(StepMetric.THD_MAX, 30.0, enabled = false),
            StepLimit(StepMetric.MULTITONE_DISTORTION, 10.0),
            StepLimit(StepMetric.OUTPUT_LEVEL, 110.0, enabled = false),
        )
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
        for (l in limits) if (l.threshold !in l.range) add("${l.metric.label} limit out of range.")
        if (limits.none { it.enabled && it.metric in kind.metrics }) add("Switch on at least one limit.")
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
    fun describe(parameter: StepParameter): String {
        val at = formatX(step.x, parameter)
        return if (metric == null) "Microphone clipped at $at" else "${metric.label} ${metric.format(value)} at $at (limit ${metric.format(threshold)})"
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
 */
class StepSeries(val plan: StepPlan, val kind: StepKind = StepKind.SWEEP) {

    private val _points = ArrayList<StepPoint>()
    val points: List<StepPoint> get() = _points

    /** Set once a limit was reached; no further step is played. */
    var stop: StopReason? = null
        private set

    private var reference: StepObservation? = null

    private val activeLimits: List<StepLimit> get() = plan.limits.filter { it.enabled && it.metric in kind.metrics }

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
        val ref = reference ?: observation.also { reference = it }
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
        metrics[StepMetric.COMPRESSION] = compression { true }
        // Over the limit, but not clearly above what the noise alone would read: doesn't count.
        val inNoise = activeLimits.filter { l ->
            val v = metrics[l.metric] ?: Double.NaN
            val noise = observation.noiseLimits[l.metric]
            v.isFinite() && v >= l.threshold && noise != null && noise.isFinite() && v < NOISE_MARGIN * noise
        }.map { it.metric }.toSet()
        val point = StepPoint(
            number = _points.size + 1,
            levelDbfs = observation.levelDbfs,
            timeSec = observation.timeSec,
            x = if (plan.parameter == StepParameter.LEVEL) observation.levelDbfs else observation.timeSec,
            metrics = metrics,
            lowCompressionDb = compression { it < LOW_HZ },
            midCompressionDb = compression { it in LOW_HZ..HIGH_HZ },
            highCompressionDb = compression { it > HIGH_HZ },
            inputPeakDbfs = observation.inputPeakDbfs,
            inNoise = inNoise,
        )
        _points += point
        stop = when {
            point.clipped -> StopReason(null, observation.inputPeakDbfs, CLIP_DBFS, point)
            else -> activeLimits.firstOrNull { overLimit(point, it) }?.let { StopReason(it.metric, point[it.metric], it.threshold, point) }
        }
        return point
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
