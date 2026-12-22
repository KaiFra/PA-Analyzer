package de.flkaiser.audioanalyzer.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
import de.flkaiser.audioanalyzer.dsp.FrequencyResponseRecords
import de.flkaiser.audioanalyzer.dsp.MeasurementDocument
import de.flkaiser.audioanalyzer.dsp.MeasurementFile
import de.flkaiser.audioanalyzer.dsp.MeasurementRecord
import de.flkaiser.audioanalyzer.dsp.RoomRecords
import de.flkaiser.audioanalyzer.dsp.RoomSurveyFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** Where a save dialog puts a measurement: an existing object, or a new one named [newObjectName]. */
data class SaveTarget(val objectId: Long?, val newObjectName: String? = null) {
    companion object {
        /** The database's active object. */
        val ACTIVE = SaveTarget(null)
    }
}

/** A database file as listed for switching. */
data class DatabaseSummary(val fileName: String, val name: String, val measurements: Int, val modifiedMillis: Long)

/** The open database: its objects and measurements, and the object new measurements go to. */
data class ActiveDatabase(
    val fileName: String,
    val name: String,
    val objects: List<DbObject>,
    val records: List<RecordInfo>,
    val activeObjectId: Long,
) {
    val activeObject: DbObject? get() = objects.firstOrNull { it.id == activeObjectId } ?: objects.firstOrNull()

    fun objectName(id: Long): String = objects.firstOrNull { it.id == id }?.name.orEmpty()
}

data class DatabasesState(
    /** Null until the databases are ready (the first start also takes over older measurements). */
    val active: ActiveDatabase? = null,
    val all: List<DatabaseSummary> = emptyList(),
)

/**
 * All measurement databases of the app and the one that is open. Every tool saves into the open
 * database, under the object chosen in the save dialog. One instance per process ([get]).
 *
 * On the first start, measurements and room surveys of earlier versions (single CSV and WAV files)
 * are copied into a database "My measurements"; the old files are left in place.
 */
class MeasurementDatabases private constructor(private val context: Context, private val dir: File) {

    private val prefs = context.getSharedPreferences("databases", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ready = CompletableDeferred<Unit>()
    private var open: MeasurementDatabase? = null

    private val _state = MutableStateFlow(DatabasesState())
    val state: StateFlow<DatabasesState> = _state.asStateFlow()

    init {
        scope.launch {
            lock.withLock {
                try {
                    startUp()
                } finally {
                    ready.complete(Unit)
                }
            }
        }
    }

    /** The state once the databases are open (the first start also takes over older measurements). */
    suspend fun awaitReady(): DatabasesState {
        ready.await()
        return state.value
    }

    // ---- Measurements ----

    /** Saves a measurement under [objectId] (null: the active object) in the open database; returns its id. */
    suspend fun save(record: MeasurementRecord, objectId: Long? = null): Long = write {
        val target = objectId?.takeIf { id -> it.objects().any { o -> o.id == id } } ?: activeObjectId(it)
        it.insert(record, target)
    }

    /** Saves a measurement into [target], creating the object if it is a new one; returns the id and the object's name. */
    suspend fun save(record: MeasurementRecord, target: SaveTarget): Pair<Long, String> {
        val newName = target.newObjectName?.trim()?.takeIf { it.isNotEmpty() }
        val objectId = newName?.let { addObject(it) } ?: target.objectId
        val id = save(record, objectId)
        val active = state.value.active
        val objectName = active?.records?.firstOrNull { it.id == id }?.let { active.objectName(it.objectId) }.orEmpty()
        return id to objectName
    }

    /** Replaces the results of a saved measurement (object, notes and other raw data stay). */
    suspend fun replace(id: Long, record: MeasurementRecord) = write { it.replace(id, record) }

    suspend fun load(id: Long, attachments: Collection<String>? = null): MeasurementRecord = read { it.load(id, attachments) }

    suspend fun attachment(id: Long, name: String): ByteArray? = read { it.attachment(id, name) }

    suspend fun rename(id: Long, name: String) = write { it.rename(id, name) }

    suspend fun setNotes(id: Long, notes: String) = write { it.setNotes(id, notes) }

    suspend fun move(ids: Collection<Long>, objectId: Long) = write { db -> ids.forEach { db.move(it, objectId) } }

    suspend fun delete(ids: Collection<Long>) = write { db -> ids.forEach { db.delete(it) } }

    // ---- Objects ----

    /** Adds an object and makes it the one new measurements go to; returns its id. */
    suspend fun addObject(name: String): Long = write { db ->
        db.addObject(name).also { setActiveObjectPref(db, it) }
    }

    suspend fun updateObject(id: Long, name: String, notes: String) = write { it.updateObject(id, name, notes) }

    /** Deletes an object with its measurements; the last object can't be deleted. */
    suspend fun deleteObject(id: Long) = write { db ->
        if (db.objects().size > 1) db.deleteObject(id)
    }

    suspend fun setActiveObject(id: Long) = write { setActiveObjectPref(it, id) }

    // ---- Databases ----

    /** Creates a new, empty database and opens it. */
    suspend fun create(name: String) = manage {
        openFile(MeasurementDatabase.create(newFile(), name, FIRST_OBJECT))
    }

    suspend fun switchTo(fileName: String) = manage {
        if (fileName != open?.file?.name) openFile(MeasurementDatabase.open(fileIn(fileName)))
    }

    suspend fun renameDatabase(name: String) = write { it.name = name }

    /** Deletes a database file; if it was open, another one is opened (or a new one created). */
    suspend fun deleteDatabase(fileName: String) = manage {
        val file = fileIn(fileName)
        if (open?.file == file) {
            open?.close()
            open = null
        }
        file.delete()
        File(file.path + "-journal").delete()
        if (open == null) openFallback()
    }

    /** Copies a database file (e.g. shared from another phone) into the app and opens it. */
    suspend fun import(input: InputStream) = manage {
        val target = newFile()
        val tmp = File(dir, target.name + ".tmp")
        try {
            input.use { src -> tmp.outputStream().use { src.copyTo(it) } }
            MeasurementDatabase.open(tmp).close()
            if (!tmp.renameTo(target)) throw java.io.IOException("Could not store the database.")
        } finally {
            tmp.delete()
        }
        openFile(MeasurementDatabase.open(target))
    }

    /** Copies the open database to [target] (for sharing); returns its name. */
    suspend fun exportTo(target: File): String = read { db ->
        db.file.copyTo(target, overwrite = true)
        db.name
    }

    // ---- Internals ----

    private suspend fun <T> read(block: (MeasurementDatabase) -> T): T {
        ready.await()
        return lock.withLock { withContext(Dispatchers.IO) { block(current()) } }
    }

    /** A change inside the open database; the state is refreshed afterwards. */
    private suspend fun <T> write(block: (MeasurementDatabase) -> T): T {
        ready.await()
        return lock.withLock {
            withContext(Dispatchers.IO) {
                val db = current()
                block(db).also { publish(db) }
            }
        }
    }

    /** A change of the set of databases or of the open one. */
    private suspend fun manage(block: () -> Unit) {
        ready.await()
        lock.withLock { withContext(Dispatchers.IO) { block() } }
    }

    private fun current(): MeasurementDatabase = open ?: run {
        openFallback()
        open ?: throw DatabaseFormatException("No database is open.")
    }

    private fun startUp() {
        dir.mkdirs()
        val migrate = !prefs.getBoolean(KEY_MIGRATED, false)
        val last = prefs.getString(KEY_ACTIVE, null)?.let { fileIn(it) }?.takeIf { it.isFile }
        val opened = last?.let { runCatching { MeasurementDatabase.open(it) }.getOrNull() }
        if (opened != null) openFile(opened) else openFallback()
        if (migrate) {
            open?.let { db ->
                runCatching { migrateOldFiles(db) }
                publish(db)
            }
            prefs.edit { putBoolean(KEY_MIGRATED, true) }
        }
    }

    /** Opens the newest database that can be opened, or creates "My measurements". */
    private fun openFallback() {
        val candidates = databaseFiles().sortedByDescending { it.lastModified() }
        for (file in candidates) {
            val db = runCatching { MeasurementDatabase.open(file) }.getOrNull() ?: continue
            openFile(db)
            return
        }
        openFile(MeasurementDatabase.create(newFile(), DEFAULT_NAME, FIRST_OBJECT))
    }

    private fun openFile(db: MeasurementDatabase) {
        if (open !== db) open?.close()
        open = db
        prefs.edit { putString(KEY_ACTIVE, db.file.name) }
        publish(db)
    }

    private fun publish(db: MeasurementDatabase) {
        val active = ActiveDatabase(db.file.name, db.name, db.objects(), db.records(), activeObjectId(db))
        _state.value = DatabasesState(active, summaries(db, active))
    }

    private fun summaries(openDb: MeasurementDatabase, active: ActiveDatabase): List<DatabaseSummary> =
        databaseFiles().mapNotNull { file ->
            if (file == openDb.file) {
                DatabaseSummary(file.name, active.name, active.records.size, file.lastModified())
            } else {
                runCatching {
                    MeasurementDatabase.open(file).use { DatabaseSummary(file.name, it.name, it.records().size, file.lastModified()) }
                }.getOrNull()
            }
        }.sortedBy { it.name.lowercase() }

    private fun activeObjectId(db: MeasurementDatabase): Long {
        val objects = db.objects()
        val saved = prefs.getLong(KEY_OBJECT + db.file.name, -1)
        return objects.firstOrNull { it.id == saved }?.id ?: objects.firstOrNull()?.id ?: db.addObject(FIRST_OBJECT)
    }

    private fun setActiveObjectPref(db: MeasurementDatabase, id: Long) {
        prefs.edit { putLong(KEY_OBJECT + db.file.name, id) }
    }

    private fun databaseFiles(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".${MeasurementDatabase.EXTENSION}") }.orEmpty().toList()

    private fun newFile(): File {
        val millis = System.currentTimeMillis()
        var n = 0
        while (true) {
            val file = File(dir, "db-$millis${if (n == 0) "" else "-$n"}.${MeasurementDatabase.EXTENSION}")
            if (!file.exists()) return file
            n++
        }
    }

    private fun fileIn(name: String): File {
        require(name.endsWith(".${MeasurementDatabase.EXTENSION}") && '/' !in name && '\\' !in name) { "Invalid database name" }
        return File(dir, name)
    }

    /** Copies the measurements and room surveys of versions before databases into [db], under one object. */
    private fun migrateOldFiles(db: MeasurementDatabase) {
        val measurements = File(context.filesDir, "measurements").listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty()
        val rooms = File(context.filesDir, "rooms").listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty()
        if (measurements.isEmpty() && rooms.isEmpty()) return
        val objectId = db.addObject(EARLIER_OBJECT)
        for (file in measurements.sortedBy { it.name }) {
            runCatching {
                val doc = MeasurementFile.read(file.readText())
                val wav = File(file.parentFile, file.nameWithoutExtension + ".wav").takeIf { it.isFile }?.readBytes()
                val named = MeasurementDocument(doc.name.ifBlank { file.nameWithoutExtension }, doc.createdAtMillis.takeIf { it > 0 } ?: file.lastModified(), doc.result)
                db.insert(FrequencyResponseRecords.from(named, wav), objectId)
            }
        }
        for (file in rooms.sortedBy { it.name }) {
            runCatching { db.insert(RoomRecords.from(RoomSurveyFile.read(file.readText())), objectId) }
        }
        setActiveObjectPref(db, objectId)
    }

    companion object {
        const val DEFAULT_NAME = "My measurements"
        const val FIRST_OBJECT = "General"
        const val EARLIER_OBJECT = "Earlier measurements"
        private const val KEY_ACTIVE = "active"
        private const val KEY_MIGRATED = "migrated"
        private const val KEY_OBJECT = "object."

        // Holds only the application context, which lives as long as the process.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: MeasurementDatabases? = null

        /** The app's databases. (A new application, as in each Robolectric test, gets a new instance.) */
        fun get(context: Context): MeasurementDatabases {
            val app = context.applicationContext
            instance?.takeIf { it.context === app }?.let { return it }
            return synchronized(this) {
                instance?.takeIf { it.context === app }
                    ?: MeasurementDatabases(app, File(app.filesDir, "measurement-databases")).also { instance = it }
            }
        }

        /** A separate instance on [dir] (tests). */
        internal fun forTest(context: Context, dir: File) = MeasurementDatabases(context, dir)
    }
}
