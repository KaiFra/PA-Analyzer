package de.flkaiser.audioanalyzer.mixer

import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.FilterType
import de.flkaiser.audioanalyzer.dsp.HighPassSuggestion
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Digital mixers that take EQ over OSC. Both families use the same parameter encoding (from
 * Behringer's published X AIR protocol and the community X32 OSC documentation): floats 0..1,
 * frequency logarithmic 20 Hz..20 kHz, gain linear ±15 dB, Q logarithmic 10..0.3.
 */
enum class MixerModel(val label: String, val port: Int, val channels: Int, val buses: Int) {
    X32("Behringer X32 / Midas M32", 10_023, 32, 16),
    X_AIR("Behringer X Air (XR12/16/18, X18)", 10_024, 16, 6),
    ;

    /** Parametric bands of the EQ of [target]. */
    fun bands(target: MixerTarget): Int = when (target) {
        is MixerTarget.Channel -> 4
        is MixerTarget.Bus, MixerTarget.Main -> 6
    }

    fun prefix(target: MixerTarget): String = when (target) {
        is MixerTarget.Channel -> "/ch/%02d".format(target.number)
        is MixerTarget.Bus -> if (this == X32) "/bus/%02d".format(target.number) else "/bus/${target.number}"
        MixerTarget.Main -> if (this == X32) "/main/st" else "/lr"
    }

    fun validate(target: MixerTarget): String? = when (target) {
        is MixerTarget.Channel -> if (target.number in 1..channels) null else "Channel must be 1 to $channels."
        is MixerTarget.Bus -> if (target.number in 1..buses) null else "Bus must be 1 to $buses."
        MixerTarget.Main -> null
    }
}

/** Where on the mixer the EQ goes. */
sealed class MixerTarget {
    data class Channel(val number: Int) : MixerTarget()
    data class Bus(val number: Int) : MixerTarget()
    data object Main : MixerTarget()

    val label: String
        get() = when (this) {
            is Channel -> "Channel $number"
            is Bus -> "Bus $number"
            Main -> "Main LR"
        }
}

/** EQ band types of the X32/X Air family, in the order of their OSC enum values. */
enum class MixerEqType(val value: Int) { LOW_CUT(0), LOW_SHELF(1), PEQ(2), VEQ(3), HIGH_SHELF(4), HIGH_CUT(5) }

/** What will be sent, with notes on anything that had to be changed to fit the mixer. */
data class MixerEqPlan(val messages: List<OscMessage>, val notes: List<String>, val bandsUsed: Int)

/** Turns suggested EQ filters into OSC messages for a [MixerModel]. */
object MixerEq {
    const val MIN_HZ = 20.0
    const val MAX_HZ = 20_000.0
    const val MAX_GAIN_DB = 15.0
    const val MIN_Q = 0.3
    const val MAX_Q = 10.0
    const val MIN_HPF_HZ = 20.0
    const val MAX_HPF_HZ = 400.0
    private const val FREQUENCY_STEPS = 200
    private const val GAIN_STEPS = 120
    private const val Q_STEPS = 71
    private const val HPF_STEPS = 100

    fun frequencyValue(hz: Double): Float = quantize(ln(hz.coerceIn(MIN_HZ, MAX_HZ) / MIN_HZ) / ln(MAX_HZ / MIN_HZ), FREQUENCY_STEPS)
    fun gainValue(db: Double): Float = quantize((db.coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB) + MAX_GAIN_DB) / (2 * MAX_GAIN_DB), GAIN_STEPS)
    fun qValue(q: Double): Float = quantize(ln(q.coerceIn(MIN_Q, MAX_Q) / MAX_Q) / ln(MIN_Q / MAX_Q), Q_STEPS)
    fun hpfValue(hz: Double): Float = quantize(ln(hz.coerceIn(MIN_HPF_HZ, MAX_HPF_HZ) / MIN_HPF_HZ) / ln(MAX_HPF_HZ / MIN_HPF_HZ), HPF_STEPS)

    /** The values the mixer will show for an encoded float. */
    fun frequencyOf(value: Float): Double = MIN_HZ * (MAX_HZ / MIN_HZ).pow(value.toDouble())
    fun gainOf(value: Float): Double = value * 2 * MAX_GAIN_DB - MAX_GAIN_DB
    fun qOf(value: Float): Double = MAX_Q * (MIN_Q / MAX_Q).pow(value.toDouble())

    private fun quantize(x: Double, steps: Int): Float = ((x.coerceIn(0.0, 1.0) * steps).roundToInt().toDouble() / steps).toFloat()

    /**
     * Messages that write [filters] (and an optional [highPass]) to [target] and switch its EQ on.
     * Filters beyond the available bands are left out (the strongest are kept); bands left over
     * are set flat. On channels the high-pass uses the preamp's low cut; elsewhere it takes the
     * first EQ band.
     */
    fun plan(model: MixerModel, target: MixerTarget, filters: List<EqFilter>, highPass: HighPassSuggestion? = null): MixerEqPlan {
        model.validate(target)?.let { throw IllegalArgumentException(it) }
        val notes = mutableListOf<String>()
        val prefix = model.prefix(target)
        val messages = mutableListOf<OscMessage>()
        var bands = model.bands(target)
        var firstBand = 1

        if (highPass != null) {
            if (target is MixerTarget.Channel) {
                messages += OscMessage("$prefix/preamp/hpon", 1)
                messages += OscMessage("$prefix/preamp/hpf", hpfValue(highPass.frequencyHz))
                if (highPass.frequencyHz > MAX_HPF_HZ) notes += "High-pass limited to ${MAX_HPF_HZ.toInt()} Hz."
            } else {
                messages += band(prefix, 1, MixerEqType.LOW_CUT, highPass.frequencyHz, 0.0, EqFilter.SHELF_Q)
                firstBand = 2
                bands--
                notes += "High-pass uses EQ band 1 (low cut)."
            }
        }

        val kept = if (filters.size > bands) {
            notes += "${filters.size} filters, but only $bands bands: the ${filters.size - bands} weakest are left out."
            filters.sortedByDescending { kotlin.math.abs(it.gainDb) }.take(bands)
        } else filters
        val sorted = kept.sortedBy { it.frequencyHz }
        for ((i, f) in sorted.withIndex()) {
            if (kotlin.math.abs(f.gainDb) > MAX_GAIN_DB) notes += "%.0f Hz: gain limited to ±%.0f dB.".format(f.frequencyHz, MAX_GAIN_DB)
            if (f.q > MAX_Q) notes += "%.0f Hz: Q limited to %.0f.".format(f.frequencyHz, MAX_Q)
            val type = when (f.type) {
                FilterType.PEAK -> MixerEqType.PEQ
                FilterType.LOW_SHELF -> MixerEqType.LOW_SHELF
                FilterType.HIGH_SHELF -> MixerEqType.HIGH_SHELF
            }
            messages += band(prefix, firstBand + i, type, f.frequencyHz, f.gainDb, f.q)
        }
        // Remaining bands flat, so old settings don't stay behind.
        for (b in firstBand + sorted.size until firstBand + bands) {
            messages += OscMessage("$prefix/eq/$b/g", gainValue(0.0))
        }
        messages += OscMessage("$prefix/eq/on", 1)
        return MixerEqPlan(messages, notes, sorted.size + if (highPass != null && target !is MixerTarget.Channel) 1 else 0)
    }

    private fun band(prefix: String, band: Int, type: MixerEqType, hz: Double, gainDb: Double, q: Double) = listOf(
        OscMessage("$prefix/eq/$band/type", type.value),
        OscMessage("$prefix/eq/$band/f", frequencyValue(hz)),
        OscMessage("$prefix/eq/$band/g", gainValue(gainDb)),
        OscMessage("$prefix/eq/$band/q", qValue(q)),
    )

    /** Asks the mixer who it is: /info (X32) or /xinfo (X Air). Returns its model and name, or null. */
    fun identify(client: OscClient, model: MixerModel): String? {
        val address = if (model == MixerModel.X32) "/info" else "/xinfo"
        val reply = client.query(OscMessage(address)) ?: return null
        return reply.arguments.filterIsInstance<String>().drop(1).joinToString(" ").ifBlank { null }
    }
}
