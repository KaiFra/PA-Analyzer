package de.flkaiser.audioanalyzer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import de.flkaiser.audioanalyzer.dsp.DistortionUnit
import de.flkaiser.audioanalyzer.settings.Appearance
import de.flkaiser.audioanalyzer.settings.AppearanceCodec
import de.flkaiser.audioanalyzer.settings.ThemeMode
import de.flkaiser.audioanalyzer.ui.AppColors
import de.flkaiser.audioanalyzer.ui.COMPARISON_COLORS
import de.flkaiser.audioanalyzer.ui.ChartPalette
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.Curves
import de.flkaiser.audioanalyzer.ui.Dash
import de.flkaiser.audioanalyzer.ui.HARMONIC_COLORS
import de.flkaiser.audioanalyzer.ui.Status
import de.flkaiser.audioanalyzer.ui.ThemedColor
import de.flkaiser.audioanalyzer.ui.curveStyle
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChartColorsTest {

    private val lightSurface = AppColors.Light.surface
    private val darkSurface = AppColors.Dark.surface

    // Cards, tiles and readouts (Material's default card colour).
    private val lightCard = AppColors.Light.surfaceContainerHighest
    private val darkCard = AppColors.Dark.surfaceContainerHighest
    private val all: Map<String, ThemedColor> =
        CurveRole.entries.associate { it.name to it.color } +
            HARMONIC_COLORS.mapIndexed { i, c -> "H${i + 2}" to c } +
            COMPARISON_COLORS.mapIndexed { i, c -> "compared ${i + 1}" to c }

    @Test
    fun everyCurveColourReadsOnBothBackgrounds() {
        for ((name, color) in all) {
            assertTrue(contrast(color.light, lightSurface) >= 2.8, "$name light: ${contrast(color.light, lightSurface)}")
            assertTrue(contrast(color.dark, darkSurface) >= 2.8, "$name dark: ${contrast(color.dark, darkSurface)}")
        }
        // The main curves also work as text-sized marks (chips, readouts).
        for (role in listOf(CurveRole.MEASURED, CurveRole.THD)) {
            assertTrue(contrast(role.color.light, lightSurface) >= 4.0, role.name)
            assertTrue(contrast(role.color.dark, darkSurface) >= 4.0, role.name)
        }
    }

    @Test
    fun lightAndDarkStepsKeepTheHue() {
        for ((name, color) in all) {
            val difference = abs(hue(color.light) - hue(color.dark)).let { min(it, 360 - it) }
            assertTrue(difference < 20, "$name changes hue by $difference° between the themes")
        }
    }

    @Test
    fun curvesDrawnTogetherAreEasyToTellApart() {
        val harmonics = (2..10).map { HARMONIC_COLORS[it - 2] }
        val charts = mapOf(
            // Results by default (fundamental, THD) plus the first harmonics.
            "results" to listOf(CurveRole.MEASURED.color, CurveRole.THD.color, harmonics[0], harmonics[1]),
            "rub & buzz" to listOf(CurveRole.MEASURED.color, CurveRole.THD.color, CurveRole.RUB_BUZZ_RMS.color, CurveRole.NOISE_FLOOR.color),
            "eq" to listOf(CurveRole.MEASURED, CurveRole.TARGET, CurveRole.EQ, CurveRole.WITH_EQ).map { it.color },
            "live" to listOf(CurveRole.MEASURED, CurveRole.PEAK_HOLD, CurveRole.PEAK_MARKER).map { it.color },
            "compare" to listOf(CurveRole.MEASURED.color, CurveRole.THD.color) + COMPARISON_COLORS.take(2),
            "alignment" to listOf(CurveRole.SUB, CurveRole.TOP, CurveRole.BEFORE, CurveRole.WITH_EQ).map { it.color },
            "stepped measurement" to listOf(CurveRole.MEASURED, CurveRole.THD).map { it.color },
        )
        for ((chart, colors) in charts) {
            for (dark in listOf(false, true)) {
                for (i in colors.indices) for (j in i + 1 until colors.size) {
                    val d = deltaE(colors[i].pick(dark), colors[j].pick(dark))
                    assertTrue(d >= 10.0, "$chart (${if (dark) "dark" else "light"}): curves $i and $j too similar, ΔE $d")
                }
            }
        }
    }

    @Test
    fun statusColoursReadAsText() {
        for (status in Status.entries) {
            assertTrue(contrast(status.color.light, lightSurface) >= 4.5, "$status light: ${contrast(status.color.light, lightSurface)}")
            assertTrue(contrast(status.color.dark, darkSurface) >= 4.5, "$status dark: ${contrast(status.color.dark, darkSurface)}")
        }
    }

    @Test
    fun statusColoursReadAsLargeValuesOnCards() {
        // Readouts (e.g. "Clean up to -12 dBFS") colour their large value by state.
        for (status in Status.entries) {
            assertTrue(contrast(status.color.light, lightCard) >= 3.0, "$status light on card: ${contrast(status.color.light, lightCard)}")
            assertTrue(contrast(status.color.dark, darkCard) >= 3.0, "$status dark on card: ${contrast(status.color.dark, darkCard)}")
        }
    }

    @Test
    fun statusBannersReadAndKeepTheirHue() {
        for (status in Status.entries) {
            for (dark in listOf(false, true)) {
                val container = status.container.pick(dark)
                val text = status.onContainer.pick(dark)
                assertTrue(contrast(text, container) >= 4.5, "$status ${if (dark) "dark" else "light"}: ${contrast(text, container)}")
                val difference = abs(hue(container) - hue(status.color.pick(dark))).let { min(it, 360 - it) }
                assertTrue(difference < 25, "$status container changes hue by $difference°")
            }
        }
    }

    @Test
    fun appColoursAreBuiltAroundTheMeasuredBlue() {
        for ((scheme, dark) in listOf(AppColors.Light to false, AppColors.Dark to true)) {
            val name = if (dark) "dark" else "light"
            val measured = CurveRole.MEASURED.color.pick(dark)
            // One accent: buttons, links and tool icons are the hue of the measured curve.
            for ((role, color) in listOf("primary" to scheme.primary, "primaryContainer" to scheme.primaryContainer, "secondaryContainer" to scheme.secondaryContainer)) {
                val difference = abs(hue(color) - hue(measured)).let { min(it, 360 - it) }
                assertTrue(difference < 15, "$name $role is $difference° away from the measured blue")
            }
            // No second accent hue.
            assertEquals(scheme.secondary, scheme.tertiary)
            assertEquals(scheme.secondaryContainer, scheme.tertiaryContainer)
            // Text and buttons read.
            assertTrue(contrast(scheme.onPrimary, scheme.primary) >= 4.5, "$name onPrimary")
            assertTrue(contrast(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5, "$name onPrimaryContainer")
            assertTrue(contrast(scheme.primary, scheme.surface) >= 4.5, "$name link on page")
            assertTrue(contrast(scheme.primary, scheme.surfaceContainerHighest) >= 4.5, "$name link on card")
            assertTrue(contrast(scheme.onSurfaceVariant, scheme.surfaceContainerHighest) >= 4.5, "$name hint on card")
            // An error is the same red as "over the limit".
            assertEquals(Status.CRITICAL.color.pick(dark), scheme.error)
            assertEquals(Status.CRITICAL.container.pick(dark), scheme.errorContainer)
            assertTrue(contrast(scheme.onError, scheme.error) >= 4.5, "$name onError")
        }
    }

    @Test
    fun everyHarmonicAndRoleInTheResultsChartIsDistinct() {
        for (palette in listOf(ChartPalette.Light, ChartPalette.Dark)) {
            val ids = listOf(Curves.FUNDAMENTAL, Curves.THD, Curves.RUB_BUZZ_RMS, Curves.RUB_BUZZ_PEAK, Curves.RUB_BUZZ_NOISE) + (2..10).map(Curves::harmonic)
            val colors = ids.map { palette.curveStyle(it).color }
            assertEquals(ids.size, colors.toSet().size)
        }
    }

    @Test
    fun resultsCurvesUseTheSharedRoles() {
        val p = ChartPalette.Dark
        assertEquals(p.color(CurveRole.MEASURED), p.curveStyle(Curves.FUNDAMENTAL).color)
        assertEquals(p.color(CurveRole.THD), p.curveStyle(Curves.THD).color)
        assertEquals(Dash.DOTTED, p.curveStyle(Curves.RUB_BUZZ_NOISE).dash)
        assertEquals(p.harmonic(3), p.curveStyle(Curves.harmonic(3)).color)
        assertEquals(Dash.DASHED, p.style(CurveRole.TARGET).dash)
        // Colour follows the harmonic's order, not how many are shown.
        assertEquals(ChartPalette.Light.harmonic(2), HARMONIC_COLORS[0].light)
        assertFalse(ChartPalette.Light.harmonic(2) == ChartPalette.Dark.harmonic(2))
    }

    @Test
    fun appearanceRoundTrip() {
        val custom = Appearance(ThemeMode.DARK, dynamicColor = false)
        assertEquals(custom, AppearanceCodec.decode(AppearanceCodec.encode(custom)))
        assertEquals(Appearance(), AppearanceCodec.decode(emptyMap()))
        assertEquals(Appearance(), AppearanceCodec.decode(mapOf("appearance.theme" to "PINK", "appearance.wallpaperColors" to "maybe")))
        // The app's own colours by default; the old key was "on" for everyone, so it is ignored.
        assertFalse(Appearance().dynamicColor)
        assertFalse(AppearanceCodec.decode(mapOf("appearance.dynamicColor" to "true")).dynamicColor)
        assertTrue(AppearanceCodec.decode(AppearanceCodec.encode(Appearance(dynamicColor = true))).dynamicColor)
        // Distortion in dB unless percent was chosen.
        assertEquals(DistortionUnit.DB, Appearance().distortion)
        val percent = Appearance(distortion = DistortionUnit.PERCENT)
        assertEquals(percent, AppearanceCodec.decode(AppearanceCodec.encode(percent)))
        assertEquals(DistortionUnit.DB, AppearanceCodec.decode(mapOf("appearance.distortionUnit" to "PERMILLE")).distortion)
    }

    @Test
    fun themeModeFollowsTheSystemOnlyWhenAsked() {
        assertTrue(ThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(ThemeMode.SYSTEM.isDark(systemDark = false))
        assertTrue(ThemeMode.DARK.isDark(systemDark = false))
        assertFalse(ThemeMode.LIGHT.isDark(systemDark = true))
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance() + 0.05
        val lb = b.luminance() + 0.05
        return (max(la, lb) / min(la, lb)).toDouble()
    }

    /** OKLab (Björn Ottosson) of an sRGB colour. */
    private fun oklab(c: Color): DoubleArray {
        fun lin(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        val r = lin(c.red)
        val g = lin(c.green)
        val b = lin(c.blue)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    /** Colour difference in OKLab × 100 (about 2 is just noticeable). */
    private fun deltaE(a: Color, b: Color): Double {
        val x = oklab(a)
        val y = oklab(b)
        return 100 * Math.sqrt((x[0] - y[0]).pow(2) + (x[1] - y[1]).pow(2) + (x[2] - y[2]).pow(2))
    }

    private fun hue(c: Color): Double {
        val lab = oklab(c)
        // Greys have no hue; treat them as equal.
        if (hypot(lab[1], lab[2]) < 0.02) return 0.0
        return (atan2(lab[2], lab[1]) * 180 / PI + 360) % 360
    }
}
