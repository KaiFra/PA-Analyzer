package de.flkaiser.audioanalyzer.dsp

/**
 * Multitone measurements in a database. The relative distortion is a [Quantity.DISTORTION] curve,
 * so it overlays with the THD of a sweep in comparisons; the fundamental overlays with frequency responses.
 */
object MultitoneRecords {
    val TYPE = MeasurementType.MULTITONE

    fun from(result: MultitoneResult, name: String, createdAtMillis: Long, recordingWav: ByteArray? = null, notes: String = ""): MeasurementRecord {
        val s = result.settings
        val f = result.frequencies
        val setup = buildList {
            add(SetupEntry("Tones", "${f.size}, ${s.tonesPerOctave} per octave, ${RecordText.hz(f.first())}-${RecordText.hz(f.last())}"))
            add(SetupEntry("Level", "${RecordText.num(result.levelDbfs)} dBFS RMS"))
            add(SetupEntry("Crest factor", "${RecordText.num(result.crestFactorDb)} dB"))
            add(SetupEntry("Period", "${RecordText.seconds(s.periodSec)} (${s.periodSamples} samples, ${RecordText.num(s.binHz, 2)} Hz bins)"))
            add(SetupEntry("Averages", s.averages.toString()))
            add(SetupEntry("Sample rate", "${s.sampleRate} Hz"))
            add(SetupEntry("Microphone calibration", result.calibration ?: "none"))
        }
        val values = buildList {
            add(ResultValue("total_distortion", "Total distortion", result.totalDistortionPercent, "%", decimals = 2))
            add(ResultValue("distortion_mid", "Distortion 200 Hz-2 kHz", result.distortionPercent(200.0, 2_000.0), "%", decimals = 2))
            add(ResultValue("noise_limit", "Noise limit", result.noiseLimitPercent, "%", decimals = 3))
            add(ResultValue("clock", "Clock offset", result.clockPpm, "ppm"))
            add(ResultValue("input_peak", "Input peak", result.inputPeakDbfs, "dBFS"))
            result.warnings.forEachIndexed { i, w -> add(ResultValue.text("warning${i + 1}", "Warning", w)) }
        }
        val curves = listOf(
            ResultCurve("fundamental", "Fundamental", Quantity.LEVEL, f, result.fundamentalDb, CurveRoleId.MEASURED, primary = true),
            ResultCurve("distortion", "Multitone distortion", Quantity.LEVEL, f, result.distortionDb, CurveRoleId.DISTORTION),
            ResultCurve("noise", "Noise floor", Quantity.LEVEL, f, result.noiseDb, CurveRoleId.NOISE_FLOOR),
            ResultCurve("distortion_rel", "Multitone distortion", Quantity.DISTORTION, f, result.relativeDistortionDb, CurveRoleId.DISTORTION, primary = true),
            ResultCurve("noise_rel", "Noise floor", Quantity.DISTORTION, f, result.relativeNoiseDb, CurveRoleId.NOISE_FLOOR),
        )
        val attachments = buildList {
            add(Attachment(Attachment.DATA, MultitoneFile.write(MultitoneDocument(name, createdAtMillis, result)).toByteArray(Charsets.UTF_8)))
            if (recordingWav != null) add(Attachment(Attachment.RECORDING, recordingWav))
        }
        return MeasurementRecord(TYPE, name, createdAtMillis, setup, values, curves, attachments, notes)
    }

    /** The full result (with the spectrum) from the record's data file. */
    fun result(record: MeasurementRecord): MultitoneResult {
        val data = record.attachment(Attachment.DATA) ?: throw MeasurementFileException("The multitone measurement has no data file.")
        return MultitoneFile.read(data.toString(Charsets.UTF_8)).result
    }
}
