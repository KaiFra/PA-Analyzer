package de.flkaiser.audioanalyzer.ui

import de.flkaiser.audioanalyzer.dsp.DistortionUnit

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Material theme plus the chart colours ([ChartTheme.palette]) for light or dark.
 * The app's own colours ([AppColors]) are built around the blue of the measured curve, so
 * buttons, tiles and charts look like one system. [dynamicColor] (off by default) takes the
 * buttons' and backgrounds' colours from the wallpaper instead (Android 12+); the chart and
 * state colours stay fixed either way, so a curve and a warning look the same on every phone.
 */
@Composable
fun AudioAnalyzerTheme(
    dark: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    distortion: DistortionUnit = DistortionUnit.DB,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            AppColors.withStateColors(if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context), dark)
        else -> AppColors.scheme(dark)
    }
    CompositionLocalProvider(LocalChartPalette provides ChartPalette.of(dark), LocalDistortionUnit provides distortion) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

/**
 * The app's colour scheme (overview: docs/COLORS.md). One accent, the blue of the measured curve
 * ([CurveRole.MEASURED]), in Material's tonal steps: a deeper blue for buttons and links in the
 * light theme, a lighter one in the dark theme, a pale blue for selected chips and tool icons.
 * Backgrounds are neutral greys with a hint of that blue. There is no second accent colour:
 * colour on a screen means a curve ([CurveRole]) or a state ([Status]).
 *
 * Errors use the [Status.CRITICAL] red, so "over the limit" and "something went wrong" are the
 * same red everywhere. Steps come from Material's colour utilities (tonal spot, 2021 spec) for
 * the seed #1F6FD6, with the primary at the seed's full chroma.
 */
object AppColors {
    val Light: ColorScheme = withStateColors(
        lightColorScheme(
            primary = Color(0xFF005CBB),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFD7E2FF),
            onPrimaryContainer = Color(0xFF00458F),
            inversePrimary = Color(0xFFABC7FF),
            secondary = Color(0xFF565E71),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFDAE2F9),
            onSecondaryContainer = Color(0xFF3E4759),
            // No third hue: whatever Material draws in "tertiary" looks like the secondary.
            tertiary = Color(0xFF565E71),
            onTertiary = Color(0xFFFFFFFF),
            tertiaryContainer = Color(0xFFDAE2F9),
            onTertiaryContainer = Color(0xFF3E4759),
            background = Color(0xFFF9F9FF),
            onBackground = Color(0xFF1A1C20),
            surface = Color(0xFFF9F9FF),
            onSurface = Color(0xFF1A1C20),
            surfaceVariant = Color(0xFFE0E2EC),
            onSurfaceVariant = Color(0xFF44474E),
            surfaceTint = Color(0xFF005CBB),
            inverseSurface = Color(0xFF2E3036),
            inverseOnSurface = Color(0xFFF0F0F7),
            outline = Color(0xFF74777F),
            outlineVariant = Color(0xFFC4C6D0),
            scrim = Color(0xFF000000),
            surfaceBright = Color(0xFFF9F9FF),
            surfaceDim = Color(0xFFD9D9E0),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF3F3FA),
            surfaceContainer = Color(0xFFEDEDF4),
            surfaceContainerHigh = Color(0xFFE8E7EE),
            surfaceContainerHighest = Color(0xFFE2E2E9),
        ),
        dark = false,
    )

    val Dark: ColorScheme = withStateColors(
        darkColorScheme(
            primary = Color(0xFFABC7FF),
            onPrimary = Color(0xFF002F66),
            primaryContainer = Color(0xFF00458F),
            onPrimaryContainer = Color(0xFFD7E2FF),
            inversePrimary = Color(0xFF005CBB),
            secondary = Color(0xFFBEC6DC),
            onSecondary = Color(0xFF283041),
            secondaryContainer = Color(0xFF3E4759),
            onSecondaryContainer = Color(0xFFDAE2F9),
            tertiary = Color(0xFFBEC6DC),
            onTertiary = Color(0xFF283041),
            tertiaryContainer = Color(0xFF3E4759),
            onTertiaryContainer = Color(0xFFDAE2F9),
            background = Color(0xFF111318),
            onBackground = Color(0xFFE2E2E9),
            surface = Color(0xFF111318),
            onSurface = Color(0xFFE2E2E9),
            surfaceVariant = Color(0xFF44474E),
            onSurfaceVariant = Color(0xFFC4C6D0),
            surfaceTint = Color(0xFFABC7FF),
            inverseSurface = Color(0xFFE2E2E9),
            inverseOnSurface = Color(0xFF2E3036),
            outline = Color(0xFF8E9099),
            outlineVariant = Color(0xFF44474E),
            scrim = Color(0xFF000000),
            surfaceBright = Color(0xFF37393E),
            surfaceDim = Color(0xFF111318),
            surfaceContainerLowest = Color(0xFF0C0E13),
            surfaceContainerLow = Color(0xFF1A1C20),
            surfaceContainer = Color(0xFF1E2025),
            surfaceContainerHigh = Color(0xFF282A2F),
            surfaceContainerHighest = Color(0xFF33353A),
        ),
        dark = true,
    )

    fun scheme(dark: Boolean): ColorScheme = if (dark) Dark else Light

    /** [scheme] with the error colours taken from [Status.CRITICAL]; also used for the wallpaper colours. */
    fun withStateColors(scheme: ColorScheme, dark: Boolean): ColorScheme {
        val critical = Status.CRITICAL
        return scheme.copy(
            error = critical.color.pick(dark),
            onError = if (dark) Color(0xFF690007) else Color(0xFFFFFFFF),
            errorContainer = critical.container.pick(dark),
            onErrorContainer = critical.onContainer.pick(dark),
        )
    }
}

/** Style of a curve of the results chart, by its id ([Curves]). */
fun ChartPalette.curveStyle(id: String): CurveStyle = when (id) {
    Curves.FUNDAMENTAL -> style(CurveRole.MEASURED)
    Curves.THD -> style(CurveRole.THD)
    Curves.RUB_BUZZ_RMS -> style(CurveRole.RUB_BUZZ_RMS)
    Curves.RUB_BUZZ_PEAK -> style(CurveRole.RUB_BUZZ_PEAK)
    Curves.RUB_BUZZ_NOISE -> style(CurveRole.NOISE_FLOOR)
    else -> CurveStyle(harmonic(id.removePrefix("h").toIntOrNull() ?: 2), width = 1.5f)
}

/** Style of a results curve in the current theme. */
@Composable
fun curveStyle(id: String): CurveStyle = ChartTheme.palette.curveStyle(id)
