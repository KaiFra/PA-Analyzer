package de.flkaiser.audioanalyzer.tools.feedback

import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.ui.SaveToDatabaseButton
import de.flkaiser.audioanalyzer.ui.defaultRecordName
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.dsp.FeedbackFinder
import de.flkaiser.audioanalyzer.dsp.FeedbackSettings
import de.flkaiser.audioanalyzer.dsp.RingingFrequency
import de.flkaiser.audioanalyzer.tools.LabeledSlider
import de.flkaiser.audioanalyzer.tools.SettingsHeading
import de.flkaiser.audioanalyzer.tools.TabularNumbers
import de.flkaiser.audioanalyzer.tools.formatHz
import de.flkaiser.audioanalyzer.tools.shareFile
import de.flkaiser.audioanalyzer.ui.ChartState
import de.flkaiser.audioanalyzer.ui.ChartTheme
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.FrequencyPlot
import de.flkaiser.audioanalyzer.ui.Status
import de.flkaiser.audioanalyzer.ui.PlotMarker
import de.flkaiser.audioanalyzer.ui.PlotReduce
import de.flkaiser.audioanalyzer.ui.PlotSeries
import de.flkaiser.audioanalyzer.wiki.WikiTopic

/**
 * Ringing out: the live spectrum with the frequencies that fed back marked, and a list of
 * notch filters to set on the monitor or main EQ.
 */
@Composable
fun FeedbackScreen(state: FeedbackUiState, actions: FeedbackActions, modifier: Modifier = Modifier, database: ActiveDatabase? = null) {
    val context = LocalContext.current
    val chart = remember { ChartState(40.0..20_000.0, defaultY = -110.0..0.0) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Open the microphone on stage, then raise the gain slowly. Frequencies that start to ring are listed with a notch to set; raise the gain again until the next one rings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Ringing frequencies are a state (over the limit), not a curve: status colours.
        val palette = ChartTheme.palette
        val markers = state.found.map { PlotMarker(it.frequencyHz, it.maxLevelDb, formatHz(FeedbackFinder.displayFrequency(it.frequencyHz)), palette.status(Status.CRITICAL)) } +
            state.candidates.filter { c -> state.found.none { FeedbackFinder.sameFrequency(it.frequencyHz, c.frequencyHz) } }
                .map { PlotMarker(it.frequencyHz, it.levelDb, "?", palette.status(Status.WARNING)) }
        val y = chart.yRange ?: (-110.0..0.0)
        FrequencyPlot(
            series = if (state.frequencies.isEmpty()) emptyList() else listOf(PlotSeries(state.frequencies, state.levelDb, palette.style(CurveRole.MEASURED, width = 1.5f), fill = true, reduce = PlotReduce.MAX)),
            xRange = chart.xRange,
            yRange = y,
            cursorHz = chart.cursorHz,
            gestures = chart.gestures { y },
            markers = markers,
            modifier = Modifier.fillMaxWidth().height(230.dp),
        )
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Feedback frequencies (${state.found.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = actions::clear, enabled = state.found.isNotEmpty()) { Text("Clear") }
        }
        HorizontalDivider()
        if (state.found.isEmpty()) {
            Text(
                if (state.running) "Listening… nothing rings yet." else "Not listening.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for (r in state.found) FoundRow(r, state.settings.notchQ, highlight = r.frequencyHz == state.latest?.frequencyHz) { actions.remove(r.frequencyHz) }
        if (state.found.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    shareFile(context, "feedback-notches.txt", "text/plain", notchText(state.found, state.settings.notchQ).toByteArray(), "Share notch filters")
                }) { Text("Share notch list") }
                SaveToDatabaseButton(database, enabled = true, defaultName = { defaultRecordName("Feedback") }, onSave = actions::save)
            }
        }
    }
}

@Composable
private fun FoundRow(r: RingingFrequency, q: Double, highlight: Boolean, onRemove: () -> Unit) {
    // The newest frequency is highlighted like any critical banner: red container, text in its "on" colour.
    val palette = ChartTheme.palette
    val ringing = if (highlight) palette.onStatusContainer(Status.CRITICAL) else palette.status(Status.CRITICAL)
    val text = if (highlight) palette.onStatusContainer(Status.CRITICAL) else MaterialTheme.colorScheme.onSurface
    val muted = if (highlight) palette.onStatusContainer(Status.CRITICAL) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth()
            .background(if (highlight) palette.statusContainer(Status.CRITICAL) else Color.Transparent, RoundedCornerShape(8.dp))
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                formatHz(FeedbackFinder.displayFrequency(r.frequencyHz)),
                style = MaterialTheme.typography.titleMedium.merge(TabularNumbers),
                fontWeight = FontWeight.SemiBold,
                color = text,
            )
            Text(
                listOfNotNull(r.note?.toString(), if (r.count > 1) "rang ${r.count}×" else null, "%.0f dB above the rest".format(r.prominenceDb)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("%.1f dB".format(-r.depthDb), style = MaterialTheme.typography.titleMedium.merge(TabularNumbers), color = ringing)
            Text("Q %.0f".format(q), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, contentDescription = "Remove", tint = text) }
    }
}

fun notchText(found: List<RingingFrequency>, q: Double): String = buildString {
    append("Feedback notches (peak filters)\n")
    for (r in found) append("%s  %.1f dB  Q %.0f%s\n".format(formatHz(FeedbackFinder.displayFrequency(r.frequencyHz)), -r.depthDb, q, r.note?.let { "  ($it)" } ?: ""))
}

@Composable
fun FeedbackSettingsContent(settings: FeedbackSettings, onChange: (FeedbackSettings) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SettingsHeading("Detection", help = WikiTopic.FEEDBACK)
        LabeledSlider(
            "Prominence", settings.prominenceDb, 6.0..30.0, { "%.0f dB".format(it) }, { onChange(settings.copy(prominenceDb = it)) }, step = 1.0,
            description = "How far a peak must stand above its surroundings. Lower finds feedback earlier, but also sustained notes.",
        )
        LabeledSlider("Hold time", settings.holdSec, 0.1..2.0, { "%.1f s".format(it) }, { onChange(settings.copy(holdSec = it)) }, step = 0.1)
        LabeledSlider("Minimum level", settings.minLevelDb, -100.0..-20.0, { "%.0f dBFS".format(it) }, { onChange(settings.copy(minLevelDb = it)) }, step = 5.0)
        SettingsHeading("Notch filters", help = WikiTopic.EQ_FILTERS)
        LabeledSlider("First depth", settings.firstDepthDb, 3.0..12.0, { "%.0f dB".format(it) }, {
            onChange(settings.copy(firstDepthDb = it, maxDepthDb = maxOf(settings.maxDepthDb, it)))
        }, step = 1.0)
        LabeledSlider("Maximum depth", settings.maxDepthDb, settings.firstDepthDb..18.0, { "%.0f dB".format(it) }, { onChange(settings.copy(maxDepthDb = it)) }, step = 1.0,
            description = "Each time a frequency rings again its notch gets ${settings.stepDb.toInt()} dB deeper, up to this.")
        LabeledSlider("Q", settings.notchQ, 2.0..20.0, { "%.0f".format(it) }, { onChange(settings.copy(notchQ = it)) }, step = 1.0,
            description = "10 is about 1/7 octave, the narrowest many mixers offer.")
    }
}
