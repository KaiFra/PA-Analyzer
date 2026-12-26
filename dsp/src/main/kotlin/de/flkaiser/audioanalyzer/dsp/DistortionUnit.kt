package de.flkaiser.audioanalyzer.dsp

import java.util.Locale
import kotlin.math.log10

/**
 * How distortion is shown everywhere in the app: in dB relative to the fundamental (the default,
 * as in the charts) or in percent. Results are computed and stored as they always were (THD and
 * multitone distortion in percent, distortion curves in dB re fundamental); only the display changes.
 * -20 dB = 10 %, -40 dB = 1 %, -60 dB = 0.1 %.
 */
enum class DistortionUnit(val label: String, val unit: String) {
    DB("dB", "dB"),
    PERCENT("Percent", "%"),
    ;

    /** A distortion ratio in [percent], in this unit. */
    fun fromPercent(percent: Double): Double = if (this == DB) percentToDb(percent) else percent

    /** A value in this unit as a ratio in percent. */
    fun toPercent(value: Double): Double = if (this == DB) dbToPercent(value) else value

    /** A level relative to the fundamental ([db]) in this unit. */
    fun fromDb(db: Double): Double = if (this == DB) db else dbToPercent(db)

    /** The number without its unit: "-32.1" (dB) or "2.5" (%, more decimals for small values). */
    fun number(percent: Double, locale: Locale = Locale.getDefault()): String {
        val v = fromPercent(percent)
        return when {
            !v.isFinite() -> "-"
            this == DB -> String.format(locale, "%.1f", v)
            else -> formatPercent(v, locale)
        }
    }

    /** "-32.1 dB" or "2.5 %". */
    fun format(percent: Double, locale: Locale = Locale.getDefault()): String =
        number(percent, locale).let { if (it == "-") it else "$it $unit" }

    /** A level relative to the fundamental, e.g. a point of a THD curve: "-32.1 dB" or "2.5 %". */
    fun formatDb(db: Double, locale: Locale = Locale.getDefault()): String = format(dbToPercent(db), locale)

    companion object {
        /** Percent with as many decimals as small values need: 25, 2.5, 0.25, 0.025. */
        fun formatPercent(p: Double, locale: Locale = Locale.getDefault()): String = when {
            !p.isFinite() -> "-"
            p >= 10 -> String.format(locale, "%.0f", p)
            p >= 1 -> String.format(locale, "%.1f", p)
            p >= 0.1 -> String.format(locale, "%.2f", p)
            else -> String.format(locale, "%.3f", p)
        }

        /** Axis label of a dB re fundamental axis in percent: -20 -> "10", -30 -> "3.2", -60 -> "0.1". */
        fun axisPercent(db: Double, locale: Locale = Locale.getDefault()): String {
            val p = dbToPercent(db)
            return when {
                p >= 10 -> String.format(locale, "%.0f", p)
                p >= 1 -> String.format(locale, "%.1f", p).removeSuffix("0").removeSuffix(".").removeSuffix(",")
                p >= 0.1 -> String.format(locale, "%.2f", p).trimEnd('0').removeSuffix(".").removeSuffix(",")
                else -> String.format(locale, "%.3f", p).trimEnd('0').removeSuffix(".").removeSuffix(",")
            }
        }
    }
}

/** A distortion ratio in percent as a level relative to the fundamental: 10 % = -20 dB. */
fun percentToDb(percent: Double): Double = if (percent > 0) 20.0 * log10(percent / 100.0) else Double.NEGATIVE_INFINITY
