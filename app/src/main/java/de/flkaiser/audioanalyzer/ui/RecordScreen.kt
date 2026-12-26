package de.flkaiser.audioanalyzer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.dsp.CurveRoleId
import de.flkaiser.audioanalyzer.dsp.MeasurementRecord
import de.flkaiser.audioanalyzer.dsp.MeasurementType
import de.flkaiser.audioanalyzer.dsp.Quantity
import de.flkaiser.audioanalyzer.dsp.ResultValue
import de.flkaiser.audioanalyzer.dsp.SetupEntry

/** Measurement types that can be opened in their tool again (the others are shown on the record page only). */
val OPENS_IN_TOOL = setOf(MeasurementType.FREQUENCY_RESPONSE, MeasurementType.ROOM_MAP)

/** The curves of [record] of [quantity] for its chart, in the colours of their roles. */
fun recordCurves(record: MeasurementRecord, quantity: Quantity, palette: ChartPalette): List<ChartCurve> {
    var other = 0
    val steps = record.curves.maxOfOrNull { it.step } ?: 0
    return record.curves.filter { it.quantity == quantity && !it.isEmpty }.map { c ->
        // Runs of a series take a sequential scale, so the order of the steps can be seen.
        val style = if (c.step > 0) {
            CurveStyle(palette.step(c.step, steps), width = 1.5f)
        } else {
            palette.recordStyle(c.role, c.key, if (c.role == CurveRoleId.OTHER || c.role == CurveRoleId.HARMONIC) other++ else 0)
        }
        ChartCurve(c.key, c.label, c.x, c.y, style)
    }
}

/**
 * One measurement of the database, whatever tool took it: its curves (one chart per quantity),
 * results, setup and notes, like an operation's result windows in dB-Lab.
 */
@Composable
fun RecordScreen(state: DatabaseUiState, actions: DatabaseActions, app: AppActions, openInTool: (Long, MeasurementType) -> Unit) {
    val open = state.record
    if (open == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(if (state.loading) "Loading…" else "The measurement is no longer in this database.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val record = open.record
    val active = state.databases.active
    val info = active?.records?.firstOrNull { it.id == open.id }
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<RecordDialog?>(null) }
    val palette = ChartTheme.palette

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(typeIcon(record.type), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(record.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(record.type.label, info?.let { active.objectName(it.objectId) }, formatDateTime(record.createdAtMillis)).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (record.type in OPENS_IN_TOOL) {
                Button(onClick = { openInTool(open.id, record.type) }) { Text("Open in tool") }
                Spacer(Modifier.width(4.dp))
            }
            IconButton(onClick = { dialog = RecordDialog.Rename }) { Icon(Icons.Filled.Edit, contentDescription = "Rename") }
            IconButton(onClick = { actions.exportRecord()?.let { shareMeasurement(context, it) } }) { Icon(Icons.Filled.Share, contentDescription = "Share as CSV") }
            TextButton(onClick = { dialog = RecordDialog.Move }) { Text("Move") }
            IconButton(onClick = { dialog = RecordDialog.Delete }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
        }

        val quantities = open.quantities
        val quantity = state.recordQuantity?.takeIf { it in quantities } ?: quantities.firstOrNull()
        if (quantity != null) {
            if (quantities.size > 1) QuantityChips(quantities, quantity, actions::selectRecordQuantity)
            val curves = recordCurves(record, quantity, palette)
            RecordChart(
                quantity = quantity,
                curves = curves,
                visible = curves.map { it.id }.toSet() - state.recordHidden,
                onToggle = actions::toggleRecordCurve,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                plotModifier = Modifier.fillMaxWidth().height(260.dp),
            )
        }
        ValueSection("Results", record.values)
        SetupSection("Setup", record.setup)
        NotesSection(record.notes) { dialog = RecordDialog.Notes }
        Spacer(Modifier.height(24.dp))
    }

    when (dialog) {
        null -> Unit
        RecordDialog.Rename -> TextInputDialog("Rename measurement", "Name", record.name, "Rename", onConfirm = { actions.renameRecord(open.id, it); dialog = null }, onDismiss = { dialog = null })
        RecordDialog.Notes -> NotesDialog(record.notes, onSave = { actions.setNotes(open.id, it); dialog = null }, onDismiss = { dialog = null })
        RecordDialog.Move -> ObjectPickerDialog("Move to", active?.objects.orEmpty(), info?.objectId, onPick = { actions.move(listOf(open.id), it); dialog = null }, onDismiss = { dialog = null })
        RecordDialog.Delete -> ConfirmDialog(
            "Delete measurement?",
            "“${record.name}” is removed from the database, with its recording.",
            "Delete",
            onConfirm = {
                actions.delete(listOf(open.id))
                dialog = null
                app.selectPage(Page.DATABASE)
            },
            onDismiss = { dialog = null },
        )
    }
}

private enum class RecordDialog { Rename, Notes, Move, Delete }

@Composable
fun QuantityChips(quantities: List<Quantity>, selected: Quantity, onSelect: (Quantity) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (q in quantities) FilterChip(selected = q == selected, onClick = { onSelect(q) }, label = { Text(q.label) })
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
}

@Composable
private fun ValueSection(title: String, values: List<ResultValue>) {
    if (values.isEmpty()) return
    SectionTitle(title)
    for (v in values) {
        val warning = v.key.startsWith("warning")
        LabeledRow(v.label, v.format(distortion = ChartTheme.distortion), valueColor = if (warning) ChartTheme.palette.status(Status.WARNING) else null)
    }
}

@Composable
private fun SetupSection(title: String, setup: List<SetupEntry>) {
    if (setup.isEmpty()) return
    SectionTitle(title)
    for (s in setup) LabeledRow(s.label, s.value)
}

@Composable
private fun LabeledRow(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.45f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = valueColor ?: MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(0.55f))
    }
}

@Composable
private fun NotesSection(notes: String, onEdit: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle("Notes")
        IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edit notes", modifier = Modifier.size(18.dp)) }
    }
    Text(
        notes.ifBlank { "Where and how it was measured, what was changed" },
        style = MaterialTheme.typography.bodyMedium,
        color = if (notes.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun NotesDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Notes") },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 3, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onSave(text.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
