package de.flkaiser.audioanalyzer.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import de.flkaiser.audioanalyzer.dsp.TapTracker
import de.flkaiser.audioanalyzer.live.WaterfallHistory
import de.flkaiser.audioanalyzer.tools.bands.SpectrumView

/** Taps of the BPM counter. The tracker is not observable, so the screen shows a snapshot that every change replaces. */
@Stable
class TapSession {
    private val tracker = TapTracker()

    var readings by mutableStateOf(tracker.readings())
        private set

    val restartAfterMs: Double get() = tracker.restartAfterMs

    /** Registers a tap; false if it was ignored as a duplicate. */
    fun tap(timeMs: Double): Boolean = tracker.tap(timeMs).also { if (it) readings = tracker.readings() }

    fun reset() {
        tracker.reset()
        readings = tracker.readings()
    }
}

/**
 * What the live tools show besides the app's state: zoom, cursor and bars of the spectrum, taps of the BPM
 * counter. [AppScaffold] keeps it while the tool's settings, the global settings or the wiki are open, and
 * [reset]s it when the tool is left.
 */
@Stable
class LiveViewState(view: SpectrumView = SpectrumView.LINE) {
    var spectrumView by mutableStateOf(view)
    private var chart: ChartState? = null
    var taps by mutableStateOf(TapSession())
        private set

    /** Zoom and cursor of the spectrum; they start over when the sample rate changes the frequency range. */
    fun chart(sampleRate: Int): ChartState {
        val fullX = WaterfallHistory.MIN_HZ..sampleRate / 2.0
        return chart?.takeIf { it.fullX == fullX } ?: ChartState(fullX, defaultY = LIVE_Y).also { chart = it }
    }

    fun reset() {
        spectrumView = SpectrumView.LINE
        chart = null
        taps = TapSession()
    }

    companion object {
        /** Turning the phone keeps the chosen bars, but not zoom and taps. */
        val Saver: Saver<LiveViewState, String> = Saver(
            save = { it.spectrumView.name },
            restore = { name -> LiveViewState(SpectrumView.entries.firstOrNull { it.name == name } ?: SpectrumView.LINE) },
        )
    }
}
