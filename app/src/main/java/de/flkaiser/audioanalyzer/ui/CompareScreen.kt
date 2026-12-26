package de.flkaiser.audioanalyzer.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.dsp.ComparisonRow
import de.flkaiser.audioanalyzer.dsp.Quantity
import de.flkaiser.audioanalyzer.dsp.RecordComparison
import de.flkaiser.audioanalyzer.wiki.WikiTopic

/** The curves of all compared measurements of [quantity]: one colour per measurement, its curves solid, dashed, dotted. */
fun comparisonCurves(c: ComparisonState, quantity: Quantity, palette: ChartPalette): List<ChartCurve> =
    c.records.flatMapIndexed { slot, r ->
        val curves = r.curves.filter { it.quantity == quantity && !it.isEmpty }
        curves.mapIndexed { index, curve ->
            val label = if (curves.size == 1) r.name else "${r.name}: ${curve.label}"
            ChartCurve(RecordComparison.curveId(slot, curve.key), label, curve.x, curve.y, palette.compareStyle(slot, index))
        }
    }

/**
 * Measurements of any type side by side: curves of one quantity overlaid (a sweep's response next to a
 * transfer function, THD of two amplifiers, RT60 of two rooms), results and setup in a table.
 */
@Composable
fun CompareScreen(state: DatabaseUiState, actions: DatabaseActions) {
    val c = state.comparison
    if (c == null || c.records.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(if (state.loading) "Loading…" else "Tick measurements on the database page to compare them.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val palette = ChartTheme.palette
    var allSetup by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        Spacer(Modifier.height(6.dp))
        c.records.forEachIndexed { slot, r ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
                CurveSwatch(palette.compareStyle(slot, 0))
                Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false))
                Text("  ${r.type.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        val quantities = c.quantities
        val quantity = c.quantity?.takeIf { it in quantities } ?: quantities.firstOrNull()
        if (quantity == null) {
            Text("These measurements have no curves.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp))
        } else {
            Spacer(Modifier.height(6.dp))
            QuantityChips(quantities, quantity, actions::selectQuantity)
            val curves = comparisonCurves(c, quantity, palette)
            val offsets = if (c.alignLevels && quantity == Quantity.LEVEL) {
                val o = RecordComparison.levelOffsets(c.records)
                curves.associate { it.id to o[it.id.substringBefore(':').toInt()] }
            } else {
                emptyMap()
            }
            RecordChart(
                quantity = quantity,
                curves = curves,
                visible = c.visible,
                onToggle = actions::toggleCurve,
                offsets = offsets,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                plotModifier = Modifier.fillMaxWidth().height(280.dp),
            )
            if (quantity == Quantity.LEVEL && c.records.size > 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = c.alignLevels, onCheckedChange = actions::alignLevels)
                    Text(
                        "Align levels at 200 Hz-2 kHz",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp).weight(1f),
                    )
                    InfoButton(WikiTopic.DATABASE)
                }
            }
        }
        ComparisonTable("Results", c, RecordComparison.valueRows(c.records, ChartTheme.distortion), palette)
        val setup = RecordComparison.setupRows(c.records)
        val shownSetup = if (allSetup) setup else setup.filter { it.differs }
        ComparisonTable(if (allSetup) "Setup" else "Setup (differences)", c, shownSetup, palette)
        if (setup.isNotEmpty()) {
            TextButton(onClick = { allSetup = !allSetup }) { Text(if (allSetup) "Show differences only" else "Show all settings (${setup.size})") }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ComparisonTable(title: String, c: ComparisonState, rows: List<ComparisonRow>, palette: ChartPalette) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
    if (rows.isEmpty()) {
        Text("No differences.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val labelWidth = 128.dp
    val cellWidth = if (c.records.size <= 2) 112.dp else 96.dp
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.width(labelWidth)) {
            Text("", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 3.dp))
            for (row in rows) {
                Text(row.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(36.dp).padding(vertical = 3.dp, horizontal = 2.dp))
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            c.records.forEachIndexed { slot, r ->
                Column(Modifier.width(cellWidth).padding(start = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                        CurveSwatch(palette.compareStyle(slot, 0))
                        Text(r.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
                    }
                    for (row in rows) {
                        val cell = row.cells.getOrNull(slot)
                        Text(
                            cell ?: "-",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (row.differs && cell != null) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (row.differs && cell != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .height(36.dp)
                                .fillMaxWidth()
                                .padding(vertical = 3.dp, horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
