package de.flkaiser.audioanalyzer

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.flkaiser.audioanalyzer.ui.MeasurementViewModel
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerApp
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MeasurementViewModel = viewModel()
            val state by viewModel.state.collectAsStateWithLifecycle()
            val appearance = state.appearance
            val dark = appearance.theme.isDark(isSystemInDarkTheme())
            // Status and navigation bar icons follow the app's theme, also when it differs from the system's.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose {}
            }
            AudioAnalyzerTheme(dark = dark, dynamicColor = appearance.dynamicColor, distortion = appearance.distortion) {
                AudioAnalyzerApp(viewModel)
            }
        }
    }

    private companion object {
        // The scrims androidx.activity uses behind three-button navigation.
        val LIGHT_SCRIM = Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1B, 0x1B, 0x1B)
    }
}
