package de.flkaiser.audioanalyzer.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.data.DatabasesState
import de.flkaiser.audioanalyzer.data.MeasurementDatabases
import de.flkaiser.audioanalyzer.data.MissingRecordException
import de.flkaiser.audioanalyzer.dsp.Attachment
import de.flkaiser.audioanalyzer.dsp.MeasurementRecord
import de.flkaiser.audioanalyzer.dsp.Quantity
import de.flkaiser.audioanalyzer.dsp.RecordComparison
import de.flkaiser.audioanalyzer.dsp.RecordCsv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** A measurement opened on the record page. */
class OpenRecord(val id: Long, val record: MeasurementRecord) {
    /** Curves of the record page: the shown quantity, and curves switched off by the user. */
    val quantities: List<Quantity> = RecordComparison.quantities(listOf(record))
}

/** Measurements compared on the comparison page, in the order they were picked. */
data class ComparisonState(
    val ids: List<Long>,
    val records: List<MeasurementRecord>,
    val quantity: Quantity?,
    /** Shown curves as [RecordComparison.curveId]. */
    val visible: Set<String>,
    /** Shift level curves to the first measurement's mid-band level (different positions or references). */
    val alignLevels: Boolean = false,
) {
    val quantities: List<Quantity> get() = RecordComparison.quantities(records)
}

data class DatabaseUiState(
    val databases: DatabasesState = DatabasesState(),
    /** Ticked measurements on the database page, in the order they were ticked. */
    val selection: List<Long> = emptyList(),
    val record: OpenRecord? = null,
    /** The record page shows this quantity. */
    val recordQuantity: Quantity? = null,
    /** Curves of the record page the user switched off, by key. */
    val recordHidden: Set<String> = emptySet(),
    val comparison: ComparisonState? = null,
    val loading: Boolean = false,
)

/** What the database pages can ask for. Implemented by [DatabaseViewModel]; screenshot tests use a no-op. */
interface DatabaseActions {
    fun toggleSelection(id: Long)
    fun clearSelection()

    /** Loads a measurement for the record page. */
    fun openRecord(id: Long)
    fun selectRecordQuantity(quantity: Quantity)
    fun toggleRecordCurve(key: String)

    /** Loads measurements for the comparison page (at most [MAX_COMPARED]). */
    fun compare(ids: List<Long>)
    fun selectQuantity(quantity: Quantity)
    fun toggleCurve(id: String)
    fun alignLevels(align: Boolean)

    fun renameRecord(id: Long, name: String)
    fun setNotes(id: Long, notes: String)
    fun move(ids: List<Long>, objectId: Long)
    fun delete(ids: List<Long>)

    fun addObject(name: String)
    fun updateObject(id: Long, name: String, notes: String)
    fun deleteObject(id: Long)

    /** New measurements of every tool go to this object. */
    fun setActiveObject(id: Long)

    fun createDatabase(name: String)
    fun switchDatabase(fileName: String)
    fun renameDatabase(name: String)
    fun deleteDatabase(fileName: String)

    /** Tries again to open a database when none is open. */
    fun retryDatabase()
    fun importDatabase(uri: Uri)

    /** Copies the open database to a file for sharing and hands it to [share] with its name. */
    fun exportDatabase(share: (File, String) -> Unit)

    /** Copies a file that can't be opened (see [DatabasesState.unreadable]) for sharing. */
    fun exportUnreadable(fileName: String, share: (File, String) -> Unit)

    /** The open record as CSV (curves, values, setup) for sharing. */
    fun exportRecord(): ExportData?

    companion object {
        /** One colour per measurement: the measured blue and the six comparison colours. */
        const val MAX_COMPARED = 7
    }
}

class DatabaseViewModel(application: Application) : AndroidViewModel(application), DatabaseActions {
    private val databases = MeasurementDatabases.get(application)
    private val _state = MutableStateFlow(DatabaseUiState(databases = databases.state.value))
    val state: StateFlow<DatabaseUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            var fileName: String? = null
            databases.state.collect { db ->
                val switched = fileName != null && db.active?.fileName != fileName
                fileName = db.active?.fileName
                val ids = db.active?.records.orEmpty().map { it.id }.toSet()
                _state.update { s ->
                    if (switched) {
                        s.copy(databases = db, selection = emptyList(), record = null, comparison = null)
                    } else {
                        s.copy(
                            databases = db,
                            selection = s.selection.filter { it in ids },
                            record = s.record?.takeIf { it.id in ids },
                        )
                    }
                }
            }
        }
    }

    override fun toggleSelection(id: Long) = _state.update { s ->
        s.copy(selection = if (id in s.selection) s.selection - id else s.selection + id)
    }

    override fun clearSelection() = _state.update { it.copy(selection = emptyList()) }

    override fun openRecord(id: Long) = launch("Could not open the measurement") {
        _state.update { it.copy(loading = true) }
        // Raw data is only needed to open the measurement in its tool, which loads it itself.
        val record = databases.load(id, attachments = emptyList())
        val open = OpenRecord(id, record)
        _state.update { it.copy(record = open, recordQuantity = open.quantities.firstOrNull(), recordHidden = emptySet(), loading = false) }
    }

    override fun selectRecordQuantity(quantity: Quantity) = _state.update { it.copy(recordQuantity = quantity) }

    override fun toggleRecordCurve(key: String) = _state.update { s ->
        s.copy(recordHidden = if (key in s.recordHidden) s.recordHidden - key else s.recordHidden + key)
    }

    override fun compare(ids: List<Long>) = launch("Could not open the measurements") {
        val chosen = ids.distinct().take(DatabaseActions.MAX_COMPARED)
        if (chosen.isEmpty()) return@launch
        _state.update { it.copy(loading = true) }
        val records = chosen.map { databases.load(it, attachments = emptyList()) }
        val quantity = RecordComparison.quantities(records).firstOrNull()
        val mixed = records.map { it.type }.distinct().size > 1
        _state.update {
            it.copy(
                comparison = ComparisonState(
                    ids = chosen,
                    records = records,
                    quantity = quantity,
                    visible = quantity?.let { q -> RecordComparison.defaultCurves(records, q) }.orEmpty(),
                    // Different tools have different level references (dB SPL, transfer function around 0 dB).
                    alignLevels = mixed,
                ),
                loading = false,
            )
        }
        if (ids.distinct().size > chosen.size) AppMessages.show("At most ${DatabaseActions.MAX_COMPARED} measurements can be compared at once.")
    }

    override fun selectQuantity(quantity: Quantity) = _state.update { s ->
        val c = s.comparison ?: return@update s
        s.copy(comparison = c.copy(quantity = quantity, visible = RecordComparison.defaultCurves(c.records, quantity)))
    }

    override fun toggleCurve(id: String) = _state.update { s ->
        val c = s.comparison ?: return@update s
        s.copy(comparison = c.copy(visible = if (id in c.visible) c.visible - id else c.visible + id))
    }

    override fun alignLevels(align: Boolean) = _state.update { s -> s.copy(comparison = s.comparison?.copy(alignLevels = align)) }

    override fun renameRecord(id: Long, name: String) = launch("Could not rename the measurement") {
        val clean = name.trim().ifEmpty { return@launch }
        databases.rename(id, clean)
        _state.update { s ->
            s.copy(
                record = s.record?.let { if (it.id == id) OpenRecord(id, it.record.copy(name = clean)) else it },
                comparison = s.comparison?.let { c -> c.copy(records = c.records.mapIndexed { i, r -> if (c.ids[i] == id) r.copy(name = clean) else r }) },
            )
        }
    }

    override fun setNotes(id: Long, notes: String) = launch("Could not save the notes") {
        databases.setNotes(id, notes)
        _state.update { s -> s.copy(record = s.record?.let { if (it.id == id) OpenRecord(id, it.record.copy(notes = notes)) else it }) }
    }

    override fun move(ids: List<Long>, objectId: Long) = launch("Could not move the measurements") {
        databases.move(ids, objectId)
        _state.update { it.copy(selection = emptyList()) }
    }

    override fun delete(ids: List<Long>) = launch("Could not delete the measurements") {
        databases.delete(ids)
        _state.update { s ->
            s.copy(
                selection = s.selection - ids.toSet(),
                record = s.record?.takeIf { it.id !in ids },
                comparison = s.comparison?.let { c ->
                    val keep = c.ids.indices.filter { c.ids[it] !in ids }
                    if (keep.isEmpty()) null else c.copy(ids = keep.map { c.ids[it] }, records = keep.map { c.records[it] }, visible = emptySet())
                        .let { n -> n.copy(visible = n.quantity?.let { q -> RecordComparison.defaultCurves(n.records, q) }.orEmpty()) }
                },
            )
        }
        AppMessages.show(if (ids.size == 1) "Measurement deleted" else "${ids.size} measurements deleted")
    }

    override fun addObject(name: String) = launch("Could not add the object") {
        databases.addObject(name.trim().ifEmpty { return@launch })
    }

    override fun updateObject(id: Long, name: String, notes: String) = launch("Could not change the object") {
        databases.updateObject(id, name.trim().ifEmpty { return@launch }, notes)
    }

    override fun deleteObject(id: Long) = launch("Could not delete the object") {
        databases.deleteObject(id)
    }

    override fun setActiveObject(id: Long) = launch("Could not change the object") { databases.setActiveObject(id) }

    override fun createDatabase(name: String) = launch("Could not create the database") {
        databases.create(name.trim().ifEmpty { MeasurementDatabases.DEFAULT_NAME })
    }

    override fun switchDatabase(fileName: String) = launch("Could not open the database") { databases.switchTo(fileName) }

    override fun renameDatabase(name: String) = launch("Could not rename the database") {
        databases.renameDatabase(name.trim().ifEmpty { return@launch })
    }

    override fun deleteDatabase(fileName: String) = launch("Could not delete the database") { databases.deleteDatabase(fileName) }

    override fun retryDatabase() = launch("Could not open a database") { databases.retry() }

    override fun importDatabase(uri: Uri) = launch("Could not open the file") {
        val input = getApplication<Application>().contentResolver.openInputStream(uri) ?: throw java.io.IOException("The file could not be read.")
        databases.import(input)
        AppMessages.show("Opened “${databases.state.value.active?.name}”")
    }

    override fun exportDatabase(share: (File, String) -> Unit) = launch("Could not export the database") {
        val dir = emptyExportDir()
        val tmp = File(dir, "database.tmp")
        val name = databases.exportTo(tmp)
        val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]+"), "_").trim().ifEmpty { "measurements" }.take(80)
        val file = File(dir, "$safe.${de.flkaiser.audioanalyzer.data.MeasurementDatabase.EXTENSION}")
        tmp.renameTo(file)
        share(file, name)
    }

    override fun exportUnreadable(fileName: String, share: (File, String) -> Unit) = launch("Could not share the file") {
        val file = File(emptyExportDir(), fileName)
        databases.exportUnreadable(fileName, file)
        share(file, fileName)
    }

    private fun emptyExportDir(): File = File(getApplication<Application>().cacheDir, "exports").apply {
        mkdirs()
        listFiles()?.forEach { it.delete() }
    }

    override fun exportRecord(): ExportData? {
        val record = _state.value.record?.record ?: return null
        return ExportData(record.name, RecordCsv.write(record), wav = null)
    }

    /** Loads the raw data a tool needs to open the record (frequency response: data and recording). */
    suspend fun attachment(id: Long, name: String = Attachment.DATA): ByteArray? = databases.attachment(id, name)

    private fun launch(failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: MissingRecordException) {
                _state.update { it.copy(loading = false) }
                AppMessages.show("$failure: it was deleted.")
            } catch (e: Exception) {
                _state.update { it.copy(loading = false) }
                AppMessages.show("$failure: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }
}

/** For screenshot tests and previews. */
object NoDatabaseActions : DatabaseActions {
    override fun toggleSelection(id: Long) = Unit
    override fun clearSelection() = Unit
    override fun openRecord(id: Long) = Unit
    override fun selectRecordQuantity(quantity: Quantity) = Unit
    override fun toggleRecordCurve(key: String) = Unit
    override fun compare(ids: List<Long>) = Unit
    override fun selectQuantity(quantity: Quantity) = Unit
    override fun toggleCurve(id: String) = Unit
    override fun alignLevels(align: Boolean) = Unit
    override fun renameRecord(id: Long, name: String) = Unit
    override fun setNotes(id: Long, notes: String) = Unit
    override fun move(ids: List<Long>, objectId: Long) = Unit
    override fun delete(ids: List<Long>) = Unit
    override fun addObject(name: String) = Unit
    override fun updateObject(id: Long, name: String, notes: String) = Unit
    override fun deleteObject(id: Long) = Unit
    override fun setActiveObject(id: Long) = Unit
    override fun createDatabase(name: String) = Unit
    override fun switchDatabase(fileName: String) = Unit
    override fun renameDatabase(name: String) = Unit
    override fun deleteDatabase(fileName: String) = Unit
    override fun retryDatabase() = Unit
    override fun importDatabase(uri: Uri) = Unit
    override fun exportDatabase(share: (File, String) -> Unit) = Unit
    override fun exportUnreadable(fileName: String, share: (File, String) -> Unit) = Unit
    override fun exportRecord(): ExportData? = null
}
