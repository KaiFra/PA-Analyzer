package de.flkaiser.audioanalyzer.tools.spl

import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.ui.SaveToDatabaseButton
import de.flkaiser.audioanalyzer.ui.defaultRecordName
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import de.flkaiser.audioanalyzer.dsp.LevelCalibration
import de.flkaiser.audioanalyzer.dsp.LevelLog
import de.flkaiser.audioanalyzer.dsp.LevelStatus
import de.flkaiser.audioanalyzer.dsp.TimeWeighting
import de.flkaiser.audioanalyzer.tools.ChoiceChips
import de.flkaiser.audioanalyzer.tools.LabeledSlider
import de.flkaiser.audioanalyzer.tools.ReadoutCard
import de.flkaiser.audioanalyzer.tools.SettingsHeading
import de.flkaiser.audioanalyzer.tools.TabularNumbers
import de.flkaiser.audioanalyzer.tools.formatDb
import de.flkaiser.audioanalyzer.tools.shareFile
import de.flkaiser.audioanalyzer.ui.ChartTheme
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.Status
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Colour of a level state, from the app's status colours. */
@Composable
fun statusColor(status: LevelStatus): Color = ChartTheme.palette.status(
    when (status) {
        LevelStatus.OK -> Status.GOOD
        LevelStatus.WARNING -> Status.WARNING
        LevelStatus.EXCEEDED -> Status.CRITICAL
    },
)

/**
 * The sound level meter: the current A level large, the DIN 15905-5 values (moving LAeq over
 * 30 minutes and the C peak) against their limits, a two-minute trend and the 30-minute blocks.
 */
@Composable
fun SplScreen(state: SplUiState, actions: SplActions, modifier: Modifier = Modifier, database: ActiveDatabase? = null) {
    val context = LocalContext.current
    val r = state.reading
    val weightingLabel = if (state.settings.timeWeighting == TimeWeighting.FAST) "LAF" else "LAS"
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReadoutCard(weightingLabel, formatDb(r?.laDb ?: Double.NaN), Modifier.fillMaxWidth(), unit = "dB(A)", big = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReadoutCard("LCF", formatDb(r?.lcDb ?: Double.NaN), Modifier.weight(1f), unit = "dB(C)")
            ReadoutCard("LAeq since start", formatDb(state.laeqTotalDb), Modifier.weight(1f), unit = "dB(A)")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReadoutCard(
                "LAeq 30 min", formatDb(state.laeq30Db), Modifier.weight(1f), unit = "dB(A)",
                accent = statusColor(LevelLog.statusOf(state.laeq30Db, Double.NaN)).takeIf { state.laeq30Db.isFinite() },
            )
            ReadoutCard(
                "LCpeak max", formatDb(state.lcPeakMaxDb), Modifier.weight(1f), unit = "dB(C)",
                accent = statusColor(LevelLog.statusOf(Double.NaN, state.lcPeakMaxDb)).takeIf { state.lcPeakMaxDb.isFinite() },
            )
        }
        StatusLine(state)
        TrendChart(state.history, Modifier.fillMaxWidth().height(140.dp))
        if (!state.settings.calibration.calibrated) {
            Text(
                "Not calibrated: levels are a rough guess. Calibrate in the settings with a calibrator or a reference meter.",
                style = MaterialTheme.typography.bodySmall,
                color = ChartTheme.palette.status(Status.WARNING),
            )
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (state.blocks.isNotEmpty()) BlockTable(state)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    actions.logCsv()?.let { shareFile(context, "level-log.csv", "text/csv", it.toByteArray(), "Share level log") }
                },
                enabled = state.loggedSeconds > 0,
            ) { Text("Share log") }
            SaveToDatabaseButton(database, enabled = state.loggedSeconds > 0, defaultName = { defaultRecordName("Sound level") }, onSave = actions::save)
            TextButton(onClick = actions::clearLog, enabled = state.loggedSeconds > 0) { Text("Clear") }
        }
    }
}

@Composable
private fun StatusLine(state: SplUiState) {
    val status = when (state.status) {
        LevelStatus.OK -> Status.GOOD
        LevelStatus.WARNING -> Status.WARNING
        LevelStatus.EXCEEDED -> Status.CRITICAL
    }
    val palette = ChartTheme.palette
    val text = when (state.status) {
        LevelStatus.OK -> "Below the DIN 15905-5 limits (99 dB(A) over 30 min, 135 dB(C) peak)"
        LevelStatus.WARNING -> "Close to the DIN 15905-5 limits"
        LevelStatus.EXCEEDED -> "DIN 15905-5 limit exceeded"
    }
    val logged = state.loggedSeconds
    val duration = if (logged >= 60) "%d:%02d h logged".format(logged / 3600, logged / 60 % 60) else "$logged s logged"
    Row(
        Modifier.fillMaxWidth().background(palette.statusContainer(status), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = palette.onStatusContainer(status), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text(duration, style = MaterialTheme.typography.labelSmall, color = palette.onStatusContainer(status))
    }
}

/** Two-minute trend of the A level with the 99 dB line. */
@Composable
fun TrendChart(history: List<Float>, modifier: Modifier = Modifier) {
    // The level is the measured signal (blue); the limit is a state (red, dashed).
    val line = ChartTheme.palette.color(CurveRole.MEASURED)
    val limit = ChartTheme.palette.status(Status.CRITICAL)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labels = rememberTextMeasurer()
    // On the page background like every other chart.
    Canvas(modifier.padding(vertical = 8.dp)) {
        val lo = 40f
        val hi = 120f
        fun y(v: Float) = size.height * (1 - (v.coerceIn(lo, hi) - lo) / (hi - lo))
        for (v in listOf(60f, 80f, 100f)) {
            drawLine(grid, Offset(0f, y(v)), Offset(size.width, y(v)), strokeWidth = 1f)
            drawText(labels, v.toInt().toString(), Offset(4f, y(v) - 16.dp.toPx()), style = TextStyle(color = labelColor, fontSize = 10.sp))
        }
        drawLine(limit, Offset(0f, y(LevelLog.LAEQ_LIMIT_DB.toFloat())), Offset(size.width, y(LevelLog.LAEQ_LIMIT_DB.toFloat())), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
        if (history.size < 2) return@Canvas
        val step = size.width / (SplViewModel.HISTORY - 1)
        val start = size.width - (history.size - 1) * step
        val path = Path()
        history.forEachIndexed { i, v -> if (i == 0) path.moveTo(start, y(v)) else path.lineTo(start + i * step, y(v)) }
        drawPath(path, line, style = Stroke(width = 2.5f))
    }
}

@Composable
private fun BlockTable(state: SplUiState) {
    val time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    Column(Modifier.fillMaxWidth()) {
        Text("30-minute blocks", style = MaterialTheme.typography.titleSmall)
        HorizontalDivider()
        for (b in state.blocks.asReversed()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(
                    "${time.format(Instant.ofEpochSecond(b.startEpochSec))}-${time.format(Instant.ofEpochSecond(b.endEpochSec))}",
                    style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${formatDb(b.laeqDb)} dB(A)",
                    color = statusColor(LevelLog.statusOf(b.laeqDb, Double.NaN)),
                    style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers),
                    modifier = Modifier.weight(1f),
                )
                Text("${formatDb(b.lcPeakMaxDb)} dB(C)", style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers), modifier = Modifier.weight(1f))
                Text("%.0f %%".format(b.coverage * 100), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Settings of the level meter, shown on the tool's own settings page. */
@Composable
fun SplSettingsContent(state: SplUiState, actions: SplActions, modifier: Modifier = Modifier) {
    val s = state.settings
    var reference by remember { mutableStateOf("94.0") }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SettingsHeading("Meter", help = WikiTopic.SOUND_LEVEL)
        ChoiceChips("Time weighting", TimeWeighting.entries, s.timeWeighting, { "${it.label} (${(it.tauSec * 1000).toInt()} ms)" }) {
            actions.updateSettings(s.copy(timeWeighting = it))
        }

        SettingsHeading("Calibration", help = WikiTopic.SOUND_LEVEL)
        Text(
            if (s.calibration.calibrated) "Calibrated: full scale = %.1f dB SPL".format(s.calibration.offsetDb)
            else "Not calibrated (full scale assumed at %.0f dB SPL)".format(LevelCalibration.DEFAULT_OFFSET_DB),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Hold the phone at the calibrator (94 or 114 dB) or next to a reference meter, enter its level and tap Calibrate.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = reference,
                onValueChange = { reference = it },
                label = { Text("Reference dB") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { reference.replace(',', '.').toDoubleOrNull()?.let(actions::calibrateTo) },
                enabled = state.reading != null && reference.replace(',', '.').toDoubleOrNull() != null,
            ) { Text("Calibrate") }
        }
        LabeledSlider(
            "Full-scale level", s.calibration.offsetDb, 90.0..140.0, { "%.1f dB".format(it) },
            { actions.updateSettings(s.copy(calibration = LevelCalibration(it, calibrated = true))) }, step = 0.1,
        )
        TextButton(onClick = actions::resetCalibration) { Text("Reset calibration") }

        SettingsHeading("DIN 15905-5 log", help = WikiTopic.DIN_15905)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Log levels while the meter runs", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = s.logging, onCheckedChange = { actions.updateSettings(s.copy(logging = it)) })
        }
        LabeledSlider(
            "Correction K1", s.correctionDb, -10.0..10.0, { "%+.1f dB".format(it) },
            { actions.updateSettings(s.copy(correctionDb = it)) }, step = 0.5,
            description = "When measuring at the mixing desk: the loudest audience spot minus the desk position, measured beforehand with pink noise.",
        )
    }
}
