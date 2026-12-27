@file:OptIn(ExperimentalFoundationApi::class)

package de.flkaiser.audioanalyzer.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.data.DatabaseSummary
import de.flkaiser.audioanalyzer.data.DbObject
import de.flkaiser.audioanalyzer.data.RecordInfo
import de.flkaiser.audioanalyzer.data.UnreadableDatabase
import de.flkaiser.audioanalyzer.dsp.MeasurementType
import de.flkaiser.audioanalyzer.tools.shareExistingFile
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import java.text.DateFormat
import java.util.Date

/** The icon of a measurement type: the one of its tool's tile. */
fun typeIcon(type: MeasurementType): ImageVector = when (type) {
    MeasurementType.FREQUENCY_RESPONSE -> Icons.Filled.PlayArrow
    MeasurementType.MULTITONE -> MultitoneIcon
    MeasurementType.ROOM_MAP -> RoomIcon
    MeasurementType.ALIGNMENT -> Icons.Filled.Build
    MeasurementType.STEPPED -> Icons.Filled.KeyboardArrowUp
    MeasurementType.TRANSFER_FUNCTION -> Icons.Filled.Refresh
    MeasurementType.FEEDBACK -> Icons.Filled.Warning
    MeasurementType.SOUND_LEVEL -> Icons.Filled.Notifications
    else -> DatabaseIcon
}

fun formatDateTime(millis: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(millis))

/** The most telling results of a measurement for the list, e.g. "Delay 2.35 ms · Polarity Invert". */
fun summary(info: RecordInfo, max: Int = 2): String =
    info.values.filter { it.key != "points" && !it.key.startsWith("warning") && (it.text != null || it.value.isFinite()) }
        .take(max).joinToString(" · ") { "${it.label} ${it.format()}" }

/**
 * The database page, like a dB-Lab database: objects with their measurements of any type.
 * Tap a measurement to see its results; tick several to compare them.
 */
@Composable
fun DatabaseScreen(state: DatabaseUiState, actions: DatabaseActions, app: AppActions) {
    val active = state.databases.active
    if (active == null) {
        val problem = state.databases.problem
        if (problem != null) NoDatabase(problem, state.databases.unreadable, actions)
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Opening the database…") }
        return
    }
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<DbDialog?>(null) }
    var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) actions.importDatabase(uri)
    }
    val selection = state.selection
    // Without measurements of the filtered type, or of any other, there are no chips to end the filter with.
    LaunchedEffect(active.records) {
        val types = active.records.map { it.type.id }.distinct()
        if (types.size < 2 || typeFilter !in types) typeFilter = null
    }
    val records = active.records.filter { typeFilter == null || it.type.id == typeFilter }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "header") {
                DatabaseHeader(
                    active,
                    onSwitch = { dialog = DbDialog.Switch },
                    onRename = { dialog = DbDialog.RenameDatabase },
                    onShare = { actions.exportDatabase { file, name -> shareDatabase(context, file, name) } },
                    onDelete = { dialog = DbDialog.DeleteDatabase },
                )
            }
            for (file in state.databases.unreadable) item(key = "u${file.fileName}") { UnreadableFile(file, actions) }
            item(key = "target") { SaveTargetLine(active) { dialog = DbDialog.PickActiveObject } }
            val types = active.records.map { it.type }.distinct()
            if (types.size > 1) {
                item(key = "filter") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = typeFilter == null, onClick = { typeFilter = null }, label = { Text("All ${active.records.size}") })
                        for (t in types) {
                            FilterChip(
                                selected = typeFilter == t.id,
                                onClick = { typeFilter = if (typeFilter == t.id) null else t.id },
                                leadingIcon = { Icon(typeIcon(t), contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("${t.label} ${active.records.count { it.type == t }}") },
                            )
                        }
                    }
                }
            }
            if (active.records.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "No measurements yet. The measuring tools have a Save button that puts their result here, into the object chosen above; the room map saves by itself. " +
                            "Objects are what you measure: a speaker, a position, a venue.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
            for (obj in active.objects) {
                val items = records.filter { it.objectId == obj.id }
                if (typeFilter != null && items.isEmpty()) continue
                item(key = "o${obj.id}") {
                    ObjectHeader(
                        obj,
                        count = items.size,
                        saving = obj.id == active.activeObject?.id,
                        onSaveHere = { actions.setActiveObject(obj.id) },
                        onEdit = { dialog = DbDialog.EditObject(obj) },
                        onDelete = { dialog = DbDialog.DeleteObject(obj, active.records.count { it.objectId == obj.id }) },
                        canDelete = active.objects.size > 1,
                        onSelectAll = { items.filter { it.id !in selection }.forEach { actions.toggleSelection(it.id) } },
                    )
                }
                items(items, key = { "m${it.id}" }) { info ->
                    RecordRow(
                        info,
                        selected = info.id in selection,
                        selecting = selection.isNotEmpty(),
                        onOpen = {
                            actions.openRecord(info.id)
                            app.selectPage(Page.RECORD)
                        },
                        onToggle = { actions.toggleSelection(info.id) },
                    )
                }
                if (items.isEmpty()) {
                    item(key = "e${obj.id}") {
                        Text(
                            "No measurements",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp, top = 2.dp, bottom = 6.dp),
                        )
                    }
                }
            }
            item(key = "add") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { dialog = DbDialog.AddObject }) { Text("Add object") }
                    TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text("Open database file") }
                }
            }
        }
        if (selection.isNotEmpty()) {
            SelectionBar(
                count = selection.size,
                onCompare = {
                    actions.compare(selection)
                    app.selectPage(Page.COMPARE)
                },
                onMove = { dialog = DbDialog.Move(selection) },
                onDelete = { dialog = DbDialog.DeleteRecords(selection) },
                onClear = actions::clearSelection,
            )
        }
    }

    when (val d = dialog) {
        null -> Unit
        DbDialog.Switch -> DatabasesDialog(
            state.databases.all,
            active.fileName,
            onOpen = { actions.switchDatabase(it); dialog = null },
            onNew = { dialog = DbDialog.NewDatabase },
            onImport = { dialog = null; importLauncher.launch(arrayOf("*/*")) },
            onDismiss = { dialog = null },
        )
        DbDialog.NewDatabase -> TextInputDialog(
            "New database", "Name, e.g. room or project and date", "", "Create",
            onConfirm = { actions.createDatabase(it); dialog = null },
            onDismiss = { dialog = null },
            text = "A database is one file with objects and their measurements. The new one is opened; the others stay as they are.",
        )
        DbDialog.RenameDatabase -> TextInputDialog("Rename database", "Name", active.name, "Rename", onConfirm = { actions.renameDatabase(it); dialog = null }, onDismiss = { dialog = null })
        DbDialog.DeleteDatabase -> ConfirmDialog(
            "Delete database?",
            "“${active.name}” with all ${active.records.size} measurements will be removed from this phone. Share the file first to keep a copy.",
            "Delete",
            onConfirm = { actions.deleteDatabase(active.fileName); dialog = null },
            onDismiss = { dialog = null },
        )
        DbDialog.PickActiveObject -> ObjectPickerDialog(
            "Save new measurements in",
            active.objects,
            active.activeObject?.id,
            onPick = { actions.setActiveObject(it); dialog = null },
            onDismiss = { dialog = null },
        )
        DbDialog.AddObject -> TextInputDialog(
            "Add object", "Name, e.g. Top left", "", "Add",
            onConfirm = { actions.addObject(it); dialog = null },
            onDismiss = { dialog = null },
            text = "An object is what you measure: a speaker, a position or a venue. New measurements are saved in it.",
        )
        is DbDialog.EditObject -> TextInputDialog("Rename object", "Name", d.obj.name, "Rename", onConfirm = { actions.updateObject(d.obj.id, it, d.obj.notes); dialog = null }, onDismiss = { dialog = null })
        is DbDialog.DeleteObject -> ConfirmDialog(
            "Delete object?",
            "“${d.obj.name}” and its ${d.count} measurement${if (d.count == 1) "" else "s"} will be deleted.",
            "Delete",
            onConfirm = { actions.deleteObject(d.obj.id); dialog = null },
            onDismiss = { dialog = null },
        )
        is DbDialog.Move -> ObjectPickerDialog(
            "Move ${d.ids.size} to",
            active.objects,
            null,
            onPick = { actions.move(d.ids, it); dialog = null },
            onDismiss = { dialog = null },
        )
        is DbDialog.DeleteRecords -> ConfirmDialog(
            "Delete ${d.ids.size} measurement${if (d.ids.size == 1) "" else "s"}?",
            "They are removed from “${active.name}”, with their recordings.",
            "Delete",
            onConfirm = { actions.delete(d.ids); dialog = null },
            onDismiss = { dialog = null },
        )
    }
}

private sealed interface DbDialog {
    data object Switch : DbDialog
    data object NewDatabase : DbDialog
    data object RenameDatabase : DbDialog
    data object DeleteDatabase : DbDialog
    data object PickActiveObject : DbDialog
    data object AddObject : DbDialog
    data class EditObject(val obj: DbObject) : DbDialog
    data class DeleteObject(val obj: DbObject, val count: Int) : DbDialog
    data class Move(val ids: List<Long>) : DbDialog
    data class DeleteRecords(val ids: List<Long>) : DbDialog
}

private fun shareDatabase(context: Context, file: java.io.File, name: String) =
    shareExistingFile(context, file, "application/vnd.sqlite3", "Share “$name”")

@Composable
private fun DatabaseHeader(active: ActiveDatabase, onSwitch: () -> Unit, onRename: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainerHighest).padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(colors.primary), contentAlignment = Alignment.Center) {
            Icon(DatabaseIcon, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(active.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val n = active.records.size
            Text(
                "$n measurement${if (n == 1) "" else "s"} in ${active.objects.size} object${if (active.objects.size == 1) "" else "s"}",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
        FilledTonalButton(onClick = onSwitch, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Switch") }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Database actions") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text("Share file") }, onClick = { menu = false; onShare() })
                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

/** A database file the app could not open; it is kept until the user deletes it. */
@Composable
private fun UnreadableFile(file: UnreadableDatabase, actions: DatabaseActions) {
    val context = LocalContext.current
    var deleting by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(colors.errorContainer).padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
        Text("A database can't be opened", style = MaterialTheme.typography.titleSmall, color = colors.onErrorContainer)
        Text(
            "${file.reason} It is kept, last changed ${formatDateTime(file.modifiedMillis)}: ${file.fileName}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onErrorContainer,
        )
        Row {
            TextButton(onClick = { actions.exportUnreadable(file.fileName) { copy, name -> shareDatabase(context, copy, name) } }) { Text("Share file") }
            TextButton(onClick = { deleting = true }) { Text("Delete") }
        }
    }
    if (deleting) {
        ConfirmDialog(
            "Delete file?",
            "${file.fileName} will be removed from this phone with everything in it. Share the file first to keep a copy.",
            "Delete",
            onConfirm = { actions.deleteDatabase(file.fileName); deleting = false },
            onDismiss = { deleting = false },
        )
    }
}

/** No database could be opened, and no new one created. */
@Composable
private fun NoDatabase(problem: String, unreadable: List<UnreadableDatabase>, actions: DatabaseActions) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("No database is open", style = MaterialTheme.typography.titleMedium)
        Text(
            "Measurements can't be saved now. A new database could not be created: $problem",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = actions::retryDatabase) { Text("Try again") }
        for (file in unreadable) UnreadableFile(file, actions)
    }
}

@Composable
private fun SaveTargetLine(active: ActiveDatabase, onChange: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onChange).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("New measurements go to ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(active.activeObject?.name.orEmpty(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        InfoButton(WikiTopic.DATABASE)
    }
}

@Composable
private fun ObjectHeader(
    obj: DbObject,
    count: Int,
    saving: Boolean,
    canDelete: Boolean,
    onSaveHere: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSelectAll: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(obj.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text("  $count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (saving) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "saving here",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            if (obj.notes.isNotBlank()) Text(obj.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Object actions for ${obj.name}") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (!saving) DropdownMenuItem(text = { Text("Save new measurements here") }, onClick = { menu = false; onSaveHere() })
                if (count > 0) DropdownMenuItem(text = { Text("Tick all") }, onClick = { menu = false; onSelectAll() })
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onEdit() })
                if (canDelete) DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun RecordRow(info: RecordInfo, selected: Boolean, selecting: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.secondaryContainer else colors.surface)
            .combinedClickable(onClick = if (selecting) onToggle else onOpen, onLongClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Icon(typeIcon(info.type), contentDescription = info.type.label, tint = colors.primary, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp, end = 8.dp)) {
            Text(info.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${info.type.label} · ${formatDateTime(info.createdAtMillis)}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
            val s = summary(info)
            if (s.isNotEmpty()) Text(s, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SelectionBar(count: Int, onCompare: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit, onClear: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = "Clear selection") }
            Text("$count ticked", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onDelete) { Text("Delete") }
            TextButton(onClick = onMove) { Text("Move") }
            FilledTonalButton(onClick = onCompare) {
                Icon(CompareIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (count == 1) "View" else "Compare")
            }
        }
    }
}

@Composable
private fun DatabasesDialog(
    all: List<DatabaseSummary>,
    activeFile: String,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Databases") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                for (d in all) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onOpen(d.fileName) }.padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            if (d.fileName == activeFile) Icon(Icons.Filled.Check, contentDescription = "Open", tint = MaterialTheme.colorScheme.primary)
                        }
                        Column(Modifier.weight(1f).padding(start = 6.dp)) {
                            Text(d.name, fontWeight = if (d.fileName == activeFile) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${d.measurements} measurement${if (d.measurements == 1) "" else "s"} · ${formatDateTime(d.modifiedMillis)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onNew) { Text("New database") } },
        dismissButton = {
            Row {
                TextButton(onClick = onImport) { Text("Open file") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

/** The open database on the welcome page: name, size and where new measurements go. */
@Composable
fun DatabaseCard(active: ActiveDatabase?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(colors.primary), contentAlignment = Alignment.Center) {
            Icon(DatabaseIcon, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(active?.name ?: "Database", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (active == null) "Opening…" else "${active.records.size} measurements · saving to ${active.activeObject?.name.orEmpty()}",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
    }
}
