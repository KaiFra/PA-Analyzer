package de.flkaiser.audioanalyzer.mixer

import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.FilterType
import de.flkaiser.audioanalyzer.dsp.HighPassSuggestion
import java.util.Locale
import kotlin.math.abs

/**
 * EQ for the Behringer WING family, after "WING Remote Protocols" (P.-G. Maillot, for firmware
 * 3.0.5): plain values in Hz, dB and Q, enums as text. The standard EQ has a low and a high band
 * that can be a shelf or a bell, with 4 bells in between on channels and 6 on buses and mains.
 * Only the low and high band of buses and mains can be a cut.
 */
internal object WingEq {
    const val MAX_GAIN_DB = 15.0
    const val MIN_Q = 0.442
    const val MAX_Q = 10.0
    private const val STANDARD_EQ = "STD"
    private const val BELL = "PEQ"
    private const val SHELF = "SHV"

    /** 24 dB/oct Linkwitz-Riley, the high-pass the app suggests. */
    private const val HIGH_PASS = "LR24"

    private data class Band(val name: String, val hasType: Boolean = false)

    // The document gives the low band 20 Hz-2 kHz and the high band 50 Hz-20 kHz, but the parameter
    // list of a console with firmware 3.0.5 has the full range for both.
    private val HZ = 20.0..20_000.0
    private val LOW = Band("l", hasType = true)
    private val HIGH = Band("h", hasType = true)
    private val LOW_CUT_HZ = 20.0..2_000.0

    /**
     * Messages that write [filters] (and an optional [highPass]) to [target], with all other bands
     * flat. On channels the high-pass is the channel's low cut. On buses and mains it takes the low
     * band. The WING needs a second band for a cut this steep; its documents don't say which, so the
     * neighbour, band 1, stays empty.
     *
     * A type is always sent after the gain, so no band comes alive with an old gain.
     */
    fun plan(target: MixerTarget, filters: List<EqFilter>, highPass: HighPassSuggestion?): MixerEqPlan {
        val prefix = MixerModel.WING.prefix(target)
        val onChannel = target is MixerTarget.Channel
        val notes = mutableListOf<String>()
        val messages = mutableListOf(OscMessage("$prefix/eq/mix", 100f))
        if (!onChannel) messages += OscMessage("$prefix/eq/tilt", 0f)

        val bells = (1..if (onChannel) 4 else 6).map { Band("$it") }
        val free = (listOf(LOW) + bells + HIGH).toMutableList()
        var highPassBands = 0
        if (highPass != null) {
            val hz = highPass.frequencyHz.coerceIn(if (onChannel) LOW_CUT_HZ else HZ)
            if (hz != highPass.frequencyHz) notes += "High-pass limited to %.0f Hz.".format(hz)
            if (onChannel) {
                messages += OscMessage("$prefix/flt/lcf", hz.toFloat())
                messages += OscMessage("$prefix/flt/lcs", "24")
                messages += OscMessage("$prefix/flt/lc", 1)
            } else {
                messages += flat(prefix, bells.first())
                messages += OscMessage("$prefix/eq/lg", 0f)
                messages += OscMessage("$prefix/eq/lf", hz.toFloat())
                messages += OscMessage("$prefix/eq/leq", HIGH_PASS)
                free -= LOW
                free -= bells.first()
                highPassBands = 2
                notes += "High-pass uses the low band. Band 1 stays empty, as the WING needs two bands for 24 dB/oct."
            }
        }

        val used = mutableMapOf<Band, EqFilter>()
        for ((type, band) in listOf(FilterType.LOW_SHELF to LOW, FilterType.HIGH_SHELF to HIGH)) {
            val shelf = filters.filter { it.type == type }.maxByOrNull { abs(it.gainDb) } ?: continue
            if (free.remove(band)) used[band] = shelf
        }
        used += placeBells(filters.filter { it.type == FilterType.PEAK }, free)

        val leftOut = filters.filter { f -> used.values.none { it === f } }
        if (leftOut.isNotEmpty()) notes += "Left out, no band for it: " + leftOut.joinToString { describe(it) } + "."
        if (highPassBands > 0 && leftOut.any { it.type == FilterType.LOW_SHELF }) {
            notes += "The low band is either the high-pass or the low shelf. Switch the high-pass off to send the shelf."
        }

        for (band in listOf(LOW) + bells + HIGH) {
            val f = used[band]
            if (f != null) {
                notes += MixerEq.limitNotes(f, MAX_GAIN_DB, MAX_Q)
                if (f.frequencyHz !in HZ) notes += "%.0f Hz: limited to %.0f Hz.".format(f.frequencyHz, f.frequencyHz.coerceIn(HZ))
                messages += set(prefix, band, f)
            } else if (band in free) messages += flat(prefix, band)
        }
        messages += OscMessage("$prefix/eq/on", 1)
        return MixerEqPlan(messages, notes, used.size + highPassBands, eqModel = OscMessage("$prefix/eq/mdl", STANDARD_EQ))
    }

    /**
     * Spreads [bells] over the [free] bands by frequency, the low and high band only when the bands
     * between them are full. If they don't fit, the strongest are kept.
     */
    private fun placeBells(bells: List<EqFilter>, free: List<Band>): Map<Band, EqFilter> {
        val sorted = bells.sortedByDescending { abs(it.gainDb) }.take(free.size).sortedBy { it.frequencyHz }
        val middle = free - LOW - HIGH
        val spill = sorted.size - middle.size
        val bands = when {
            spill <= 0 -> middle
            spill == 1 && LOW in free -> listOf(LOW) + middle
            else -> free
        }
        return bands.zip(sorted).toMap()
    }

    private fun set(prefix: String, band: Band, f: EqFilter) = buildList {
        add(OscMessage("$prefix/eq/${band.name}f", f.frequencyHz.coerceIn(HZ).toFloat()))
        add(OscMessage("$prefix/eq/${band.name}g", f.gainDb.coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB).toFloat()))
        add(OscMessage("$prefix/eq/${band.name}q", f.q.coerceIn(MIN_Q, MAX_Q).toFloat()))
        if (band.hasType) add(OscMessage("$prefix/eq/${band.name}eq", if (f.type == FilterType.PEAK) BELL else SHELF))
    }

    /** No gain; a low or high band that was a cut also becomes a shelf again, as cuts ignore the gain. */
    private fun flat(prefix: String, band: Band) = buildList {
        add(OscMessage("$prefix/eq/${band.name}g", 0f))
        if (band.hasType) add(OscMessage("$prefix/eq/${band.name}eq", SHELF))
    }

    private fun describe(f: EqFilter): String {
        val type = when (f.type) {
            FilterType.PEAK -> "bell"
            FilterType.LOW_SHELF -> "low shelf"
            FilterType.HIGH_SHELF -> "high shelf"
        }
        return "%.0f Hz %s %+.1f dB".format(Locale.US, f.frequencyHz, type, f.gainDb)
    }
}
