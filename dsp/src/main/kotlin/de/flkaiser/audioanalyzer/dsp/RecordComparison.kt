package de.flkaiser.audioanalyzer.dsp

/** One row of the comparison table: a value (or setting) and what each measurement has there (null: not there). */
class ComparisonRow(val label: String, val cells: List<String?>) {
    /** True if the measurements that have the row differ in it. */
    val differs: Boolean get() = cells.filterNotNull().distinct().size > 1 || (cells.any { it == null } && cells.any { it != null })
}

/**
 * Comparing measurements of any type, like overlaying result windows in dB-Lab: curves of the
 * same [Quantity] go into one chart, single values and the setup side by side in a table.
 */
object RecordComparison {

    /** Curve id in a comparison: measurement index and curve key. */
    fun curveId(record: Int, key: String) = "$record:$key"

    /** The quantities that can be shown, the ones most of the measurements have first, then in the order of [Quantity.KNOWN]. */
    fun quantities(records: List<MeasurementRecord>): List<Quantity> {
        val all = records.flatMap { r -> r.curves.filter { !it.isEmpty }.map { it.quantity } }.distinct()
        val known = Quantity.KNOWN.map { it.id }
        return all.sortedWith(
            compareByDescending<Quantity> { q -> records.count { r -> r.curves.any { it.quantity == q } } }
                .thenBy { q -> known.indexOf(q.id).let { if (it < 0) Int.MAX_VALUE else it } },
        )
    }

    /** Curves shown before the user picks: each measurement's primary curves of [quantity], or its first one. */
    fun defaultCurves(records: List<MeasurementRecord>, quantity: Quantity): Set<String> = buildSet {
        records.forEachIndexed { i, r ->
            val curves = r.curves.filter { it.quantity == quantity && !it.isEmpty }
            val shown = curves.filter { it.primary }.ifEmpty { curves.take(1) }
            for (c in shown) add(curveId(i, c.key))
        }
    }

    /**
     * Level shift per measurement that puts its reference curve (first primary [Quantity.LEVEL] curve)
     * on the mid-band level (200 Hz-2 kHz) of the first measurement's, as for averaging positions.
     * Zero for measurements without a level curve and for other quantities.
     */
    fun levelOffsets(records: List<MeasurementRecord>): DoubleArray {
        val reference = records.map { r ->
            val level = r.curves.filter { it.quantity == Quantity.LEVEL && !it.isEmpty }
            (level.firstOrNull { it.primary } ?: level.firstOrNull())?.let { PositionAverage.midLevel(it.x, it.y) }
        }
        val base = reference.firstOrNull { it != null } ?: return DoubleArray(records.size)
        return DoubleArray(records.size) { i -> reference[i]?.let { base - it } ?: 0.0 }
    }

    /** The values of all measurements side by side, matched by key and label. */
    fun valueRows(records: List<MeasurementRecord>, distortion: DistortionUnit = DistortionUnit.PERCENT): List<ComparisonRow> {
        val keys = LinkedHashMap<Pair<String, String>, Unit>()
        for (r in records) for (v in r.values) keys[v.key to v.label] = Unit
        return keys.keys.map { (key, label) ->
            ComparisonRow(label, records.map { r -> r.values.firstOrNull { it.key == key && it.label == label }?.format(distortion = distortion) })
        }
    }

    /** The settings of all measurements side by side, matched by label. */
    fun setupRows(records: List<MeasurementRecord>): List<ComparisonRow> {
        val labels = LinkedHashSet<String>()
        for (r in records) for (s in r.setup) labels += s.label
        return labels.map { label -> ComparisonRow(label, records.map { r -> r.setup.firstOrNull { it.label == label }?.value }) }
    }
}

/**
 * A measurement as one CSV text, readable by spreadsheets: a header with name, type, setup and
 * values, then one table per curve.
 */
object RecordCsv {
    fun write(record: MeasurementRecord): String = buildString {
        appendLine("# Audio Analyzer measurement export")
        appendLine("# type=${record.type.id}")
        appendLine("# name=${oneLine(record.name)}")
        appendLine("# created=${record.createdAtMillis}")
        for (s in record.setup) appendLine("# setup.${oneLine(s.label)}=${oneLine(s.value)}")
        for (v in record.values) appendLine("# value.${oneLine(v.label)}=${oneLine(v.format(java.util.Locale.ROOT))}")
        if (record.notes.isNotBlank()) appendLine("# notes=${oneLine(record.notes)}")
        for (c in record.curves) {
            appendLine()
            appendLine("# curve=${oneLine(c.label)} (${c.quantity.label})")
            appendLine("${c.quantity.axis.id}_${unit(c.quantity.axis.unit)},${c.key}_${unit(c.quantity.unit)}")
            for (i in c.x.indices) appendLine("${MeasurementFile.num(c.x[i])},${MeasurementFile.num(c.y[i])}")
        }
    }

    private fun unit(u: String) = when (u) {
        "%" -> "percent"
        "°" -> "deg"
        "" -> "value"
        // "dB re fund." -> "db": the column name keeps only the base unit.
        else -> u.substringBefore(' ').lowercase().replace(Regex("[^a-z0-9]+"), "")
    }

    private fun oneLine(s: String) = s.replace('\n', ' ').replace('\r', ' ').trim()
}
