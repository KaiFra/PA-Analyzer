package de.flkaiser.audioanalyzer.dsp

/** What a [StepSeries] keeps of one step for the record: its curves and its data file. */
class StepData(
    val frequencies: DoubleArray,
    /** Response relative to the drive, dB. */
    val responseDb: DoubleArray,
    /** Distortion relative to the response, dB. */
    val distortionDb: DoubleArray,
    /** The step as the measurement's own file (CSV), so it can be opened in its tool. */
    val dataFile: ByteArray,
    /** Rub & buzz of a sweep (RMS re fundamental, dB) over its own frequencies; empty for other measurements. */
    val rubBuzzFrequencies: DoubleArray = DoubleArray(0),
    val rubBuzzDb: DoubleArray = DoubleArray(0),
) {
    companion object {
        fun sweep(result: MeasurementResult, name: String, createdAtMillis: Long) = StepData(
            result.frequencies, result.fundamentalDb, result.thdDb,
            MeasurementFile.write(MeasurementDocument(name, createdAtMillis, result)).toByteArray(Charsets.UTF_8),
            result.rubBuzz.frequencies, result.rubBuzz.rmsDb,
        )

        fun multitone(result: MultitoneResult, name: String, createdAtMillis: Long) = StepData(
            result.frequencies, result.fundamentalDb, result.relativeDistortionDb,
            MultitoneFile.write(MultitoneDocument(name, createdAtMillis, result)).toByteArray(Charsets.UTF_8),
        )
    }
}

/**
 * Stepped measurements: one record per series. Curves over the stepped parameter (drive level, or
 * time for repeated runs) sum the series up; each step adds its response and distortion over
 * frequency as curves with [ResultCurve.step] set (keys "step3.fundamental", "step3.thd"), and its
 * data file as "step03.csv".
 */
object SteppedRecords {
    val TYPE = MeasurementType.STEPPED

    /** Name of the data file of step [number] (from 1). */
    fun stepFile(number: Int): String = "step%02d.csv".format(number)

    fun from(
        summary: StepSummary,
        plan: StepPlan,
        kind: StepKind,
        steps: List<StepData>,
        name: String,
        createdAtMillis: Long,
        setup: List<SetupEntry>,
        stoppedByHand: Boolean = false,
        /** Unit of the distortion values in the texts (stop reason, limits). */
        distortionUnit: DistortionUnit = DistortionUnit.PERCENT,
    ): MeasurementRecord {
        val points = summary.points
        val overTime = summary.parameter == StepParameter.REPEAT
        val x = DoubleArray(points.size) { points[it].x }
        val compression = if (overTime) Quantity.COMPRESSION_OVER_TIME else Quantity.COMPRESSION
        val distortion = if (overTime) Quantity.DISTORTION_OVER_TIME else Quantity.DISTORTION_PER_STEP
        val output = if (overTime) Quantity.OUTPUT_OVER_TIME else Quantity.OUTPUT_LEVEL
        fun curve(key: String, label: String, q: Quantity, role: CurveRoleId, primary: Boolean = false, v: (StepPoint) -> Double) =
            ResultCurve(key, label, q, x, DoubleArray(points.size) { v(points[it]) }, role, primary)
        val distortionMetric = if (kind == StepKind.MULTITONE) StepMetric.MULTITONE_DISTORTION else StepMetric.THD
        val distortionKey = if (kind == StepKind.MULTITONE) "distortion_rel" else "thd"
        val curves = buildList {
            add(curve("compression", "Compression", compression, CurveRoleId.MEASURED, primary = true) { it[StepMetric.COMPRESSION] })
            add(curve("compression_low", "Compression < 200 Hz", compression, CurveRoleId.SUB) { it.lowCompressionDb })
            add(curve("compression_mid", "Compression 200 Hz-2 kHz", compression, CurveRoleId.OTHER) { it.midCompressionDb })
            add(curve("compression_high", "Compression > 2 kHz", compression, CurveRoleId.TOP) { it.highCompressionDb })
            if (kind == StepKind.MULTITONE) {
                add(curve("distortion", "Multitone distortion", distortion, CurveRoleId.DISTORTION, primary = true) { it[StepMetric.MULTITONE_DISTORTION] })
                add(curve("distortion_max", "Multitone distortion (worst tone)", distortion, CurveRoleId.HARMONIC) { it[StepMetric.MULTITONE_DISTORTION_MAX] })
            } else {
                add(curve("thd", "THD (average)", distortion, CurveRoleId.DISTORTION, primary = true) { it[StepMetric.THD] })
                add(curve("thd_max", "THD (worst)", distortion, CurveRoleId.HARMONIC) { it[StepMetric.THD_MAX] })
                for (h in listOf(StepMetric.H2, StepMetric.H3, StepMetric.H4, StepMetric.H5)) {
                    add(curve("${h.name.lowercase()}_max", "${h.name} (worst)", distortion, CurveRoleId.HARMONIC) { it[h] })
                }
                add(curve("rub_buzz", "Rub & buzz (worst)", distortion, CurveRoleId.RUB_BUZZ_RMS) { it[StepMetric.RUB_BUZZ] })
                add(curve("rub_buzz_peak", "Rub & buzz peak (worst)", distortion, CurveRoleId.RUB_BUZZ_PEAK) { it[StepMetric.RUB_BUZZ_PEAK] })
            }
            add(curve("output", "Output level", output, CurveRoleId.MEASURED, primary = true) { it[StepMetric.OUTPUT_LEVEL] })
            for ((i, step) in steps.withIndex()) {
                val n = i + 1
                val at = points.getOrNull(i)?.let { formatX(it.x, summary.parameter) } ?: "step $n"
                add(ResultCurve("step$n.fundamental", "Response $at", Quantity.LEVEL, step.frequencies, step.responseDb, CurveRoleId.MEASURED, step = n))
                add(ResultCurve("step$n.$distortionKey", "${distortionMetric.label} $at", Quantity.DISTORTION, step.frequencies, step.distortionDb, CurveRoleId.DISTORTION, step = n))
                if (step.rubBuzzDb.isNotEmpty()) {
                    add(ResultCurve("step$n.rb_rms", "Rub & buzz $at", Quantity.RUB_BUZZ, step.rubBuzzFrequencies, step.rubBuzzDb, CurveRoleId.RUB_BUZZ_RMS, step = n))
                }
            }
        }
        val values = buildList {
            val stop = summary.stop
            add(
                ResultValue.text(
                    "stopped_by", "Stopped by",
                    when {
                        stop != null -> stop.describe(summary.parameter, distortionUnit)
                        stoppedByHand -> "Stopped by hand"
                        else -> "All steps measured, no limit reached"
                    },
                ),
            )
            val clean = summary.lastClean
            if (!overTime) add(ResultValue("max_clean", "Clean up to", clean?.levelDbfs ?: Double.NaN, "dBFS"))
            add(ResultValue("output_clean", if (overTime) "Output level" else "Output level when clean", clean?.get(StepMetric.OUTPUT_LEVEL) ?: Double.NaN, "dB SPL", decimals = 0))
            if (overTime) points.lastOrNull()?.let { add(ResultValue("final_compression", "Compression of the last run", it[StepMetric.COMPRESSION], "dB")) }
            for ((metric, at) in summary.reached) {
                add(ResultValue("reached_${metric.name.lowercase()}", "${metric.label} limit reached at", at, summary.parameter.unit, decimals = if (overTime) 0 else 1))
            }
            add(ResultValue("steps", "Steps measured", points.size.toDouble(), decimals = 0))
            if (points.any { it.clipped }) add(ResultValue.text("clipped", "Warning", "The microphone input clipped"))
        }
        val stepping = when (plan.parameter) {
            StepParameter.LEVEL ->
                "Level ${RecordText.num(plan.startDbfs)} to ${RecordText.num(plan.stopDbfs)} dBFS in ${RecordText.num(plan.stepDb)} dB steps" +
                    if (plan.fineSteps) ", finer near a limit" else ""
            StepParameter.REPEAT -> "${plan.repeats} runs at ${RecordText.num(plan.repeatLevelDbfs)} dBFS, ${RecordText.seconds(plan.pauseSec)} pause"
        }
        val limits = plan.limitsFor(kind)
            .joinToString(", ") { "${it.metric.label} ${it.metric.format(it.threshold, distortionUnit)}" }
        val allSetup = listOf(SetupEntry("Stepping", stepping), SetupEntry("Stop at", limits.ifEmpty { "-" })) + setup
        val attachments = steps.mapIndexed { i, s -> Attachment(stepFile(i + 1), s.dataFile) }
        return MeasurementRecord(TYPE, name, createdAtMillis, allSetup, values, curves, attachments)
    }
}
