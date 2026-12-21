package de.flkaiser.audioanalyzer.dsp

/** A multitone measurement with its name and time, as stored and shared. */
class MultitoneDocument(val name: String, val createdAtMillis: Long, val result: MultitoneResult)

/**
 * Multitone measurements as CSV, readable by spreadsheets and by this app:
 *
 * ```
 * # Audio Analyzer multitone
 * # type=multitone
 * # format=1
 * # name=…, created=…, setting.*=…, level_dbfs=…, clock_ppm=…, warning=…, calibration=…
 *
 * frequency_hz,fundamental_db,distortion_db,noise_db,distortion_rel_db,distortion_rel_percent
 * …
 *
 * frequency_hz,spectrum_db,noise_spectrum_db
 * …
 * ```
 * Levels are dB re full-scale out / full-scale in; numbers use '.' and five significant digits,
 * an empty cell is "not measured".
 */
object MultitoneFile {
    const val FORMAT_VERSION = 1
    const val MAGIC = "# Audio Analyzer multitone"
    const val TYPE = "multitone"
    private const val TONES_HEADER = "frequency_hz,fundamental_db,distortion_db,noise_db,distortion_rel_db,distortion_rel_percent"
    private const val SPECTRUM_HEADER = "frequency_hz,spectrum_db,noise_spectrum_db"

    fun write(doc: MultitoneDocument): String = buildString {
        val r = doc.result
        appendLine(MAGIC)
        appendLine("# type=$TYPE")
        appendLine("# format=$FORMAT_VERSION")
        appendLine("# name=${singleLine(doc.name)}")
        appendLine("# created=${doc.createdAtMillis}")
        for ((k, v) in encodeSettings(r.settings)) appendLine("# setting.$k=$v")
        appendLine("# level_dbfs=${r.levelDbfs}")
        appendLine("# crest_factor_db=${r.crestFactorDb}")
        appendLine("# total_distortion_percent=${r.totalDistortionPercent}")
        appendLine("# noise_limit_percent=${r.noiseLimitPercent}")
        appendLine("# clock_ppm=${r.clockPpm}")
        appendLine("# input_peak_dbfs=${r.inputPeakDbfs}")
        for (w in r.warnings) appendLine("# warning=${singleLine(w)}")
        r.calibration?.let { appendLine("# calibration=${singleLine(it)}") }
        appendLine()
        appendLine(TONES_HEADER)
        val rel = r.relativeDistortionDb
        for (i in r.frequencies.indices) {
            appendLine(
                listOf(
                    num(r.frequencies[i]), num(r.fundamentalDb[i]), num(r.distortionDb[i]), num(r.noiseDb[i]),
                    num(rel[i]), if (rel[i].isNaN()) "" else num(dbToPercent(rel[i])),
                ).joinToString(","),
            )
        }
        appendLine()
        appendLine(SPECTRUM_HEADER)
        for (i in r.spectrumHz.indices) {
            appendLine("${num(r.spectrumHz[i])},${num(r.spectrumDb[i])},${num(r.noiseSpectrumDb[i])}")
        }
    }

    /** True if [text] starts like a multitone file (to tell it from a sweep measurement). */
    fun isMultitone(text: String): Boolean = text.trimStart('\uFEFF').lineSequence().firstOrNull()?.trim() == MAGIC

    /** Name and creation time from the comment block. */
    fun readHeader(text: String): Pair<String, Long> {
        val meta = metadata(text.lines())
        return (meta.single["name"] ?: "") to (meta.single["created"]?.toLongOrNull() ?: 0L)
    }

    fun read(text: String): MultitoneDocument {
        val lines = text.trimStart('\uFEFF').lines().map { it.trimEnd('\r') }
        val meta = metadata(lines)
        val format = meta.single["format"]?.toIntOrNull()
            ?: throw MeasurementFileException("Not a multitone measurement file.")
        if (format > FORMAT_VERSION) throw MeasurementFileException("The file was written by a newer version of the app.")
        val settings = decodeSettings(meta.single.filterKeys { it.startsWith("setting.") }.mapKeys { it.key.removePrefix("setting.") })
        val tones = table(lines, TONES_HEADER) ?: throw MeasurementFileException("The file has no tone table.")
        if (tones.size == 0) throw MeasurementFileException("The tone table is empty.")
        val spectrum = table(lines, SPECTRUM_HEADER)
        fun d(key: String) = meta.single[key]?.toDoubleOrNull() ?: Double.NaN
        val result = MultitoneResult(
            settings = settings,
            frequencies = tones.column(0),
            fundamentalDb = tones.column(1),
            distortionDb = tones.column(2),
            noiseDb = tones.column(3),
            spectrumHz = spectrum?.column(0) ?: DoubleArray(0),
            spectrumDb = spectrum?.column(1) ?: DoubleArray(0),
            noiseSpectrumDb = spectrum?.column(2) ?: DoubleArray(0),
            totalDistortionPercent = d("total_distortion_percent"),
            noiseLimitPercent = d("noise_limit_percent"),
            clockPpm = d("clock_ppm"),
            crestFactorDb = d("crest_factor_db"),
            levelDbfs = d("level_dbfs"),
            inputPeakDbfs = d("input_peak_dbfs"),
            warnings = meta.multi["warning"].orEmpty(),
            calibration = meta.single["calibration"]?.ifBlank { null },
        )
        return MultitoneDocument(meta.single["name"] ?: "", meta.single["created"]?.toLongOrNull() ?: 0L, result)
    }

    fun encodeSettings(s: MultitoneSettings): List<Pair<String, String>> = listOf(
        "start_hz" to s.startHz.toString(),
        "end_hz" to s.endHz.toString(),
        "tones_per_octave" to s.tonesPerOctave.toString(),
        "level_dbfs" to s.levelDbfs.toString(),
        "crest_factor_db" to s.crestFactorDb.toString(),
        "period_sec" to s.periodSec.toString(),
        "averages" to s.averages.toString(),
        "sample_rate" to s.sampleRate.toString(),
    )

    /** Settings from stored values; missing or broken values fall back to the defaults. */
    fun decodeSettings(values: Map<String, String>): MultitoneSettings {
        val d = MultitoneSettings()
        fun dbl(key: String, default: Double) = values[key]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: default
        fun int(key: String, default: Int) = values[key]?.toIntOrNull() ?: default
        return MultitoneSettings(
            startHz = dbl("start_hz", d.startHz),
            endHz = dbl("end_hz", d.endHz),
            tonesPerOctave = int("tones_per_octave", d.tonesPerOctave),
            levelDbfs = dbl("level_dbfs", d.levelDbfs),
            crestFactorDb = dbl("crest_factor_db", d.crestFactorDb),
            periodSec = dbl("period_sec", d.periodSec),
            averages = int("averages", d.averages),
            sampleRate = int("sample_rate", d.sampleRate),
        )
    }

    private class Metadata(val single: Map<String, String>, val multi: Map<String, List<String>>)

    private fun metadata(lines: List<String>): Metadata {
        if (lines.firstOrNull()?.trim()?.trimStart('\uFEFF') != MAGIC) return Metadata(emptyMap(), emptyMap())
        val single = mutableMapOf<String, String>()
        val multi = mutableMapOf<String, MutableList<String>>()
        for (raw in lines.drop(1)) {
            val line = raw.trimEnd('\r')
            if (!line.startsWith("#")) break
            val body = line.removePrefix("#").trim()
            val eq = body.indexOf('=')
            if (eq <= 0) continue
            val key = body.substring(0, eq).trim()
            val value = body.substring(eq + 1).trim()
            single[key] = value
            multi.getOrPut(key) { mutableListOf() } += value
        }
        return Metadata(single, multi)
    }

    private class Table(val rows: List<List<String>>) {
        val size: Int get() = rows.size
        fun column(i: Int) = DoubleArray(rows.size) { r -> rows[r].getOrNull(i)?.trim()?.toDoubleOrNull() ?: Double.NaN }
    }

    private fun table(lines: List<String>, header: String): Table? {
        val start = lines.indexOfFirst { it.trim() == header }
        if (start < 0) return null
        return Table(lines.drop(start + 1).takeWhile { it.isNotBlank() }.map { it.split(',') })
    }

    private fun singleLine(s: String) = s.replace('\n', ' ').replace('\r', ' ').trim()

    private fun num(v: Double) = MeasurementFile.num(v)
}
