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

    /**
     * This plan, going on as [new] says: limits, stop level, step size and number of runs may change within a
     * series. Everything else stays, because the steps so far were measured with it.
     */
    fun continuedAs(new: StepPlan): StepPlan =
        copy(limits = new.limits, stopDbfs = new.stopDbfs, stepDb = new.stepDb, fineSteps = new.fineSteps, repeats = new.repeats)

    /** True if a series with the plan [other] can go on with this one (see [continuedAs]). */
    fun canContinue(other: StepPlan): Boolean = parameter == other.parameter && when (parameter) {
        StepParameter.LEVEL -> startDbfs == other.startDbfs
        StepParameter.REPEAT -> repeatLevelDbfs == other.repeatLevelDbfs && pauseSec == other.pauseSec
    }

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
     * The part of a metric that is certainly not background noise: what is left of it when everything
     * that isn't clearly above the noise is taken out (0 when nothing is left). Only this part reaches a
     * limit, so a quiet first step in a noisy room doesn't stop the series, and noise at one frequency
     * doesn't hide distortion at another. A metric that is missing here counts as it is.
     */
    val certain: Map<StepMetric, Double> = emptyMap(),
    val inputPeakDbfs: Double,
    /** Signal over everything that isn't the signal's response (noise, bursts, dropouts), dB; NaN if unknown. */
    val snrDb: Double = Double.NaN,
    /** How much noisier it was during the signal than in the silence before it, dB; NaN if unknown. */
    val excessNoiseDb: Double = Double.NaN,
) {
    /** The value of [metric] that counts for a limit. */
    fun certain(metric: StepMetric): Double = certain[metric] ?: metrics[metric] ?: Double.NaN
}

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
    /** Metrics that are over their limit only because of the noise, so they didn't stop the series. */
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
    /** True when every planned step was played (no limit, no interruption). */
    val complete: Boolean,
) {
    /** What ended the series: a limit, the last planned step, or [interrupted], the reason why it broke off (null if unknown). */
    fun ending(interrupted: String? = null, distortion: DistortionUnit = DistortionUnit.PERCENT): String = when {
        stop != null -> stop.describe(parameter, distortion)
        complete -> "All steps measured, no limit reached"
        else -> {
            val reason = interrupted ?: "no more than ${StepPlan.MAX_STEPS} in one series".takeIf { points.size >= StepPlan.MAX_STEPS }
            "Ended early after ${points.size} ${if (points.size == 1) "step" else "steps"}" + if (reason == null) "" else ": $reason"
        }
    }
}

/**
 * The tries of step [number] of [series]: a disturbed one is measured again. Use: [add] every try that
 * could be measured; it returns the one to keep, or null when another try is needed. After the last
 * try, [best] is the least disturbed one.
 *
 * Two tries that came out alike were not disturbed, so if one of them reaches a limit (a rattle that
 * doesn't sound every time), it counts.
 */
class StepTries<T : Any>(private val series: StepSeries, private val number: Int, private val observation: (T) -> StepObservation) {
    private val tries = ArrayList<T>()

    /** The try with the best signal-to-noise ratio, null when there is none. */
    val best: T? get() = tries.maxByOrNull { t -> observation(t).snrDb.let { if (it.isNaN()) Double.NEGATIVE_INFINITY else it } }

    fun add(step: T): T? {
        val o = observation(step)
        val twin = tries.firstOrNull { series.alike(observation(it), o) }
        if (twin != null) return keep(twin, step)
        if (!series.disturbed(number, o)) return step
        tries += step
        return null
    }

    private fun keep(first: T, second: T): T {
        val a = observation(first)
        val b = observation(second)
        val limit = series.reachesLimit(number, a)
        return when {
            limit != series.reachesLimit(number, b) -> if (limit) first else second
            // The reference of a repeated level is the run of the cold system.
            number == 1 && series.plan.parameter == StepParameter.REPEAT -> first
            else -> if (a.snrDb > b.snrDb) first else second
        }
    }
}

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

    /** True when the last planned step was played. */
    private val allPlayed: Boolean
        get() = when (plan.parameter) {
            StepParameter.REPEAT -> _points.size >= plan.repeats
            StepParameter.LEVEL -> _points.lastOrNull().let { it != null && it.levelDbfs >= plan.stopDbfs - 1e-6 }
        }

    /** True when no further step will be played. */
    val finished: Boolean get() = nextLevel() == null

    /** Level of the next step, null when the series is complete or stopped. */
    fun nextLevel(): Double? {
        if (stop != null || allPlayed || _points.size >= StepPlan.MAX_STEPS) return null
        val last = _points.lastOrNull()
        return when (plan.parameter) {
            StepParameter.REPEAT -> plan.repeatLevelDbfs
            StepParameter.LEVEL -> if (last == null) plan.startDbfs else min(last.levelDbfs + stepAfter(last), plan.stopDbfs)
        }
    }

    /** The step size after [point]: halved (down to 0.5 dB) when a value came close to its limit. */
    private fun stepAfter(point: StepPoint): Double {
        if (!plan.fineSteps) return plan.stepDb
        val near = activeLimits.any { l ->
            // Noise near a limit says nothing about the next, louder step.
            val v = if (l.metric.isCompression) point[l.metric] else observations[point.number - 1].certain(l.metric)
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
            StepObservation(o.levelDbfs, o.timeSec, o.frequencies, o.gainDb, o.metrics + (StepMetric.OUTPUT_LEVEL to output + db), o.certain, o.inputPeakDbfs, o.snrDb, o.excessNoiseDb)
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
        // Over the limit, but not with the part that is certainly no noise: doesn't count.
        val inNoise = activeLimits.filter { l ->
            val certain = observation.certain[l.metric]
            (metrics[l.metric] ?: Double.NaN) >= l.threshold && certain != null && !(certain >= l.threshold)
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

    /**
     * True when [observation], just measured as step [number], looks disturbed, so it should be measured
     * again before it counts: suddenly much noisier than the step before (a door, a voice), or with a
     * part of the signal missing (a dropout). A step that reaches a limit needs less of a sign, because
     * a disturbance would end the series there. A limit without any such sign is taken as it is, and so
     * is one for compression: noise hardly moves it, but a system that gives in while the signal plays
     * looks a little unsteady.
     *
     * The first step has nothing before it; there the silence around the signal has to do. Reverberation
     * and distortion raise it as well, so only a clear excess counts. See also [firstStepDroppedOut].
     */
    fun disturbed(number: Int, observation: StepObservation): Boolean {
        val before = observations.getOrNull(number - 2) ?: return observation.excessNoiseDb >= NOISE_JUMP_DB
        val jump = expectedSnrDb(before, observation) - observation.snrDb
        if (jump >= NOISE_JUMP_DB || droppedOut(before, observation)) return true
        return jump >= NOISE_JUMP_AT_LIMIT_DB && reachesLimit(number, observation) { !it.metric.isCompression }
    }

    /** True when [observation] as step [number] would stop the series, by one of the limits to [count]. */
    fun reachesLimit(number: Int, observation: StepObservation, count: (StepLimit) -> Boolean = { true }): Boolean {
        val p = point(number, observation, if (number == 1) observation else observations.first())
        return p.clipped || activeLimits.any { count(it) && overLimit(p, it) }
    }

    /**
     * True when the second step, just added, shows that a part of the first one was missing: its response
     * can't be the reference for the compression then, and the series has to begin again.
     */
    fun firstStepDroppedOut(): Boolean = observations.size == 2 && droppedOut(before = observations[1], now = observations[0])

    /**
     * The signal-to-noise ratio [now] should have after the step [before]. As long as the background noise
     * sets it, it rises with the output. Later it is the system itself (a lossy codec, the clock), and stays.
     */
    private fun expectedSnrDb(before: StepObservation, now: StepObservation): Double {
        if (!(before.excessNoiseDb < NOISE_LIMITED_DB)) return before.snrDb
        return before.snrDb + now.levelDbfs - before.levelDbfs + median(now.gainDb) - median(before.gainDb)
    }

    private fun median(db: DoubleArray): Double = db.filter { it.isFinite() }.sorted().let { if (it.isEmpty()) Double.NaN else it[it.size / 2] }

    /**
     * A coherent part of the response far quieter than in the step [before]. A speaker can lose as much
     * gain as the level went up (then it plays no louder), but not suddenly far more. Notches and the
     * ends of the range, where noise moves the curve around, don't count.
     */
    private fun droppedOut(before: StepObservation, now: StepObservation): Boolean {
        val f = now.frequencies
        val gain = if (before.frequencies.size == f.size) before.gainDb else PositionAverage.interpolate(before.frequencies, before.gainDb, f)
        val usual = median(gain)
        val allowed = DROPOUT_DB + max(0.0, now.levelDbfs - before.levelDbfs)
        var from = -1
        for (i in f.indices) {
            val missing = gain[i] >= usual - NOTCH_DB && gain[i] - now.gainDb[i] > allowed
            if (!missing) from = -1
            else {
                if (from < 0) from = i
                if (f[i] / f[from] >= DROPOUT_WIDTH) return true
            }
        }
        return false
    }

    /**
     * True when two measurements of the same step came out alike: then neither was disturbed, it just
     * is this way at this level (a neighbour started to mow, a limiter pumps).
     */
    fun alike(a: StepObservation, b: StepObservation): Boolean =
        !(abs(a.snrDb - b.snrDb) >= NOISE_JUMP_AT_LIMIT_DB) && !droppedOut(a, b) && !droppedOut(b, a)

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
        return StepSummary(plan.parameter, pts, lastClean, reached, stop, complete = stop == null && allPlayed)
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
        // A step before that already read as much from noise alone says nothing about where it was reached.
        if (!va.isFinite() || va >= limit.threshold) return b.x
        val t = ((limit.threshold - va) / (vb - va)).coerceIn(0.0, 1.0)
        return a.x + t * (b.x - a.x)
    }

    companion object {
        /** Input peak from which the microphone counts as clipped. */
        const val CLIP_DBFS = -0.5

        /** A value must be this many times its noise-only reading to be certain. */
        const val NOISE_MARGIN = 2.0

        /** Falling this far short of the expected signal-to-noise ratio is a disturbance ([disturbed]). */
        const val NOISE_JUMP_DB = 10.0

        /** The same for a step that reaches a limit. */
        const val NOISE_JUMP_AT_LIMIT_DB = 3.0

        /** Up to this excess ([StepObservation.excessNoiseDb]) the background noise sets the signal-to-noise ratio. */
        private const val NOISE_LIMITED_DB = 6.0

        /** A dropout: this much quieter than the step before, over at least [DROPOUT_WIDTH] (a frequency ratio). */
        const val DROPOUT_DB = 10.0
        private val DROPOUT_WIDTH = Math.pow(2.0, 1.0 / 12.0)

        /** Frequencies this far below the median response are left out of the search for dropouts. */
        private const val NOTCH_DB = 20.0
        const val LOW_HZ = 200.0
        const val HIGH_HZ = 2_000.0
    }
}
