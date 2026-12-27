package de.flkaiser.audioanalyzer.dsp

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.ln

/** A spot on the floor plan in metres. [y] points away from the starting point (into the room). */
data class FloorPosition(val x: Double, val y: Double) {
    fun distanceTo(other: FloorPosition): Double = Math.hypot(x - other.x, y - other.y)
}

/** One measuring position of a room survey. */
data class RoomPoint(
    val id: Int,
    val label: String,
    val position: FloorPosition,
    /** True if the position came from camera tracking, false if it was placed by hand. */
    val tracked: Boolean,
    val createdAtMillis: Long,
    val analysis: RoomAnalysis,
    /** Impulse response signal-to-noise ratio of the sweep measurement. */
    val irSnrDb: Double = Double.NaN,
    /** Frequency response below 300 Hz on [RoomModes.GRID] in dB, empty if unknown. */
    val lowFrequency: DoubleArray = DoubleArray(0),
)

/** Several measuring positions in one room, with the speaker's position if it was marked. */
data class RoomSurvey(
    val name: String,
    val createdAtMillis: Long,
    val points: List<RoomPoint> = emptyList(),
    val speaker: FloorPosition? = null,
) {
    /** Nothing is on the plan yet. */
    val isEmpty: Boolean get() = points.isEmpty() && speaker == null

    /** Two spots are far enough apart to see how the plan is turned against the room. */
    val showsRotation: Boolean get() {
        val spots = points.map { it.position } + listOfNotNull(speaker)
        return spots.any { a -> spots.any { a.distanceTo(it) >= FloorTransform.MIN_DISTANCE } }
    }

    val nextId: Int get() = (points.maxOfOrNull { it.id } ?: 0) + 1

    fun withPoint(point: RoomPoint) = copy(points = points + point)

    fun withoutPoint(id: Int) = copy(points = points.filterNot { it.id == id })

    fun movePoint(id: Int, position: FloorPosition) =
        copy(points = points.map { if (it.id == id) it.copy(position = position, tracked = false) else it })

    /** Room modes of the power-averaged low-frequency response of all points. */
    fun modes(): List<RoomMode> {
        val responses = points.map { it.lowFrequency }.filter { it.size == RoomModes.GRID.size }
        return if (responses.isEmpty()) emptyList() else RoomModes.find(RoomModes.average(responses))
    }
}

/** Which part of the spectrum a map shows. */
sealed interface BandSelection {
    val label: String

    /** Broadband level; for the other quantities the mean of 500 Hz and 1 kHz. */
    data object Overall : BandSelection {
        override val label = "Overall"
    }

    /** One octave band, by nominal centre frequency. */
    data class Octave(val centerHz: Int) : BandSelection {
        override val label get() = if (centerHz >= 1000) "${centerHz / 1000} kHz" else "$centerHz Hz"
    }

    /** A single low frequency, e.g. a room mode: the level there, the other quantities in its octave. */
    data class Tone(val frequencyHz: Double) : BandSelection {
        override val label get() = RoomModes.label(frequencyHz)

        /** The octave band containing the tone. */
        val octave: Int get() = RoomAcoustics.OCTAVE_BANDS.minBy { abs(ln(RoomAcoustics.exactCenter(it) / frequencyHz)) }
    }
}

/** What a heatmap shows. Times in seconds, levels and ratios in dB. */
enum class RoomQuantity(val label: String, val unit: String, val description: String) {
    LEVEL("Level", "dB", "How loud the speakers are at each spot, relative to the average of all spots"),
    RT60("RT60", "s", "Reverberation time (T30, or T20 when the decay is too short)"),
    EDT("EDT", "s", "Early decay time: how reverberant it sounds"),
    C80("C80", "dB", "Clarity for music: early against late sound, higher is clearer"),
    C50("C50", "dB", "Clarity for speech, higher is clearer"),
    D50("D50", "%", "Definition: share of the sound in the first 50 ms"),
    ;

    /** Raw value of [metrics]: absolute level, seconds, dB or percent. */
    fun of(metrics: RoomMetrics): Double = when (this) {
        LEVEL -> metrics.levelDb
        RT60 -> metrics.rt60
        EDT -> metrics.edt
        C80 -> metrics.c80
        C50 -> metrics.c50
        D50 -> metrics.d50 * 100.0
    }

    /**
     * Value at [point] for [band]. [BandSelection.Overall] is the broadband level, and the
     * mean of 500 Hz and 1 kHz for the other quantities (ISO 3382-1 "mid"), falling back
     * to the broadband response.
     */
    fun at(point: RoomPoint, band: BandSelection): Double {
        val analysis = point.analysis
        return when (band) {
            is BandSelection.Octave -> analysis.bands[band.centerHz]?.let(::of) ?: Double.NaN
            is BandSelection.Tone ->
                if (this == LEVEL) RoomModes.levelAt(point.lowFrequency, band.frequencyHz)
                else analysis.bands[band.octave]?.let(::of) ?: Double.NaN
            BandSelection.Overall -> {
                if (this == LEVEL) return of(analysis.broadband)
                val mid = analysis.mid(::of)
                if (!mid.isNaN()) mid else of(analysis.broadband)
            }
        }
    }

    /**
     * Values of all [points]; levels relative to their power average, so the map
     * shows where it is louder or quieter than on average.
     */
    fun values(points: List<RoomPoint>, band: BandSelection): List<Double> {
        val raw = points.map { at(it, band) }
        if (this != LEVEL) return raw
        val valid = raw.filter { !it.isNaN() }
        if (valid.isEmpty()) return raw
        val mean = powerToDb(valid.sumOf { Math.pow(10.0, it / 10.0) } / valid.size)
        return raw.map { it - mean }
    }
}

/**
 * Room surveys as CSV: a header with the name, creation time and speaker position,
 * then one row per point and band (an empty band_hz is the broadband value).
 *
 * ```
 * # Audio Analyzer room survey
 * # format=1
 * # name=…
 * # created=…
 * # speaker_m=x;y
 *
 * point,label,x_m,y_m,tracked,created,ir_snr_db,band_hz,level_db,edt_s,t20_s,t30_s,c50_db,c80_db,d50,dynamic_range_db
 * …
 *
 * frequency_hz,point_1_db,point_2_db,…      (low-frequency responses, 20-300 Hz)
 * …
 * ```
 */
object RoomSurveyFile {

    const val FORMAT_VERSION = 1
    private const val MAGIC = "# Audio Analyzer room survey"
    private const val LOW_HEADER = "frequency_hz"
    const val HEADER = "point,label,x_m,y_m,tracked,created,ir_snr_db,band_hz,level_db,edt_s,t20_s,t30_s,c50_db,c80_db,d50,dynamic_range_db"

    fun write(survey: RoomSurvey): String = buildString {
        appendLine(MAGIC)
        appendLine("# format=$FORMAT_VERSION")
        appendLine("# name=${survey.name.replace('\n', ' ')}")
        appendLine("# created=${survey.createdAtMillis}")
        survey.speaker?.let { appendLine("# speaker_m=${num(it.x)};${num(it.y)}") }
        appendLine()
        appendLine(HEADER)
        for (p in survey.points) {
            val rows = listOf<Pair<Int?, RoomMetrics>>(null to p.analysis.broadband) + p.analysis.bands.map { it.key to it.value }
            for ((band, m) in rows) {
                val cells = listOf(
                    p.id.toString(), quote(p.label), num(p.position.x), num(p.position.y), p.tracked.toString(),
                    p.createdAtMillis.toString(), num(p.irSnrDb), band?.toString() ?: "",
                    num(m.levelDb), num(m.edt), num(m.t20), num(m.t30), num(m.c50), num(m.c80), num(m.d50), num(m.dynamicRangeDb),
                )
                appendLine(cells.joinToString(","))
            }
        }
        val withResponse = survey.points.filter { it.lowFrequency.size == RoomModes.GRID.size }
        if (withResponse.isNotEmpty()) {
            appendLine()
            appendLine(LOW_HEADER + withResponse.joinToString("") { ",point_${it.id}_db" })
            for ((i, f) in RoomModes.GRID.withIndex()) {
                append(num(f))
                for (p in withResponse) append(',').append(num(p.lowFrequency[i]))
                appendLine()
            }
        }
    }

    fun read(text: String): RoomSurvey {
        val lines = text.lines()
        if (lines.firstOrNull()?.trim() != MAGIC) throw MeasurementFileException("Not a room survey file.")
        val meta = lines.filter { it.startsWith("# ") && '=' in it }
            .associate { it.removePrefix("# ").substringBefore('=') to it.substringAfter('=') }
        val format = meta["format"]?.toIntOrNull() ?: throw MeasurementFileException("Room survey without format version.")
        if (format > FORMAT_VERSION) throw MeasurementFileException("Room survey from a newer app version (format $format).")
        val speaker = meta["speaker_m"]?.split(';')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { FloorPosition(it[0], it[1]) }

        val headerIndex = lines.indexOfFirst { it.trim() == HEADER }
        if (headerIndex < 0) throw MeasurementFileException("Room survey without data table.")
        class Partial(val first: List<String>, var broadband: RoomMetrics = RoomMetrics.EMPTY, val bands: MutableMap<Int, RoomMetrics> = linkedMapOf())
        val partials = linkedMapOf<Int, Partial>()
        val lowIndex = lines.indexOfFirst { it.startsWith("$LOW_HEADER,") }
        val tableEnd = if (lowIndex > headerIndex) lowIndex else lines.size
        for ((offset, line) in lines.subList(headerIndex + 1, tableEnd).withIndex()) {
            if (line.isBlank()) continue
            val cells = split(line)
            if (cells.size < 16) throw MeasurementFileException("Line ${headerIndex + offset + 2}: expected 16 values, found ${cells.size}.")
            val id = cells[0].toIntOrNull() ?: throw MeasurementFileException("Line ${headerIndex + offset + 2}: bad point number.")
            val d = cells.subList(8, 16).map(::parse)
            val metrics = RoomMetrics(d[0], d[1], d[2], d[3], d[4], d[5], d[6], d[7])
            val partial = partials.getOrPut(id) { Partial(cells) }
            val band = cells[7].toIntOrNull()
            if (band == null) partial.broadband = metrics else partial.bands[band] = metrics
        }
        val low = if (lowIndex > headerIndex) readLow(lines, lowIndex) else emptyMap()
        val points = partials.map { (id, p) ->
            val c = p.first
            RoomPoint(
                id = id,
                label = c[1],
                position = FloorPosition(parse(c[2]).orZero(), parse(c[3]).orZero()),
                tracked = c[4].toBoolean(),
                createdAtMillis = c[5].toLongOrNull() ?: 0L,
                analysis = RoomAnalysis(p.broadband, p.bands),
                irSnrDb = parse(c[6]),
                lowFrequency = low[id] ?: DoubleArray(0),
            )
        }
        return RoomSurvey(
            name = meta["name"] ?: "Room",
            createdAtMillis = meta["created"]?.toLongOrNull() ?: 0L,
            points = points,
            speaker = speaker,
        )
    }

    /** The low-frequency table: point id to its response on [RoomModes.GRID]. */
    private fun readLow(lines: List<String>, headerIndex: Int): Map<Int, DoubleArray> {
        val ids = lines[headerIndex].split(',').drop(1).map {
            it.removePrefix("point_").removeSuffix("_db").toIntOrNull() ?: throw MeasurementFileException("Bad column \"$it\" in the low-frequency table.")
        }
        val rows = lines.drop(headerIndex + 1).takeWhile { it.isNotBlank() }.map { line -> line.split(',').map(::parse) }
        if (rows.size != RoomModes.GRID.size) throw MeasurementFileException("Low-frequency table has ${rows.size} rows, expected ${RoomModes.GRID.size}.")
        return ids.withIndex().associate { (column, id) -> id to DoubleArray(rows.size) { rows[it].getOrElse(column + 1) { Double.NaN } } }
    }

    private fun Double.orZero() = if (isNaN()) 0.0 else this

    private fun num(v: Double): String =
        if (v.isNaN() || v.isInfinite()) "" else BigDecimal(v).round(MathContext(6)).stripTrailingZeros().toPlainString()

    private fun parse(cell: String): Double = cell.trim().toDoubleOrNull() ?: Double.NaN

    private fun quote(text: String): String {
        val single = text.replace('\n', ' ')
        return if (single.any { it == ',' || it == '"' }) "\"" + single.replace("\"", "\"\"") + "\"" else single
    }

    /** Splits one CSV line, honouring double quotes. */
    fun split(line: String): List<String> {
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                quoted && ch == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cell.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> { cells += cell.toString(); cell.clear() }
                else -> cell.append(ch)
            }
            i++
        }
        cells += cell.toString()
        return cells
    }
}

/** Turning a sweep measurement into a point of a room survey. */
object RoomMeasurement {

    /** The decay of the last (highest) sweep frequencies must fit into the silence after the sweep. */
    const val MIN_POST_SILENCE_SEC = 3.0

    /** IR window for the low-frequency response: long enough for 1-2 Hz resolution at room modes. */
    const val LOW_FREQUENCY_WINDOW_MS = 500.0

    /** The user's sweep settings with enough silence after the sweep for the room's decay. */
    fun settings(base: SweepSettings): SweepSettings =
        base.copy(postSilenceSec = maxOf(base.postSilenceSec, MIN_POST_SILENCE_SEC), irWindowMs = LOW_FREQUENCY_WINDOW_MS)

    /** Room acoustics and low-frequency response of a prepared sweep measurement. */
    fun point(
        prepared: PreparedMeasurement,
        id: Int,
        label: String,
        position: FloorPosition,
        tracked: Boolean,
        createdAtMillis: Long,
        calibration: MicCalibration? = null,
    ): RoomPoint {
        val s = prepared.settings
        val analysis = RoomAcoustics.analyze(prepared.impulseResponse(), s.startHz, s.endHz)
        val raw = prepared.evaluate(s.analysis.copy(irWindowMs = LOW_FREQUENCY_WINDOW_MS, smoothing = Smoothing.OCT_24))
        val result = calibration?.apply(raw) ?: raw
        return RoomPoint(
            id = id,
            label = label,
            position = position,
            tracked = tracked,
            createdAtMillis = createdAtMillis,
            analysis = calibration?.let { calibrate(analysis, it) } ?: analysis,
            irSnrDb = result.irSnrDb,
            lowFrequency = RoomModes.lowFrequencyResponse(result.frequencies, result.fundamentalDb),
        )
    }

    /** Corrects the band levels by the microphone's deviation at the band centres. */
    private fun calibrate(analysis: RoomAnalysis, calibration: MicCalibration): RoomAnalysis {
        val bands = analysis.bands.mapValues { (band, m) -> m.copy(levelDb = m.levelDb - calibration.deviationAt(RoomAcoustics.exactCenter(band))) }
        val levels = bands.filterKeys { it in 125..8000 }.values.map { it.levelDb }.filter { !it.isNaN() }
        val broadband = if (levels.isEmpty()) analysis.broadband.levelDb else powerToDb(levels.sumOf { Math.pow(10.0, it / 10.0) } / levels.size)
        return RoomAnalysis(analysis.broadband.copy(levelDb = broadband), bands)
    }
}
