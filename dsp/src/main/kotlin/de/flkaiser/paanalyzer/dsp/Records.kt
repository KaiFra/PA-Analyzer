package de.flkaiser.paanalyzer.dsp

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * One object per measurement type that turns the tool's result into a [MeasurementRecord]
 * (and back, for the types that can be opened in their tool again).
 */

/** Formatting shared by the record builders; numbers in setups and texts always with a '.'. */
object RecordText {
    fun hz(f: Double): String = when {
        !f.isFinite() -> "-"
        f >= 1000 -> {
            val k = f / 1000
            if (abs(k - k.roundToInt()) < 0.005) "${k.roundToInt()} kHz" else String.format(Locale.ROOT, "%.2f kHz", k).replace(Regex("0+ kHz$"), " kHz")
        }
        else -> if (abs(f - f.roundToInt()) < 0.05) "${f.roundToInt()} Hz" else String.format(Locale.ROOT, "%.1f Hz", f)
    }

    fun num(v: Double, decimals: Int = 1): String = if (v.isFinite()) String.format(Locale.ROOT, "%.${decimals}f", v) else "-"

    /** "3 s", "2.5 s". */
    fun seconds(v: Double): String = if (abs(v - v.roundToInt()) < 1e-9) "${v.roundToInt()} s" else "${num(v)} s"

    fun sweep(startHz: Double, endHz: Double, durationSec: Double, levelDbfs: Double): String =
        "${hz(startHz)}-${hz(endHz)}, ${seconds(durationSec)}, ${num(levelDbfs)} dBFS"
}

/** Frequency response (sweep) measurements; they open in the frequency response tool again. */
object FrequencyResponseRecords {
    val TYPE = MeasurementType.FREQUENCY_RESPONSE

    fun from(doc: MeasurementDocument, recordingWav: ByteArray? = null, notes: String = ""): MeasurementRecord {
        val r = doc.result
        val s = r.settings
        val f = r.frequencies
        val setup = buildList {
            add(SetupEntry("Sweep", RecordText.sweep(s.startHz, s.endHz, s.durationSec, s.levelDbfs)))
            add(SetupEntry("Averages", s.averages.toString()))
            add(SetupEntry("Sample rate", "${s.sampleRate} Hz"))
            add(SetupEntry("Impulse window", "${RecordText.num(s.irWindowMs, 0)} ms"))
            add(SetupEntry("Smoothing", s.smoothing.label))
            add(SetupEntry("Harmonics", "up to H${s.maxHarmonic}"))
            add(SetupEntry("Rub & buzz from", "order ${s.rubBuzzStartOrder}"))
            add(SetupEntry("Microphone calibration", r.calibration ?: "none"))
        }
        val midThd = f.indices.filter { f[it] in PositionAverage.ALIGN_FROM_HZ..PositionAverage.ALIGN_TO_HZ && r.thdDb[it].isFinite() }
            .map { dbToPercent(r.thdDb[it]) }
        val values = buildList {
            add(ResultValue("mid_level", "Level 200 Hz-2 kHz", PositionAverage.midLevel(f, r.fundamentalDb), "dB"))
            add(ResultValue("thd_mid", "THD 200 Hz-2 kHz", if (midThd.isEmpty()) Double.NaN else midThd.average(), "%", decimals = 2))
            add(ResultValue("delay", "Delay", r.delayMs, "ms"))
            add(ResultValue("ir_snr", "Impulse response SNR", r.irSnrDb, "dB", decimals = 0))
            add(ResultValue("input_peak", "Input peak", r.inputPeakDbfs, "dBFS"))
            r.warnings.forEachIndexed { i, w -> add(ResultValue.text("warning${i + 1}", "Warning", w)) }
        }
        val curves = buildList {
            add(ResultCurve("fundamental", "Fundamental", Quantity.LEVEL, f, r.fundamentalDb, CurveRoleId.MEASURED, primary = true))
            add(ResultCurve("thd_level", "THD", Quantity.LEVEL, f, DoubleArray(f.size) { r.fundamentalDb[it] + r.thdDb[it] }, CurveRoleId.DISTORTION))
            add(ResultCurve("thd", "THD", Quantity.DISTORTION, f, r.thdDb, CurveRoleId.DISTORTION, primary = true))
            for (h in r.harmonics) add(ResultCurve("h${h.order}", "H${h.order}", Quantity.DISTORTION, f, h.levelDb, CurveRoleId.HARMONIC))
            val rb = r.rubBuzz
            if (rb.size > 0) {
                add(ResultCurve("rb_rms", "Rub & buzz RMS", Quantity.RUB_BUZZ, rb.frequencies, rb.rmsDb, CurveRoleId.RUB_BUZZ_RMS, primary = true))
                add(ResultCurve("rb_peak", "Rub & buzz peak", Quantity.RUB_BUZZ, rb.frequencies, rb.peakDb, CurveRoleId.RUB_BUZZ_PEAK))
                add(ResultCurve("rb_noise", "Rub & buzz noise floor", Quantity.RUB_BUZZ, rb.frequencies, rb.noiseFloorDb, CurveRoleId.NOISE_FLOOR))
            }
        }
        val attachments = buildList {
            add(Attachment(Attachment.DATA, MeasurementFile.write(doc).toByteArray(Charsets.UTF_8)))
            if (recordingWav != null) add(Attachment(Attachment.RECORDING, recordingWav))
        }
        return MeasurementRecord(TYPE, doc.name, doc.createdAtMillis, setup, values, curves, attachments, notes)
    }

    /** The measurement for the frequency response tool, from the record's data file. */
    fun document(record: MeasurementRecord): MeasurementDocument {
        val data = record.attachment(Attachment.DATA) ?: throw MeasurementFileException("The measurement has no data file.")
        val doc = MeasurementFile.read(data.toString(Charsets.UTF_8))
        return MeasurementDocument(record.name, record.createdAtMillis, doc.result)
    }
}

/** Room surveys; they open in the room map again. Curves are the averages over all points per octave band. */
object RoomRecords {
    val TYPE = MeasurementType.ROOM_MAP

    fun from(survey: RoomSurvey, notes: String = ""): MeasurementRecord {
        val points = survey.points
        val bands = RoomAcoustics.OCTAVE_BANDS.filter { band -> points.any { it.analysis.bands.containsKey(band) } }
        val x = DoubleArray(bands.size) { bands[it].toDouble() }
        fun mean(q: RoomQuantity) = DoubleArray(bands.size) { i ->
            val v = points.map { q.at(it, BandSelection.Octave(bands[i])) }.filter { !it.isNaN() }
            when {
                v.isEmpty() -> Double.NaN
                q == RoomQuantity.LEVEL -> powerToDb(v.sumOf { Math.pow(10.0, it / 10.0) } / v.size)
                else -> v.average()
            }
        }
        fun mid(q: RoomQuantity): Double = points.map { q.at(it, BandSelection.Overall) }.filter { !it.isNaN() }.let { if (it.isEmpty()) Double.NaN else it.average() }
        val levels = points.map { RoomQuantity.LEVEL.at(it, BandSelection.Overall) }.filter { !it.isNaN() }
        val modes = survey.modes()
        val curves = buildList {
            if (bands.isNotEmpty()) {
                add(ResultCurve("rt60", "RT60", Quantity.REVERBERATION, x, mean(RoomQuantity.RT60), CurveRoleId.MEASURED, primary = true))
                add(ResultCurve("edt", "EDT", Quantity.REVERBERATION, x, mean(RoomQuantity.EDT), CurveRoleId.OTHER))
                add(ResultCurve("c80", "C80", Quantity.CLARITY, x, mean(RoomQuantity.C80), CurveRoleId.MEASURED, primary = true))
                add(ResultCurve("c50", "C50", Quantity.CLARITY, x, mean(RoomQuantity.C50), CurveRoleId.OTHER))
                add(ResultCurve("d50", "D50", Quantity.DEFINITION, x, mean(RoomQuantity.D50), CurveRoleId.MEASURED, primary = true))
                add(ResultCurve("band_level", "Octave band level", Quantity.LEVEL, x, mean(RoomQuantity.LEVEL), CurveRoleId.OTHER))
            }
            val low = points.map { it.lowFrequency }.filter { it.size == RoomModes.GRID.size }
            if (low.isNotEmpty()) {
                add(ResultCurve("low_frequency", "Low frequencies (average)", Quantity.LEVEL, RoomModes.GRID, RoomModes.average(low), CurveRoleId.MEASURED, primary = true))
            }
        }
        val values = buildList {
            add(ResultValue("points", "Measuring points", points.size.toDouble(), decimals = 0))
            add(ResultValue("rt60_mid", "RT60 (500 Hz-1 kHz)", mid(RoomQuantity.RT60), "s", decimals = 2))
            add(ResultValue("edt_mid", "EDT (500 Hz-1 kHz)", mid(RoomQuantity.EDT), "s", decimals = 2))
            add(ResultValue("c80_mid", "C80 (500 Hz-1 kHz)", mid(RoomQuantity.C80), "dB"))
            add(ResultValue("c50_mid", "C50 (500 Hz-1 kHz)", mid(RoomQuantity.C50), "dB"))
            add(ResultValue("d50_mid", "D50 (500 Hz-1 kHz)", mid(RoomQuantity.D50), "%", decimals = 0))
            add(ResultValue("level_spread", "Level spread", if (levels.size < 2) Double.NaN else levels.max() - levels.min(), "dB"))
            if (modes.isNotEmpty()) add(ResultValue.text("modes", "Room modes", modes.joinToString(", ") { RoomModes.label(it.frequencyHz) }))
        }
        val setup = listOf(
            SetupEntry("Points", "${points.size} (${points.count { it.tracked }} tracked by the camera)"),
            SetupEntry("Speaker position", if (survey.speaker == null) "not marked" else "marked"),
        )
        val data = Attachment(Attachment.DATA, RoomSurveyFile.write(survey).toByteArray(Charsets.UTF_8))
        return MeasurementRecord(TYPE, survey.name, survey.createdAtMillis, setup, values, curves, listOf(data), notes)
    }

    fun survey(record: MeasurementRecord): RoomSurvey {
        val data = record.attachment(Attachment.DATA) ?: throw MeasurementFileException("The room survey has no data file.")
        return RoomSurveyFile.read(data.toString(Charsets.UTF_8)).copy(name = record.name)
    }
}

/** Sub/top alignment results. */
object AlignmentRecords {
    val TYPE = MeasurementType.ALIGNMENT

    fun from(result: AlignmentResult, name: String, createdAtMillis: Long, setup: List<SetupEntry>): MeasurementRecord {
        val f = result.frequencies
        val first = AlignSource.FIRST.label
        val second = AlignSource.SECOND.label
        val curves = listOf(
            ResultCurve("sub", first, Quantity.LEVEL, f, result.firstDb, CurveRoleId.SUB),
            ResultCurve("top", second, Quantity.LEVEL, f, result.secondDb, CurveRoleId.TOP),
            ResultCurve("sum_before", "Sum before", Quantity.LEVEL, f, result.sumBeforeDb, CurveRoleId.BEFORE),
            ResultCurve("sum_after", "Sum aligned", Quantity.LEVEL, f, result.sumAfterDb, CurveRoleId.AFTER, primary = true),
        )
        val values = buildList {
            add(ResultValue("delay", "Delay", result.delayMs, "ms", decimals = 2))
            add(ResultValue.text("delay_on", "Delay on", result.delaySource.label))
            add(ResultValue("delay_m", "Delay as distance", result.delayMeters, "m", decimals = 2))
            add(ResultValue.text("polarity", "Polarity of the $second", if (result.invertSecond) "Invert" else "Normal"))
            add(ResultValue("crossover", "Crossover" + if (result.crossoverDetected) " (found)" else " (set)", result.crossoverHz, "Hz", decimals = 0))
            add(ResultValue("arrival", "Arrival $second - $first", result.arrivalDifferenceMs, "ms", decimals = 2))
            add(ResultValue("sum_before", "Summation before", result.summationBefore * 100, "%", decimals = 0))
            add(ResultValue("sum_after", "Summation aligned", result.summationAfter * 100, "%", decimals = 0))
            add(ResultValue("gain_before", "Gain at crossover before", result.crossoverGainBeforeDb, "dB"))
            add(ResultValue("gain_after", "Gain at crossover aligned", result.crossoverGainAfterDb, "dB"))
            result.warnings.forEachIndexed { i, w -> add(ResultValue.text("warning${i + 1}", "Warning", w)) }
        }
        return MeasurementRecord(TYPE, name, createdAtMillis, setup, values, curves)
    }
}

/** Max level tests: compression, distortion and output of each step over the drive level. */
object MaxLevelRecords {
    val TYPE = MeasurementType.MAX_LEVEL

    fun from(result: MaxLevelResult, settings: MaxLevelSettings, name: String, createdAtMillis: Long, sampleRate: Int): MeasurementRecord {
        val steps = result.steps
        val x = DoubleArray(steps.size) { steps[it].levelDbfs }
        fun curve(key: String, label: String, q: Quantity, role: CurveRoleId, primary: Boolean = false, v: (LevelStep) -> Double) =
            ResultCurve(key, label, q, x, DoubleArray(steps.size) { v(steps[it]) }, role, primary)
        val curves = listOf(
            curve("compression", "Compression", Quantity.COMPRESSION, CurveRoleId.MEASURED, primary = true) { it.compressionDb },
            curve("compression_low", "Compression < 200 Hz", Quantity.COMPRESSION, CurveRoleId.SUB) { it.lowCompressionDb },
            curve("compression_mid", "Compression 200 Hz-2 kHz", Quantity.COMPRESSION, CurveRoleId.OTHER) { it.midCompressionDb },
            curve("compression_high", "Compression > 2 kHz", Quantity.COMPRESSION, CurveRoleId.TOP) { it.highCompressionDb },
            curve("thd", "THD (average)", Quantity.DISTORTION_PER_STEP, CurveRoleId.DISTORTION, primary = true) { it.thdPercent },
            curve("thd_max", "THD (worst)", Quantity.DISTORTION_PER_STEP, CurveRoleId.HARMONIC) { it.maxThdPercent },
            curve("output", "Output level", Quantity.OUTPUT_LEVEL, CurveRoleId.MEASURED, primary = true) { it.levelDbfs + it.responseDb },
        )
        val values = buildList {
            add(ResultValue("max_clean", "Highest clean step", result.maxCleanDbfs ?: Double.NaN, "dBFS"))
            add(ResultValue("compression_start", "Compression from", result.compressionStartDbfs ?: Double.NaN, "dBFS"))
            add(ResultValue("distortion_start", "Distortion from", result.distortionStartDbfs ?: Double.NaN, "dBFS"))
            add(ResultValue.text("limited_by", "Limited by", result.limitedBy ?: "Nothing within the tested range"))
            add(ResultValue("steps", "Steps measured", steps.size.toDouble(), decimals = 0))
            if (steps.any { it.clipped }) add(ResultValue.text("clipped", "Warning", "The microphone input clipped"))
        }
        val setup = listOf(
            SetupEntry("Levels", "${RecordText.num(settings.startDbfs)} to ${RecordText.num(settings.stopDbfs)} dBFS in ${RecordText.num(settings.stepDb)} dB steps"),
            SetupEntry("Sweep", "${RecordText.hz(settings.startHz)}-${RecordText.hz(settings.endHz)}, ${RecordText.seconds(settings.sweepSec)}"),
            SetupEntry("Limits", "${RecordText.num(settings.compressionLimitDb)} dB compression, ${RecordText.num(settings.thdLimitPercent)} % THD"),
            SetupEntry("Sample rate", "$sampleRate Hz"),
        )
        return MeasurementRecord(TYPE, name, createdAtMillis, setup, values, curves)
    }
}

/** A snapshot of the live transfer function. Magnitude and phase are blanked where the coherence is too low, as plotted. */
object TransferRecords {
    val TYPE = MeasurementType.TRANSFER_FUNCTION

    fun from(estimate: TransferEstimate, minCoherence: Double, name: String, createdAtMillis: Long, setup: List<SetupEntry>): MeasurementRecord {
        val f = estimate.frequencies
        val coherent = BooleanArray(f.size) { estimate.coherence[it] >= minCoherence }
        val curves = listOf(
            ResultCurve("magnitude", "Magnitude", Quantity.LEVEL, f, estimate.magnitudeWhereCoherent(minCoherence), CurveRoleId.MEASURED, primary = true),
            ResultCurve("phase", "Phase", Quantity.PHASE, f, DoubleArray(f.size) { if (coherent[it]) estimate.phaseDeg[it] else Double.NaN }, CurveRoleId.PHASE, primary = true),
            ResultCurve("coherence", "Coherence", Quantity.COHERENCE, f, DoubleArray(f.size) { estimate.coherence[it] * 100 }, CurveRoleId.COHERENCE, primary = true),
        )
        val values = buildList {
            estimate.delay?.let { d ->
                add(ResultValue("delay", "Delay", d.ms, "ms", decimals = 2))
                add(ResultValue("delay_confidence", "Delay confidence", d.confidenceDb, "dB", decimals = 0))
            }
            add(ResultValue("blocks", "Blocks averaged", estimate.blocks.toDouble(), decimals = 0))
        }
        return MeasurementRecord(TYPE, name, createdAtMillis, setup + SetupEntry("Minimum coherence", "${RecordText.num(minCoherence * 100, 0)} %"), values, curves)
    }
}

/** The frequencies the feedback finder found, with the spectrum at the moment of saving. */
object FeedbackRecords {
    val TYPE = MeasurementType.FEEDBACK

    fun from(
        found: List<RingingFrequency>,
        frequencies: DoubleArray,
        levelDb: DoubleArray,
        settings: FeedbackSettings,
        name: String,
        createdAtMillis: Long,
    ): MeasurementRecord {
        val curves = buildList {
            if (frequencies.isNotEmpty()) add(ResultCurve("spectrum", "Spectrum", Quantity.LEVEL, frequencies, levelDb, CurveRoleId.MEASURED, primary = true))
        }
        val values = buildList {
            add(ResultValue("count", "Ringing frequencies", found.size.toDouble(), decimals = 0))
            found.sortedBy { it.frequencyHz }.forEachIndexed { i, r ->
                val note = r.note?.let { " ($it)" } ?: ""
                add(
                    ResultValue.text(
                        "ring${i + 1}",
                        RecordText.hz(r.frequencyHz) + note,
                        "notch -${RecordText.num(r.depthDb, 0)} dB, Q ${RecordText.num(settings.notchQ)}, rang ${r.count}×",
                    ),
                )
            }
        }
        val setup = listOf(
            SetupEntry("Range", "${RecordText.hz(settings.minHz)}-${RecordText.hz(settings.maxHz)}"),
            SetupEntry("Prominence", "${RecordText.num(settings.prominenceDb)} dB for ${RecordText.num(settings.holdSec)} s"),
            SetupEntry("Notches", "${RecordText.num(settings.firstDepthDb)} dB deep, +${RecordText.num(settings.stepDb)} dB per repeat, max ${RecordText.num(settings.maxDepthDb)} dB, Q ${RecordText.num(settings.notchQ)}"),
        )
        return MeasurementRecord(TYPE, name, createdAtMillis, setup, values, curves)
    }
}

/** A sound level log (DIN 15905-5): levels of every second over time and the assessment values. */
object SoundLevelRecords {
    val TYPE = MeasurementType.SOUND_LEVEL

    fun from(log: LevelLog, name: String, createdAtMillis: Long, setup: List<SetupEntry>): MeasurementRecord {
        val seconds = log.entries
        val start = seconds.firstOrNull()?.epochSec ?: 0L
        val x = DoubleArray(seconds.size) { (seconds[it].epochSec - start).toDouble() }
        val curves = if (seconds.isEmpty()) emptyList() else listOf(
            ResultCurve("laeq_1s", "LAeq 1 s", Quantity.SOUND_LEVEL, x, DoubleArray(seconds.size) { seconds[it].laeqDb }, CurveRoleId.MEASURED, primary = true),
            ResultCurve("lafmax", "LAFmax", Quantity.SOUND_LEVEL, x, DoubleArray(seconds.size) { seconds[it].lafMaxDb }, CurveRoleId.OTHER),
            ResultCurve("lcpeak", "LCpeak", Quantity.SOUND_LEVEL, x, DoubleArray(seconds.size) { seconds[it].lcPeakDb }, CurveRoleId.OTHER),
        )
        val blocks = log.blocks()
        val values = listOf(
            ResultValue("laeq_total", "LAeq (whole log)", log.totalLaeq(), "dB(A)"),
            ResultValue("laeq_30_max", "Loudest 30 min LAeq", blocks.maxOfOrNull { it.laeqDb } ?: Double.NaN, "dB(A)"),
            ResultValue("lcpeak_max", "LCpeak max", log.maxLcPeak(), "dB(C)"),
            ResultValue("duration", "Duration", seconds.size / 60.0, "min", decimals = 0),
        )
        val data = Attachment(Attachment.DATA, log.toCsv().toByteArray(Charsets.UTF_8))
        return MeasurementRecord(TYPE, name, createdAtMillis, setup, values, curves, listOf(data))
    }
}
