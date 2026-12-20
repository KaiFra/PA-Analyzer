package de.flkaiser.paanalyzer.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext

/**
 * Material theme plus the chart colours ([ChartTheme.palette]) for light or dark.
 * [dynamicColor] takes the buttons' and backgrounds' colours from the wallpaper (Android 12+);
 * the chart colours stay fixed either way, so a curve looks the same on every phone.
 */
@Composable
fun PaAnalyzerTheme(dark: Boolean = isSystemInDarkTheme(), dynamicColor: Boolean = true, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    CompositionLocalProvider(LocalChartPalette provides ChartPalette.of(dark)) {
        MaterialTheme(colorScheme = colors, content = content)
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
