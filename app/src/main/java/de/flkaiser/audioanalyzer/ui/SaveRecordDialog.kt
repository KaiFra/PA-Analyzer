package de.flkaiser.audioanalyzer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.data.DbObject
import de.flkaiser.audioanalyzer.data.SaveTarget

/**
 * Asks for the name of a measurement and the object it goes to in the open database
 * (or a new object). Used by the Save button of every tool.
 */
@Composable
fun SaveRecordDialog(
    title: String,
    initialName: String,
    database: ActiveDatabase?,
    onSave: (name: String, target: SaveTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var objectId by remember { mutableStateOf(database?.activeObject?.id) }
    var newObject by remember { mutableStateOf(false) }
    var newObjectName by remember { mutableStateOf("") }
    val valid = name.isNotBlank() && (!newObject || newObjectName.isNotBlank())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(
                    "Object in “${database?.name ?: "the database"}”",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                )
                Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    for (o in database?.objects.orEmpty()) {
                        ObjectChoice(o.name, selected = !newObject && objectId == o.id) {
                            objectId = o.id
                            newObject = false
                        }
                    }
                    ObjectChoice("New object…", selected = newObject) { newObject = true }
                }
                if (newObject) {
                    OutlinedTextField(
                        value = newObjectName,
                        onValueChange = { newObjectName = it },
                        label = { Text("Object name, e.g. Top left") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim(), if (newObject) SaveTarget(null, newObjectName.trim()) else SaveTarget(objectId)) },
                enabled = valid,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ObjectChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Asks for one line of text, e.g. a new name. */
@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
                OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(value.trim()) }, enabled = value.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Picks one of the database's objects, e.g. to move measurements there. */
@Composable
fun ObjectPickerDialog(title: String, objects: List<DbObject>, current: Long?, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                for (o in objects) ObjectChoice(o.name, selected = o.id == current) { onPick(o.id) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Asks before something is deleted. */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "Save" for a tool's result: asks for name and object, then hands both to [onSave]. */
@Composable
fun SaveToDatabaseButton(
    database: ActiveDatabase?,
    enabled: Boolean,
    defaultName: () -> String,
    onSave: (name: String, target: SaveTarget) -> Unit,
    label: String = "Save",
) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.material3.OutlinedButton(onClick = { open = true }, enabled = enabled) {
        androidx.compose.material3.Icon(DatabaseIcon, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(18.dp))
        Text(label)
    }
    if (open) {
        SaveRecordDialog(
            title = "Save to database",
            initialName = remember { defaultName() },
            database = database,
            onSave = { name, target -> open = false; onSave(name, target) },
            onDismiss = { open = false },
        )
    }
}

/** Default name of a new measurement: the tool and the time, e.g. "Sub/top alignment 21.12.26 22:10". */
fun defaultRecordName(tool: String, millis: Long = System.currentTimeMillis()): String = "$tool ${formatDateTime(millis)}"
