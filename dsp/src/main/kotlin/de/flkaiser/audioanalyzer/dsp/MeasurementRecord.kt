package de.flkaiser.audioanalyzer.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/*
 * The measurement database model, after the way Klippel dB-Lab organises measurements:
 * a database holds objects (a speaker, a position, a venue), each object holds measurements
 * of any type, and each measurement keeps its setup, its results and its raw data.
 *
 * Results are stored in a form every part of the app understands, so measurements of
 * different tools can be listed, compared and overlaid without knowing the tool:
 * curves ([ResultCurve]) with a [Quantity] that fixes their axes, and single numbers
 * ([ResultValue]). What a tool needs to open the measurement again goes into an
 * [Attachment] (for the sweep, its CSV file and the WAV recording).
 *
 * A new measurement type needs a [MeasurementType] and a function that turns its result
 * into a [MeasurementRecord] (see FrequencyResponseRecords and the other *Records objects).
 */

/** The x axis of a curve. */
enum class ResultAxis(val id: String, val label: String, val unit: String, val logarithmic: Boolean) {
    FREQUENCY("frequency", "Frequency", "Hz", logarithmic = true),

    /** Level of the test signal, e.g. the steps of a stepped measurement. */
    DRIVE_LEVEL("drive_level", "Drive level", "dBFS", logarithmic = false),
    TIME("time", "Time", "s", logarithmic = false),
    ;

    companion object {
        fun of(id: String): ResultAxis = entries.firstOrNull { it.id == id } ?: FREQUENCY
    }
}

/**
 * What the values of a curve are. Curves of the same quantity share both axes, so they can be
 * drawn in one chart, also across measurement types (a sweep's response next to a transfer
 * function). The [id] is what is stored; types may add quantities of their own.
 */
class Quantity(val id: String, val label: String, val unit: String, val axis: ResultAxis = ResultAxis.FREQUENCY) {
    override fun equals(other: Any?) = other is Quantity && other.id == id
    override fun hashCode() = id.hashCode()
    override fun toString() = id

    /** Distortion ratios in percent per step or over time (stepped measurements), shown in the [DistortionUnit] chosen. */
    val isDistortionRatio: Boolean get() = id == "distortion_step" || id == "distortion_time"

    companion object {
        /**
         * Level over frequency: frequency responses (dB SPL with a calibrated microphone), distortion
         * and noise at their absolute level, transfer function magnitude.
         */
        val LEVEL = Quantity("level", "Level", "dB")

        /** Distortion relative to the fundamental (THD, single harmonics, multitone distortion). */
        val DISTORTION = Quantity("distortion", "Distortion", "dB re fund.")

        /** Rub & buzz: high-order residual relative to the fundamental. */
        val RUB_BUZZ = Quantity("rub_buzz", "Rub & buzz", "dB re fund.")
        val PHASE = Quantity("phase", "Phase", "°")
        val COHERENCE = Quantity("coherence", "Coherence", "%")
        val REVERBERATION = Quantity("reverberation", "Reverberation time", "s")
        val CLARITY = Quantity("clarity", "Clarity", "dB")
        val DEFINITION = Quantity("definition", "Definition D50", "%")

        /** Stepped measurement over the level: how much the response falls short of the first step's. */
        val COMPRESSION = Quantity("compression", "Compression", "dB", ResultAxis.DRIVE_LEVEL)

        /** Stepped measurement over the level: distortion of each step (THD, multitone distortion). */
        val DISTORTION_PER_STEP = Quantity("distortion_step", "Distortion", "%", ResultAxis.DRIVE_LEVEL)

        /** Stepped measurement over the level: output level of each step at the microphone. */
        val OUTPUT_LEVEL = Quantity("output_level", "Output level", "dB SPL", ResultAxis.DRIVE_LEVEL)

        /** Repeated runs at one level, over the time since the first: compression, distortion, output level. */
        val COMPRESSION_OVER_TIME = Quantity("compression_time", "Compression", "dB", ResultAxis.TIME)
        val DISTORTION_OVER_TIME = Quantity("distortion_time", "Distortion", "%", ResultAxis.TIME)
        val OUTPUT_OVER_TIME = Quantity("output_time", "Output level", "dB SPL", ResultAxis.TIME)

        /** Sound level over time, e.g. LAeq of each minute. */
        val SOUND_LEVEL = Quantity("sound_level", "Sound level", "dB", ResultAxis.TIME)

        val KNOWN = listOf(LEVEL, DISTORTION, RUB_BUZZ, PHASE, COHERENCE, REVERBERATION, CLARITY, DEFINITION, COMPRESSION, DISTORTION_PER_STEP, OUTPUT_LEVEL, COMPRESSION_OVER_TIME, DISTORTION_OVER_TIME, OUTPUT_OVER_TIME, SOUND_LEVEL)

        /** The known quantity with [id], or one made from the stored label, unit and axis (written by a newer version). */
        fun of(id: String, label: String = id, unit: String = "", axis: ResultAxis = ResultAxis.FREQUENCY): Quantity =
            KNOWN.firstOrNull { it.id == id } ?: Quantity(id, label, unit, axis)
    }
}

/** What a curve stands for, so it gets the same colour and line style wherever it is drawn. */
enum class CurveRoleId { MEASURED, DISTORTION, HARMONIC, RUB_BUZZ_RMS, RUB_BUZZ_PEAK, NOISE_FLOOR, SUB, TOP, BEFORE, AFTER, PHASE, COHERENCE, OTHER }

/**
 * One curve of a measurement: [y] over [x]. [key] is unique within the measurement and the same for
 * the same curve in every measurement of a type ("fundamental", "thd", "h2"), so comparisons can match
 * them. [primary] curves are drawn by default when measurements are compared. In a series of runs
 * (stepped level), [step] numbers the run a curve belongs to (from 1); 0 is a curve of the whole measurement.
 */
class ResultCurve(
    val key: String,
    val label: String,
    val quantity: Quantity,
    val x: DoubleArray,
    val y: DoubleArray,
    val role: CurveRoleId = CurveRoleId.OTHER,
    val primary: Boolean = false,
    val step: Int = 0,
) {
    init {
        require(x.size == y.size) { "Curve $key: ${x.size} x values but ${y.size} y values" }
    }

    val isEmpty: Boolean get() = x.isEmpty()
}

/** A single result, e.g. "Delay 2.35 ms", or a text such as "Limited by distortion" ([text] set, [value] NaN). */
class ResultValue(
    val key: String,
    val label: String,
    val value: Double,
    val unit: String = "",
    val text: String? = null,
    /** Decimals shown. */
    val decimals: Int = 1,
) {
    /** A distortion ratio in percent (THD, multitone distortion), shown in the [DistortionUnit] chosen. */
    val isDistortion: Boolean get() = unit == "%" && key in DISTORTION_KEYS

    /** The value with its unit; distortion ratios in dB re fundamental when [distortion] says so. */
    fun format(locale: Locale = Locale.getDefault(), distortion: DistortionUnit = DistortionUnit.PERCENT): String = text ?: when {
        value.isNaN() -> "-"
        isDistortion && distortion == DistortionUnit.DB -> distortion.format(value, locale)
        unit.isEmpty() -> String.format(locale, "%.${decimals}f", value)
        else -> String.format(locale, "%.${decimals}f %s", value, unit)
    }

    companion object {
        fun text(key: String, label: String, text: String) = ResultValue(key, label, Double.NaN, text = text)

        /** Keys of the values that are distortion ratios (see [isDistortion]). */
        val DISTORTION_KEYS = setOf("thd_mid", "total_distortion", "distortion_mid", "noise_limit")
    }
}

/** A setting the measurement was taken with, as shown in the details (e.g. "Sweep" to "20 Hz-20 kHz, 3 s"). */
data class SetupEntry(val label: String, val value: String)

/** Raw data of a measurement, e.g. its recording, kept so it can be opened in its tool or analysed again. */
class Attachment(val name: String, val bytes: ByteArray) {
    companion object {
        /** The tool's own file format (CSV), enough to open the measurement in the tool again. */
        const val DATA = "data.csv"

        /** The microphone recording as WAV, to analyse the measurement again with other settings. */
        const val RECORDING = "recording.wav"
    }
}

/** What kind of measurement a record is; [id] is stored, [label] shown. Tools add their own. */
class MeasurementType(val id: String, val label: String) {
    override fun equals(other: Any?) = other is MeasurementType && other.id == id
    override fun hashCode() = id.hashCode()
    override fun toString() = id

    companion object {
        val FREQUENCY_RESPONSE = MeasurementType("frequency_response", "Frequency response")
        val MULTITONE = MeasurementType("multitone", "Multitone")
        val ROOM_MAP = MeasurementType("room_map", "Room map")
        val ALIGNMENT = MeasurementType("alignment", "Sub/top alignment")
        /** A series of sweeps or multitones at rising levels or repeated (see SteppedRecords). */
        val STEPPED = MeasurementType("stepped", "Stepped measurement")
        val TRANSFER_FUNCTION = MeasurementType("transfer_function", "Transfer function")
        val FEEDBACK = MeasurementType("feedback", "Feedback finder")
        val SOUND_LEVEL = MeasurementType("sound_level", "Sound level")

        val KNOWN = listOf(FREQUENCY_RESPONSE, MULTITONE, ROOM_MAP, ALIGNMENT, STEPPED, TRANSFER_FUNCTION, FEEDBACK, SOUND_LEVEL)

        fun of(id: String): MeasurementType = KNOWN.firstOrNull { it.id == id } ?: MeasurementType(id, id.replace('_', ' ').replaceFirstChar { it.uppercase() })
    }
}

/**
 * One measurement as stored in a database: type, name, the setup it was taken with,
 * its curves and values, and raw data to open it again. [notes] are the user's own.
 */
class MeasurementRecord(
    val type: MeasurementType,
    val name: String,
    val createdAtMillis: Long,
    val setup: List<SetupEntry> = emptyList(),
    val values: List<ResultValue> = emptyList(),
    val curves: List<ResultCurve> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val notes: String = "",
) {
    fun attachment(name: String): ByteArray? = attachments.firstOrNull { it.name == name }?.bytes

    fun curve(key: String): ResultCurve? = curves.firstOrNull { it.key == key }

    fun value(key: String): ResultValue? = values.firstOrNull { it.key == key }

    fun copy(
        name: String = this.name,
        notes: String = this.notes,
        attachments: List<Attachment> = this.attachments,
    ) = MeasurementRecord(type, name, createdAtMillis, setup, values, curves, attachments, notes)
}

/** Curve data as stored: little-endian 64-bit floats, so nothing is lost and NaN ("not measured") survives. */
object CurveData {
    fun encode(values: DoubleArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        for (v in values) buffer.putDouble(v)
        return buffer.array()
    }

    fun decode(bytes: ByteArray): DoubleArray {
        require(bytes.size % 8 == 0) { "Curve data of ${bytes.size} bytes is not a list of 64-bit numbers" }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return DoubleArray(bytes.size / 8) { buffer.getDouble() }
    }
}
