package de.flkaiser.audioanalyzer.ui

import de.flkaiser.audioanalyzer.dsp.DistortionUnit

import de.flkaiser.audioanalyzer.dsp.CurveRoleId

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

/*
 * The app's chart colours in one place (overview with swatches: docs/COLORS.md).
 *
 * Rule: a curve has the same colour in every tool. The measured response is blue on the
 * Results page, the EQ page, the live spectrum and any future tool; THD is always red, the
 * target always grey and dashed, and so on. Screens never define chart colours of their own:
 * they ask the palette for a [CurveRole], a harmonic order or a comparison slot. A new kind of
 * curve gets a new role here.
 *
 * Each colour has a step for the light and one for the dark theme: the same hue, with the
 * lightness chosen so the line keeps at least 3:1 contrast to the chart background in both
 * (ChartColorsTest checks this). Curves that are drawn together in one chart are told apart
 * by hue, also with red-green colour blindness where possible; each chart also names its
 * curves next to the colour (chips or legend).
 *
 * Buttons, tiles and backgrounds use the theme ([AppColors] in Theme.kt), whose only accent is
 * the blue of the measured curve.
 */

/** One colour in the light and in the dark theme. */
@Immutable
data class ThemedColor(val light: Color, val dark: Color) {
    fun pick(dark: Boolean): Color = if (dark) this.dark else light
}

private fun themed(light: Long, dark: Long) = ThemedColor(Color(light), Color(dark))

private val BLUE = themed(0xFF1F6FD6, 0xFF4B9CF5)
private val RED = themed(0xFFE03A3C, 0xFFF06466)
private val VIOLET = themed(0xFF7A52D8, 0xFFA88EF0)
private val VIOLET_LIGHT = themed(0xFF9B7DE4, 0xFFC9B8F7)
private val MAGENTA = themed(0xFFC4308A, 0xFFE863B0)
private val GREEN = themed(0xFF2E8B2E, 0xFF6CC04A)
private val ORANGE = themed(0xFFE87010, 0xFFFF9040)
private val YELLOW = themed(0xFFB07C00, 0xFFFFCC40)
private val GOLD = themed(0xFFA87A00, 0xFFE0B020)
private val AQUA = themed(0xFF008F74, 0xFF2CC9A5)
private val CYAN = themed(0xFF0089B0, 0xFF3CC0E6)
private val BROWN = themed(0xFF8D5B3E, 0xFFC08A66)
private val INDIGO = themed(0xFF4050B5, 0xFF8C9AEC)
private val OLIVE = themed(0xFF6A7700, 0xFFA8B830)
private val PINK = themed(0xFFC9437F, 0xFFF08CBC)
private val GREY_DARK = themed(0xFF5F5F5F, 0xFFB4B4B4)
private val GREY = themed(0xFF8C8C8C, 0xFF8A8A8A)

/** Line pattern of a curve; lengths in dp. */
enum class Dash(val onDp: Float, val offDp: Float) {
    SOLID(0f, 0f),

    /** References the measurement is compared with (target curve), and the THD of compared measurements. */
    DASHED(6f, 4f),

    /** Floors that aren't a measurement of the signal itself (noise floor). */
    DOTTED(1.5f, 3f),
}

/**
 * What a curve shows. Each role has one colour and line pattern in the whole app.
 * [label] names it in legends; [width] is the usual line width (dense curves such as the
 * live spectrum may draw thinner).
 */
enum class CurveRole(val label: String, val color: ThemedColor, val dash: Dash = Dash.SOLID, val width: Float = 2f) {
    /**
     * The measured signal: frequency response (fundamental) on Results, "measured" on the EQ page,
     * the live spectrum, and later transfer function magnitude, band levels and sound level.
     * A response's phase uses the same colour.
     */
    MEASURED("Measured", BLUE, width = 2.5f),

    /** Total harmonic distortion. Single harmonics use [ChartPalette.harmonic]. */
    THD("THD", RED, width = 2.5f),

    /** Rub & buzz, RMS of the high-pass filtered residual. */
    RUB_BUZZ_RMS("Rub & buzz RMS", VIOLET),

    /** Rub & buzz, peak of the residual: the lighter step of the same hue. */
    RUB_BUZZ_PEAK("Rub & buzz peak", VIOLET_LIGHT, width = 1.5f),

    /** Background noise: noise floor of rub & buzz and of other measurements. */
    NOISE_FLOOR("Noise floor", GREY, Dash.DOTTED, width = 1.5f),

    /** Target curve (EQ target, later RTA targets). */
    TARGET("Target", GREY_DARK, Dash.DASHED, width = 1.5f),

    /** An EQ or filter curve: suggested EQ, notch filters. */
    EQ("EQ", MAGENTA),

    /** The predicted result of a correction: response with the suggested EQ, summed sub and top after alignment. */
    WITH_EQ("With EQ", GREEN, width = 2.5f),

    /** Peak hold or maximum of a level over time. */
    PEAK_HOLD("Peak hold", ORANGE, width = 1.2f),

    /** A highlighted point: strongest peak in the live analyzer, later feedback frequencies. */
    PEAK_MARKER("Peak", YELLOW, width = 1.5f),

    /** Detected beats and the onset signal of the BPM counter. */
    BEAT("Beat", GREEN),

    /** The sub's response in the sub/top alignment. */
    SUB("Sub", ORANGE),

    /** The top's response in the sub/top alignment: a measured response, so blue. */
    TOP("Top", BLUE),

    /** The state before a correction, as reference (sum of sub and top before aligning). */
    BEFORE("Before", GREY_DARK, Dash.DASHED),

    /** Coherence of the live transfer function: how much of the measured signal is the speaker's, drawn as a grey area. */
    COHERENCE("Coherence", GREY, width = 1f),
}

/**
 * States, not curves: within limits, close to a limit, over it. Used for level limits (SPL),
 * ringing frequencies (feedback finder), warnings, errors and readouts. Never used for a curve,
 * so a red line is always THD and a red label always means "over the limit" or an error.
 *
 * [color] is for text, markers and limit lines. [container] is the background of a banner or a
 * highlighted row in that state, with its text in [onContainer] (the same hue, Material's
 * container steps). [CRITICAL] is also the theme's error colour ([AppColors]).
 */
enum class Status(val color: ThemedColor, val container: ThemedColor, val onContainer: ThemedColor) {
    GOOD(themed(0xFF1E7B34, 0xFF6CCB7A), themed(0xFFB9F0B8, 0xFF1D5128), themed(0xFF1F5027, 0xFFB8F1B9)),
    WARNING(themed(0xFF9A5200, 0xFFFFB74D), themed(0xFFFFDCC3, 0xFF633F00), themed(0xFF6C3A07, 0xFFFFDDB4)),
    CRITICAL(themed(0xFFC62828, 0xFFFF6B6B), themed(0xFFFFDAD6, 0xFF733332), themed(0xFF73332E, 0xFFFFDAD8)),
}

/**
 * Harmonics H2…H10 in a fixed order (the colour follows the order, never the number of curves shown).
 * H2 and H3 are the most distinct from the fundamental (blue) and THD (red), also for colour-blind readers.
 */
internal val HARMONIC_COLORS = listOf(GOLD, AQUA, ORANGE, CYAN, GREEN, BROWN, INDIGO, OLIVE, PINK)

/**
 * Saved measurements drawn on top of the open one (measurement B, C, …). The open measurement keeps
 * the colours of its curves (blue fundamental, red THD); a compared one draws its fundamental solid
 * and its THD dashed in its slot colour. Slot 1 is far from blue and red and from the harmonics
 * usually shown (H2…H5).
 */
internal val COMPARISON_COLORS = listOf(OLIVE, AQUA, ORANGE, GOLD, BROWN, PINK)

/** A sequential colour scale from low (0) to high (1). */
@Immutable
class ColorScale(val stops: List<Color>) {
    /** Colour for [t] in 0..1 (clamped). */
    fun at(t: Double): Color {
        val x = t.coerceIn(0.0, 1.0) * (stops.size - 1)
        val i = x.toInt().coerceAtMost(stops.size - 2)
        return lerp(stops[i], stops[i + 1], (x - i).toFloat())
    }

    val brush: Brush get() = Brush.horizontalGradient(stops)
}

/**
 * Colour scales for values on a map or over time. One quantity, one scale: a level looks the
 * same in the live waterfall and on the room map.
 */
object ColorScales {
    /** Levels in dB: "inferno", dark = quiet, pale yellow = loud. Live waterfall ([de.flkaiser.audioanalyzer.live.ColorMap]) and level maps. */
    val LEVEL = ColorScale(de.flkaiser.audioanalyzer.live.ColorMap.STOPS.map { Color(it) })

    /** Times (RT60, EDT) and other values that aren't a level (clarity, definition): "viridis", violet = low, yellow = high. */
    val TIME = ColorScale(
        listOf(
            0xFF440154, 0xFF482878, 0xFF3E4A89, 0xFF31688E, 0xFF26828E,
            0xFF1F9E89, 0xFF35B779, 0xFF6DCD59, 0xFFB4DE2C, 0xFFFDE725,
        ).map { Color(it) },
    )
}

/** Chart colours resolved for one theme. Get it with [ChartTheme.palette] inside the UI, or [Light] for print (PDF). */
@Immutable
class ChartPalette(val dark: Boolean) {
    fun color(role: CurveRole): Color = role.color.pick(dark)

    fun style(role: CurveRole, width: Float = role.width): CurveStyle = CurveStyle(color(role), role.dash, width)

    /** Colour of harmonic [order] (2…10). */
    fun harmonic(order: Int): Color = HARMONIC_COLORS[(order - 2).coerceAtLeast(0) % HARMONIC_COLORS.size].pick(dark)

    /** Colour of a compared measurement; [slot] 0 is the first one compared. */
    fun comparison(slot: Int): Color = COMPARISON_COLORS[slot.coerceAtLeast(0) % COMPARISON_COLORS.size].pick(dark)

    /**
     * Style of a stored curve (database record page): the colour its role has in its tool.
     * [otherIndex] numbers the curves without a role of their own, which take the comparison colours.
     */
    fun recordStyle(role: CurveRoleId, key: String, otherIndex: Int): CurveStyle = when (role) {
        CurveRoleId.MEASURED -> style(CurveRole.MEASURED)
        CurveRoleId.DISTORTION -> style(CurveRole.THD)
        CurveRoleId.HARMONIC -> CurveStyle(harmonic(key.removePrefix("h").toIntOrNull() ?: (2 + otherIndex)), width = 1.5f)
        CurveRoleId.RUB_BUZZ_RMS -> style(CurveRole.RUB_BUZZ_RMS)
        CurveRoleId.RUB_BUZZ_PEAK -> style(CurveRole.RUB_BUZZ_PEAK)
        CurveRoleId.NOISE_FLOOR -> style(CurveRole.NOISE_FLOOR)
        CurveRoleId.SUB -> style(CurveRole.SUB)
        CurveRoleId.TOP -> style(CurveRole.TOP)
        CurveRoleId.BEFORE -> style(CurveRole.BEFORE)
        CurveRoleId.AFTER -> style(CurveRole.WITH_EQ)
        CurveRoleId.PHASE -> style(CurveRole.MEASURED, width = 2f)
        CurveRoleId.COHERENCE -> style(CurveRole.COHERENCE, width = 1.5f)
        CurveRoleId.OTHER -> CurveStyle(comparison(otherIndex), width = 2f)
    }

    /**
     * Style of curve [index] (0 = its first shown curve) of the compared measurement in [slot]:
     * one colour per measurement, the first in the measured blue, the others in the comparison
     * colours as on the results page; the measurement's curves solid, dashed, dotted.
     */
    fun compareStyle(slot: Int, index: Int): CurveStyle {
        val color = if (slot == 0) color(CurveRole.MEASURED) else comparison(slot - 1)
        val dash = when (index % 3) {
            0 -> Dash.SOLID
            1 -> Dash.DASHED
            else -> Dash.DOTTED
        }
        return CurveStyle(color, dash, if (index == 0) 2.5f else 1.8f)
    }

    /**
     * Colour of run [step] (1..[steps]) of a series, e.g. the levels of a stepped measurement: the viridis
     * scale from violet (first) to green-yellow (last), the part of it that stays readable on the background.
     */
    fun step(step: Int, steps: Int): Color {
        val t = if (steps <= 1) 0.5 else (step - 1).toDouble() / (steps - 1)
        return if (dark) ColorScales.TIME.at(0.25 + 0.75 * t) else ColorScales.TIME.at(0.8 * t)
    }

    /** Text and accent colour of a state. */
    fun status(status: Status): Color = status.color.pick(dark)

    /** Background of a banner or highlighted row in a state; its text uses [onStatusContainer]. */
    fun statusContainer(status: Status): Color = status.container.pick(dark)

    fun onStatusContainer(status: Status): Color = status.onContainer.pick(dark)

    companion object {
        val Light = ChartPalette(dark = false)
        val Dark = ChartPalette(dark = true)
        fun of(dark: Boolean) = if (dark) Dark else Light
    }
}

/** How a curve is drawn. */
@Immutable
class CurveStyle(val color: Color, val dash: Dash = Dash.SOLID, val width: Float = 2f) {
    val dashed: Boolean get() = dash != Dash.SOLID
}

/** The path effect that draws this pattern; [density] converts dp to pixels. */
fun Dash.pathEffect(density: Float): PathEffect? =
    if (this == Dash.SOLID) null else PathEffect.dashPathEffect(floatArrayOf(onDp * density, offDp * density))

internal val LocalChartPalette = staticCompositionLocalOf { ChartPalette.Light }

/** Unit of distortion values (Settings, Appearance), set by [AudioAnalyzerTheme]. */
internal val LocalDistortionUnit = staticCompositionLocalOf { DistortionUnit.DB }

object ChartTheme {
    /** Chart colours of the current theme (set by [AudioAnalyzerTheme]). */
    val palette: ChartPalette
        @Composable @ReadOnlyComposable
        get() = LocalChartPalette.current

    /** How distortion is shown: dB re fundamental (default) or percent, the same in every tool. */
    val distortion: DistortionUnit
        @Composable @ReadOnlyComposable
        get() = LocalDistortionUnit.current
}

/** Legend key of a curve: a short line in its colour and pattern, used by every chart's chips and legend. */
@Composable
fun CurveSwatch(color: Color, modifier: Modifier = Modifier, dash: Dash = Dash.SOLID) {
    Canvas(modifier.size(width = 18.dp, height = 10.dp)) {
        val y = size.height / 2
        drawLine(
            color,
            Offset(1.dp.toPx(), y),
            Offset(size.width - 1.dp.toPx(), y),
            strokeWidth = 3.dp.toPx(),
            cap = if (dash == Dash.SOLID) StrokeCap.Round else StrokeCap.Butt,
            pathEffect = dash.pathEffect(density),
        )
    }
}

@Composable
fun CurveSwatch(style: CurveStyle, modifier: Modifier = Modifier) = CurveSwatch(style.color, modifier, style.dash)
