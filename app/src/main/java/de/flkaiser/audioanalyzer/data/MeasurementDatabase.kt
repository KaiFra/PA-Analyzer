package de.flkaiser.audioanalyzer.data

import android.content.ContentValues
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.os.Build
import de.flkaiser.audioanalyzer.dsp.Attachment
import de.flkaiser.audioanalyzer.dsp.CurveData
import de.flkaiser.audioanalyzer.dsp.CurveRoleId
import de.flkaiser.audioanalyzer.dsp.MeasurementRecord
import de.flkaiser.audioanalyzer.dsp.MeasurementType
import de.flkaiser.audioanalyzer.dsp.Quantity
import de.flkaiser.audioanalyzer.dsp.ResultAxis
import de.flkaiser.audioanalyzer.dsp.ResultCurve
import de.flkaiser.audioanalyzer.dsp.ResultValue
import de.flkaiser.audioanalyzer.dsp.SetupEntry
import java.io.Closeable
import java.io.File
import java.io.IOException

/** What was measured: a speaker, a measuring position, a venue. Every measurement belongs to one. */
data class DbObject(val id: Long, val name: String, val notes: String, val createdAtMillis: Long)

/** A measurement as listed: everything but its curves and raw data. [values] are its results for the list and comparisons. */
class RecordInfo(
    val id: Long,
    val objectId: Long,
    val type: MeasurementType,
    val name: String,
    val createdAtMillis: Long,
    val notes: String,
    val values: List<ResultValue>,
    /** Raw data kept with it, e.g. [Attachment.RECORDING]. */
    val attachments: Set<String>,
)

class DatabaseFormatException(message: String) : IOException(message)

/** The measurement was deleted (e.g. on the database page while a tool still had it open). */
class MissingRecordException : IOException("The measurement no longer exists.")

/**
 * One measurement database: a single SQLite file holding objects and their measurements
 * (see [MeasurementRecord]). The file can be shared, opened on another phone, or read on a
 * computer with any SQLite tool; the layout is described in docs/DATABASE.md.
 *
 * Not thread-safe on its own; [MeasurementDatabases] serialises the calls.
 */
class MeasurementDatabase private constructor(val file: File, private val db: SQLiteDatabase) : Closeable {

    var name: String
        get() = info(KEY_NAME) ?: file.nameWithoutExtension
        set(value) = setInfo(KEY_NAME, value)

    val createdAtMillis: Long get() = info(KEY_CREATED)?.toLongOrNull() ?: file.lastModified()

    // ---- Objects ----

    fun objects(): List<DbObject> = db.rawQuery("SELECT id, name, notes, created FROM objects ORDER BY created, id", null).use { c ->
        c.list { DbObject(getLong(0), getString(1), getString(2), getLong(3)) }
    }

    fun addObject(name: String, createdAtMillis: Long = System.currentTimeMillis()): Long =
        db.insertOrThrow("objects", null, ContentValues().apply {
            put("name", name)
            put("notes", "")
            put("created", createdAtMillis)
        })

    fun updateObject(id: Long, name: String, notes: String) {
        db.update("objects", ContentValues().apply {
            put("name", name)
            put("notes", notes)
        }, "id = ?", arrayOf(id.toString()))
    }

    /** Deletes the object with all its measurements. */
    fun deleteObject(id: Long) = transaction {
        val ids = db.rawQuery("SELECT id FROM measurements WHERE object_id = ?", arrayOf(id.toString())).use { c -> c.list { getLong(0) } }
        for (m in ids) deleteRows(m)
        db.delete("objects", "id = ?", arrayOf(id.toString()))
    }

    // ---- Measurements ----

    /** All measurements, newest first. */
    fun records(): List<RecordInfo> {
        val values = HashMap<Long, MutableList<ResultValue>>()
        db.rawQuery("SELECT measurement_id, key, label, value, unit, text, decimals FROM result_values ORDER BY measurement_id, position", null).use { c ->
            while (c.moveToNext()) values.getOrPut(c.getLong(0)) { mutableListOf() } += c.readValue(1)
        }
        val attachments = HashMap<Long, MutableSet<String>>()
        db.rawQuery("SELECT DISTINCT measurement_id, name FROM attachments", null).use { c ->
            while (c.moveToNext()) attachments.getOrPut(c.getLong(0)) { mutableSetOf() } += c.getString(1)
        }
        return db.rawQuery("SELECT id, object_id, type, name, created, notes FROM measurements ORDER BY created DESC, id DESC", null).use { c ->
            c.list {
                val id = getLong(0)
                RecordInfo(id, getLong(1), MeasurementType.of(getString(2)), getString(3), getLong(4), getString(5), values[id].orEmpty(), attachments[id].orEmpty())
            }
        }
    }

    fun info(id: Long): RecordInfo? = records().firstOrNull { it.id == id }

    /** The whole measurement: setup, values, curves and the raw data named in [attachments] (null: all of it). */
    fun load(id: Long, attachments: Collection<String>? = null): MeasurementRecord {
        val arg = arrayOf(id.toString())
        val head = db.rawQuery("SELECT type, name, created, notes FROM measurements WHERE id = ?", arg).use { c ->
            if (!c.moveToFirst()) throw MissingRecordException()
            arrayOf(c.getString(0), c.getString(1), c.getLong(2).toString(), c.getString(3))
        }
        val setup = db.rawQuery("SELECT label, value FROM setup WHERE measurement_id = ? ORDER BY position", arg).use { c ->
            c.list { SetupEntry(getString(0), getString(1)) }
        }
        val values = db.rawQuery("SELECT key, label, value, unit, text, decimals FROM result_values WHERE measurement_id = ? ORDER BY position", arg).use { c ->
            c.list { readValue(0) }
        }
        val curves = db.rawQuery(
            "SELECT key, label, quantity, quantity_label, unit, axis, role, is_primary, x, y, step FROM curves WHERE measurement_id = ? ORDER BY position",
            arg,
        ).use { c ->
            c.list {
                ResultCurve(
                    key = getString(0),
                    label = getString(1),
                    quantity = Quantity.of(getString(2), getString(3), getString(4), ResultAxis.of(getString(5))),
                    x = CurveData.decode(getBlob(8)),
                    y = CurveData.decode(getBlob(9)),
                    role = CurveRoleId.entries.firstOrNull { it.name == getString(6) } ?: CurveRoleId.OTHER,
                    primary = getInt(7) != 0,
                    step = getInt(10),
                )
            }
        }
        val data = attachmentNames(id).filter { attachments == null || it in attachments }.map { Attachment(it, attachment(id, it)!!) }
        return MeasurementRecord(MeasurementType.of(head[0]), head[1], head[2].toLong(), setup, values, curves, data, head[3])
    }

    /** One piece of raw data of a measurement, null if it has none of that name. */
    fun attachment(id: Long, name: String): ByteArray? {
        val chunks = db.rawQuery(
            "SELECT data FROM attachments WHERE measurement_id = ? AND name = ? ORDER BY chunk",
            arrayOf(id.toString(), name),
        ).use { c -> c.list { getBlob(0) } }
        if (chunks.isEmpty()) return null
        val out = ByteArray(chunks.sumOf { it.size })
        var at = 0
        for (chunk in chunks) {
            chunk.copyInto(out, at)
            at += chunk.size
        }
        return out
    }

    private fun attachmentNames(id: Long): List<String> =
        db.rawQuery("SELECT DISTINCT name FROM attachments WHERE measurement_id = ? ORDER BY name", arrayOf(id.toString())).use { c -> c.list { getString(0) } }

    /** Stores a new measurement under [objectId] and returns its id. */
    fun insert(record: MeasurementRecord, objectId: Long): Long = transaction {
        val id = db.insertOrThrow("measurements", null, ContentValues().apply {
            put("object_id", objectId)
            put("type", record.type.id)
            put("name", record.name)
            put("notes", record.notes)
            put("created", record.createdAtMillis)
        })
        writeContent(id, record, replaceAttachments = true)
        id
    }

    /**
     * Replaces the results of measurement [id] (e.g. after analysing it again, or a room survey
     * that got a new point). Object and notes stay; attachments the new record doesn't bring stay too.
     */
    fun replace(id: Long, record: MeasurementRecord) = transaction {
        val updated = db.update("measurements", ContentValues().apply {
            put("type", record.type.id)
            put("name", record.name)
            put("created", record.createdAtMillis)
        }, "id = ?", arrayOf(id.toString()))
        if (updated == 0) throw MissingRecordException()
        for (table in listOf("setup", "result_values", "curves")) db.delete(table, "measurement_id = ?", arrayOf(id.toString()))
        writeContent(id, record, replaceAttachments = false)
    }

    fun rename(id: Long, name: String) = updateMeasurement(id, ContentValues().apply { put("name", name) })

    fun setNotes(id: Long, notes: String) = updateMeasurement(id, ContentValues().apply { put("notes", notes) })

    fun move(id: Long, objectId: Long) = updateMeasurement(id, ContentValues().apply { put("object_id", objectId) })

    fun delete(id: Long) = transaction { deleteRows(id) }

    override fun close() = db.close()

    private fun updateMeasurement(id: Long, values: ContentValues) {
        db.update("measurements", values, "id = ?", arrayOf(id.toString()))
    }

    private fun deleteRows(id: Long) {
        val arg = arrayOf(id.toString())
        for (table in listOf("setup", "result_values", "curves", "attachments")) db.delete(table, "measurement_id = ?", arg)
        db.delete("measurements", "id = ?", arg)
    }

    private fun writeContent(id: Long, record: MeasurementRecord, replaceAttachments: Boolean) {
        record.setup.forEachIndexed { i, s ->
            db.insertOrThrow("setup", null, ContentValues().apply {
                put("measurement_id", id)
                put("position", i)
                put("label", s.label)
                put("value", s.value)
            })
        }
        record.values.forEachIndexed { i, v ->
            db.insertOrThrow("result_values", null, ContentValues().apply {
                put("measurement_id", id)
                put("position", i)
                put("key", v.key)
                put("label", v.label)
                // SQLite stores NaN as NULL; read back as NaN.
                if (v.value.isFinite()) put("value", v.value) else putNull("value")
                put("unit", v.unit)
                if (v.text != null) put("text", v.text) else putNull("text")
                put("decimals", v.decimals)
            })
        }
        record.curves.forEachIndexed { i, c ->
            db.insertOrThrow("curves", null, ContentValues().apply {
                put("measurement_id", id)
                put("position", i)
                put("key", c.key)
                put("label", c.label)
                put("quantity", c.quantity.id)
                put("quantity_label", c.quantity.label)
                put("unit", c.quantity.unit)
                put("axis", c.quantity.axis.id)
                put("role", c.role.name)
                put("is_primary", if (c.primary) 1 else 0)
                put("step", c.step)
                put("x", CurveData.encode(c.x))
                put("y", CurveData.encode(c.y))
            })
        }
        if (replaceAttachments) db.delete("attachments", "measurement_id = ?", arrayOf(id.toString()))
        for (a in record.attachments) {
            db.delete("attachments", "measurement_id = ? AND name = ?", arrayOf(id.toString(), a.name))
            // Android reads rows through a 2 MB window, so large recordings are stored in pieces.
            var chunk = 0
            var from = 0
            do {
                val to = minOf(from + CHUNK_BYTES, a.bytes.size)
                db.insertOrThrow("attachments", null, ContentValues().apply {
                    put("measurement_id", id)
                    put("name", a.name)
                    put("chunk", chunk++)
                    put("data", a.bytes.copyOfRange(from, to))
                })
                from = to
            } while (from < a.bytes.size)
        }
    }

    private fun info(key: String): String? =
        db.rawQuery("SELECT value FROM info WHERE key = ?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun setInfo(key: String, value: String) {
        db.insertWithOnConflict("info", null, ContentValues().apply {
            put("key", key)
            put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private inline fun <T> transaction(block: () -> T): T {
        db.beginTransaction()
        try {
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        /** "AADB" in the SQLite header: marks the file as an Audio Analyzer database. */
        const val APPLICATION_ID = 0x41414442
        const val SCHEMA_VERSION = 1
        const val EXTENSION = "aadb"
        private const val CHUNK_BYTES = 512 * 1024
        private const val KEY_NAME = "name"
        private const val KEY_CREATED = "created"

        private val SCHEMA = listOf(
            "CREATE TABLE info (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
            "CREATE TABLE objects (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '', created INTEGER NOT NULL)",
            """CREATE TABLE measurements (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                object_id INTEGER NOT NULL REFERENCES objects(id),
                type TEXT NOT NULL,
                name TEXT NOT NULL,
                notes TEXT NOT NULL DEFAULT '',
                created INTEGER NOT NULL)""",
            "CREATE INDEX measurements_object ON measurements(object_id)",
            """CREATE TABLE setup (
                measurement_id INTEGER NOT NULL REFERENCES measurements(id),
                position INTEGER NOT NULL, label TEXT NOT NULL, value TEXT NOT NULL,
                PRIMARY KEY (measurement_id, position))""",
            """CREATE TABLE result_values (
                measurement_id INTEGER NOT NULL REFERENCES measurements(id),
                position INTEGER NOT NULL, key TEXT NOT NULL, label TEXT NOT NULL,
                value REAL, unit TEXT NOT NULL, text TEXT, decimals INTEGER NOT NULL,
                PRIMARY KEY (measurement_id, position))""",
            """CREATE TABLE curves (
                measurement_id INTEGER NOT NULL REFERENCES measurements(id),
                position INTEGER NOT NULL, key TEXT NOT NULL, label TEXT NOT NULL,
                quantity TEXT NOT NULL, quantity_label TEXT NOT NULL, unit TEXT NOT NULL, axis TEXT NOT NULL,
                role TEXT NOT NULL, is_primary INTEGER NOT NULL, step INTEGER NOT NULL DEFAULT 0, x BLOB NOT NULL, y BLOB NOT NULL,
                PRIMARY KEY (measurement_id, position))""",
            """CREATE TABLE attachments (
                measurement_id INTEGER NOT NULL REFERENCES measurements(id),
                name TEXT NOT NULL, chunk INTEGER NOT NULL, data BLOB NOT NULL,
                PRIMARY KEY (measurement_id, name, chunk))""",
        )

        /**
         * What Android does with a damaged file is to delete it, and everything in it. This keeps the file:
         * the failing call reports the damage, and a computer may still save what is left.
         */
        private val keepDamagedFile = DatabaseErrorHandler { }

        /**
         * One file holds everything: without a write-ahead log beside it, a copy of the file is complete.
         * Android 9 switches the log on unless told otherwise; older versions don't.
         */
        private fun openSqlite(file: File, flags: Int): SQLiteDatabase =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val params = SQLiteDatabase.OpenParams.Builder().setOpenFlags(flags).setErrorHandler(keepDamagedFile).setJournalMode("TRUNCATE")
                SQLiteDatabase.openDatabase(file, params.build())
            } else {
                SQLiteDatabase.openDatabase(file.path, null, flags, keepDamagedFile)
            }

        /** Says in words for the user why a file can't be used. Only a damaged one is called damaged: the others may be fine. */
        fun explain(e: Exception): Exception = when {
            e !is SQLiteException -> e
            generateSequence<Throwable>(e) { it.cause }.any { it is SQLiteDatabaseCorruptException } -> DatabaseFormatException(DAMAGED)
            generateSequence<Throwable>(e) { it.cause }.any { it is SQLiteFullException } -> DatabaseFormatException("The phone's storage is full.")
            else -> DatabaseFormatException("The file could not be read (${e.message}).")
        }

        private const val DAMAGED = "The file is damaged."

        /** Creates a new database file named [name], with one object to save into. */
        fun create(file: File, name: String, firstObject: String, nowMillis: Long = System.currentTimeMillis()): MeasurementDatabase {
            require(!file.exists()) { "${file.name} exists already" }
            file.parentFile?.mkdirs()
            val db = try {
                openSqlite(file, SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.OPEN_READWRITE)
            } catch (e: SQLiteException) {
                // An empty file may be left (storage full).
                SQLiteDatabase.deleteDatabase(file)
                throw explain(e)
            }
            try {
                db.beginTransaction()
                try {
                    for (sql in SCHEMA) db.execSQL(sql)
                    db.execSQL("PRAGMA application_id = $APPLICATION_ID")
                    db.version = SCHEMA_VERSION
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                return MeasurementDatabase(file, db).apply {
                    setInfo(KEY_NAME, name)
                    setInfo(KEY_CREATED, nowMillis.toString())
                    addObject(firstObject, nowMillis)
                }
            } catch (e: Exception) {
                db.close()
                SQLiteDatabase.deleteDatabase(file)
                throw explain(e)
            }
        }

        /**
         * Opens an existing database file; fails for files that aren't one (or were written by a newer version).
         * [check] reads the whole file and fails if a part of it is damaged, which takes a moment for a large one.
         */
        fun open(file: File, check: Boolean = false): MeasurementDatabase {
            if (!looksLikeSqlite(file)) throw DatabaseFormatException("Not a measurement database.")
            val db = try {
                openSqlite(file, SQLiteDatabase.OPEN_READWRITE)
            } catch (e: SQLiteException) {
                throw explain(e)
            }
            try {
                val appId = db.rawQuery("PRAGMA application_id", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                if (appId != APPLICATION_ID) throw DatabaseFormatException("Not an Audio Analyzer measurement database.")
                if (db.version > SCHEMA_VERSION) throw DatabaseFormatException("The database was written by a newer version of the app.")
                if (check && db.rawQuery("PRAGMA quick_check(1)", null).use { c -> if (c.moveToFirst()) c.getString(0) else "" } != "ok") {
                    throw DatabaseFormatException(DAMAGED)
                }
            } catch (e: Exception) {
                db.close()
                throw explain(e)
            }
            return MeasurementDatabase(file, db)
        }

        /** True if [file] starts with the SQLite header. */
        fun looksLikeSqlite(file: File): Boolean = file.isFile && file.length() >= 100 &&
            file.inputStream().use { input -> ByteArray(16).also { input.read(it) } }.contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII))

        private fun Cursor.readValue(from: Int) = ResultValue(
            key = getString(from),
            label = getString(from + 1),
            value = if (isNull(from + 2)) Double.NaN else getDouble(from + 2),
            unit = getString(from + 3),
            text = if (isNull(from + 4)) null else getString(from + 4),
            decimals = getInt(from + 5),
        )

        private inline fun <T> Cursor.list(read: Cursor.() -> T): List<T> {
            val out = ArrayList<T>(count.coerceAtLeast(0))
            while (moveToNext()) out += read()
            return out
        }
    }
}
