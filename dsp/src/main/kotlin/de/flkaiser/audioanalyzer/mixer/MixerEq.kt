package de.flkaiser.audioanalyzer.mixer

import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.FilterType
import de.flkaiser.audioanalyzer.dsp.HighPassSuggestion
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Digital mixers that take EQ over OSC. X32 and X Air use the same parameter encoding (from
 * Behringer's published X AIR protocol and the community X32 OSC documentation): floats 0..1,
 * frequency logarithmic 20 Hz..20 kHz, gain linear ±15 dB, Q logarithmic 10..0.3. The WING takes
 * plain values and has other bands, see [WingEq].
 */
enum class MixerModel(val label: String, val port: Int, val channels: Int, val buses: Int, val mains: Int) {
    X32("Behringer X32 / Midas M32", 10_023, 32, 16, 1),
    X_AIR("Behringer X Air (XR12/16/18, X18)", 10_024, 16, 6, 1),
    WING("Behringer WING (full size, Compact, Rack)", 2_223, 40, 16, 4),
    ;

    /** Bands of the EQ of [target]; on the WING including its low and high band. */
    fun bands(target: MixerTarget): Int {
        val bands = if (target is MixerTarget.Channel) 4 else 6
        return if (this == WING) bands + 2 else bands
    }

    fun prefix(target: MixerTarget): String = when (target) {
        is MixerTarget.Channel -> if (this == WING) "/ch/${target.number}" else "/ch/%02d".format(Locale.ROOT, target.number)
        is MixerTarget.Bus -> if (this == X32) "/bus/%02d".format(Locale.ROOT, target.number) else "/bus/${target.number}"
        is MixerTarget.Main -> when (this) {
            X32 -> "/main/st"
            X_AIR -> "/lr"
            WING -> "/main/${target.number}"
        }
    }

    fun label(target: MixerTarget): String = when (target) {
        is MixerTarget.Channel -> "Channel ${target.number}"
        is MixerTarget.Bus -> "Bus ${target.number}"
        is MixerTarget.Main -> if (mains == 1) "Main LR" else "Main ${target.number}"
    }

    fun validate(target: MixerTarget): String? = when (target) {
        is MixerTarget.Channel -> if (target.number in 1..channels) null else "Channel must be 1 to $channels."
        is MixerTarget.Bus -> if (target.number in 1..buses) null else "Bus must be 1 to $buses."
        is MixerTarget.Main -> if (target.number in 1..mains) null else "Main must be 1 to $mains."
    }
}

/** Where on the mixer the EQ goes. */
sealed class MixerTarget {
    data class Channel(val number: Int) : MixerTarget()
    data class Bus(val number: Int) : MixerTarget()

    /** The main mix; only the WING has more than one. */
    data class Main(val number: Int = 1) : MixerTarget()
}

/** EQ band types of the X32/X Air family, in the order of their OSC enum values. */
enum class MixerEqType(val value: Int) { LOW_CUT(0), LOW_SHELF(1), PEQ(2), VEQ(3), HIGH_SHELF(4), HIGH_CUT(5) }

/**
 * What will be sent, with notes on anything that had to be changed to fit the mixer. [eqModel]
 * selects the kind of EQ the [messages] are for, on mixers with several; it has to be in place
 * before them, as the same address means something else in another model.
 */
data class MixerEqPlan(val messages: List<OscMessage>, val notes: List<String>, val bandsUsed: Int, val eqModel: OscMessage? = null) {
    val all: List<OscMessage> get() = listOfNotNull(eqModel) + messages
}

/** What came of sending a plan to [mixer]: [missing] are the settings it did not take over. */
data class MixerSendResult(val mixer: String, val missing: List<OscMessage>)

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

    /** How often settings the mixer has not taken over are sent. */
    private const val SEND_ROUNDS = 3

    /** Reading back: how long to wait for an answer, how many missing ones in a row end it, and the limit for everything. */
    private const val ANSWER_MS = 500
    private const val MAX_SILENT = 3
    private const val MAX_SEND_NS = 10_000_000_000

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
        if (model == MixerModel.WING) return WingEq.plan(target, filters, highPass)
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
            filters.sortedByDescending { abs(it.gainDb) }.take(bands)
        } else filters
        val sorted = kept.sortedBy { it.frequencyHz }
        for ((i, f) in sorted.withIndex()) {
            notes += limitNotes(f, MAX_GAIN_DB, MAX_Q)
            val type = when (f.type) {
                FilterType.PEAK -> MixerEqType.PEQ
                FilterType.LOW_SHELF -> MixerEqType.LOW_SHELF
                FilterType.HIGH_SHELF -> MixerEqType.HIGH_SHELF
            }
            messages += band(prefix, firstBand + i, type, f.frequencyHz, f.gainDb, f.q)
        }
        // Remaining bands flat, so old settings don't stay behind. A cut has no gain, so the type is
        // reset too, after the gain: the band must not come alive with an old one.
        for (b in firstBand + sorted.size until firstBand + bands) {
            messages += OscMessage("$prefix/eq/$b/g", gainValue(0.0))
            messages += OscMessage("$prefix/eq/$b/type", MixerEqType.PEQ.value)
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

    internal fun limitNotes(f: EqFilter, maxGainDb: Double, maxQ: Double): List<String> = buildList {
        if (abs(f.gainDb) > maxGainDb) add("%.0f Hz: gain limited to ±%.0f dB.".format(f.frequencyHz, maxGainDb))
        if (f.q > maxQ) add("%.0f Hz: Q limited to %.0f.".format(f.frequencyHz, maxQ))
    }

    /**
     * Asks the mixer who it is: /info (X32), /xinfo (X Air) or /? (WING). Returns its name, model
     * and firmware, or null when nobody answers.
     */
    fun identify(client: OscClient, model: MixerModel): String? {
        val address = when (model) {
            MixerModel.X32 -> "/info"
            MixerModel.X_AIR -> "/xinfo"
            MixerModel.WING -> "/?"
        }
        val texts = (client.query(OscMessage(address)) ?: return null).arguments.filterIsInstance<String>()
        val parts = if (model == MixerModel.WING) {
            // One string: WING,<ip>,<name>,<model>,<serial>,<firmware>
            texts.firstOrNull().orEmpty().split(',').filterIndexed { i, _ -> i == 2 || i == 3 || i == 5 }
        } else texts.drop(1)
        return parts.joinToString(" ").ifBlank { null }
    }

    /**
     * Sends [plan] and reads every setting back, as UDP reports neither a wrong address nor a lost
     * packet. Settings the mixer has not taken over are sent again. Returns null, with nothing
     * sent, when no mixer answers. One at a time: a second call waits, so the checks of the first
     * can't undo its settings.
     */
    @Synchronized
    fun send(client: OscClient, model: MixerModel, plan: MixerEqPlan): MixerSendResult? {
        val mixer = identify(client, model) ?: return null
        val end = System.nanoTime() + MAX_SEND_NS
        if (plan.eqModel != null && write(client, model, listOf(plan.eqModel), end).isNotEmpty()) return MixerSendResult(mixer, plan.all)
        return MixerSendResult(mixer, write(client, model, plan.messages, end))
    }

    /** Sends [messages] until the mixer confirms them; returns those it did not. */
    private fun write(client: OscClient, model: MixerModel, messages: List<OscMessage>, end: Long): List<OscMessage> {
        var missing = messages
        var silent = 0
        fun giveUp() = silent >= MAX_SILENT || System.nanoTime() > end
        try {
            repeat(SEND_ROUNDS) {
                if (missing.isEmpty() || giveUp()) return missing
                client.sendAll(missing)
                missing = missing.filter { m ->
                    if (giveUp()) return@filter true
                    val reply = client.query(OscMessage(m.address), timeoutMs = ANSWER_MS)
                    silent = if (reply == null) silent + 1 else 0
                    reply == null || !isSet(model, m.arguments.single(), reply)
                }
            }
        } catch (_: IOException) {
            // The network is gone; what was not confirmed until now stays open.
        }
        return missing
    }

    /**
     * Whether [reply] reports the value that was sent. The value is the last argument (the WING puts
     * its text and its position 0..1 in front). Mixers round to their own steps, so numbers only
     * have to be close.
     */
    private fun isSet(model: MixerModel, sent: Any, reply: OscMessage): Boolean {
        val value = reply.arguments.lastOrNull() ?: return false
        if (sent is String) return value == sent
        val want = (sent as Number).toDouble()
        val have = (value as? Number)?.toDouble() ?: return false
        val tolerance = if (model == MixerModel.WING) max(0.06, 0.02 * abs(want)) else 0.01
        return abs(have - want) <= tolerance
    }
}
