package de.flkaiser.audioanalyzer.data

/** A file chosen for the import; [source] is where it comes from. */
class ImportFile<T>(val source: T, val name: String, val isWav: Boolean) {
    val baseName: String get() = name.substringBeforeLast('.')
}

/** A measurement to import: its CSV file and the recording that belongs to it, if it was chosen too. */
class ImportPair<T>(val csv: ImportFile<T>, val wav: ImportFile<T>?)

/** A file that is not imported, and why. */
class LeftOut(val name: String, val reason: String) {
    override fun toString() = "$name (${reason.trimEnd('.')})"
}

/**
 * Which of several chosen files belong together: a CSV file and the WAV file of the same name, as the
 * app shares them. Any other recording is [leftOut], also when several files have the same name (from
 * different folders): with another measurement, the next analysis would replace its curves by those of
 * a different recording.
 */
class ImportPlan<T>(files: List<ImportFile<T>>) {
    val measurements: List<ImportPair<T>>
    val leftOut: List<LeftOut>

    init {
        val (wavs, csvs) = files.partition { it.isWav }
        val exact = pairs(csvs, wavs) { it }
        val rest = pairs(csvs - exact.keys, wavs - exact.values.toSet()) { it.lowercase() }
        val recordings = exact + rest
        measurements = csvs.map { ImportPair(it, recordings[it]) }
        leftOut = (wavs - recordings.values.toSet()).map { wav ->
            val named = csvs.any { it.baseName.equals(wav.baseName, ignoreCase = true) }
            LeftOut(wav.name, if (named) "several files of this name" else "no CSV file of this name")
        }
    }

    /** The CSV and WAV files whose name, seen through [by], only one of each has. */
    private fun pairs(csvs: List<ImportFile<T>>, wavs: List<ImportFile<T>>, by: (String) -> String): Map<ImportFile<T>, ImportFile<T>> {
        val recordings = wavs.groupBy { by(it.baseName) }
        return csvs.groupBy { by(it.baseName) }.mapNotNull { (name, same) ->
            val csv = same.singleOrNull() ?: return@mapNotNull null
            val wav = recordings[name]?.singleOrNull()?.takeIf { name.isNotBlank() } ?: return@mapNotNull null
            csv to wav
        }.toMap()
    }
}
