package de.flkaiser.audioanalyzer.data

import android.content.Context
import de.flkaiser.audioanalyzer.dsp.Attachment
import de.flkaiser.audioanalyzer.dsp.FrequencyResponseRecords
import de.flkaiser.audioanalyzer.dsp.MeasurementDocument
import de.flkaiser.audioanalyzer.dsp.MeasurementFile
import de.flkaiser.audioanalyzer.dsp.MeasurementFileException
import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.dsp.WavFile

/** A saved frequency response measurement as listed in the library; [objectName] is the database object it belongs to. */
data class SavedEntry(val id: String, val name: String, val createdAtMillis: Long, val objectName: String = "")

/**
 * The frequency response measurements of the open database (see [MeasurementDatabases]), each
 * with its raw recording as WAV, so the analysis can be repeated with other settings later.
 * Ids are the database ids as text.
 */
class MeasurementRepository(context: Context) {

    private val databases = MeasurementDatabases.get(context)

    fun list(state: DatabasesState = databases.state.value): List<SavedEntry> {
        val active = state.active ?: return emptyList()
        return active.records.filter { it.type == FrequencyResponseRecords.TYPE }
            .map { SavedEntry(it.id.toString(), it.name, it.createdAtMillis, active.objectName(it.objectId)) }
    }

    /** Saves a new measurement under [objectId] (null: the database's active object). */
    suspend fun save(
        result: MeasurementResult,
        name: String,
        createdAtMillis: Long = System.currentTimeMillis(),
        recording: FloatArray? = null,
        objectId: Long? = null,
    ): SavedEntry {
        val wav = recording?.let { WavFile.write(it, result.settings.sampleRate) }
        val id = databases.save(FrequencyResponseRecords.from(MeasurementDocument(name, createdAtMillis, result), wav), objectId)
        return SavedEntry(id.toString(), name, createdAtMillis)
    }

    /** Replaces the stored analysis in the database [fileName] (e.g. after changing analysis settings); the recording stays. */
    suspend fun update(id: String, doc: MeasurementDocument, fileName: String) = databases.replace(key(id), FrequencyResponseRecords.from(doc), fileName)

    /** The raw recording of a saved measurement, or null for measurements saved without one. */
    suspend fun loadRecording(id: String): FloatArray? = databases.attachment(key(id), Attachment.RECORDING)?.let { WavFile.read(it).samples }

    suspend fun load(id: String): MeasurementDocument = FrequencyResponseRecords.document(databases.load(key(id), listOf(Attachment.DATA)))

    suspend fun rename(id: String, name: String): SavedEntry {
        databases.rename(key(id), name)
        val doc = load(id)
        return SavedEntry(id, doc.name, doc.createdAtMillis)
    }

    suspend fun delete(id: String) = databases.delete(listOf(key(id)))

    /**
     * Imports a measurement file (e.g. one shared from another phone), optionally with its
     * recording, into the active object and returns the stored copy.
     */
    suspend fun import(text: String, fallbackName: String, wav: ByteArray? = null): Pair<SavedEntry, MeasurementDocument> {
        val doc = MeasurementFile.read(text)
        val created = doc.createdAtMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
        val stored = MeasurementDocument(doc.name.ifBlank { fallbackName }, created, doc.result)
        if (wav != null) {
            val audio = WavFile.read(wav)
            if (audio.sampleRate != doc.result.settings.sampleRate) {
                throw MeasurementFileException("The recording's sample rate (${audio.sampleRate} Hz) does not match the measurement.")
            }
        }
        val id = databases.save(FrequencyResponseRecords.from(stored, wav))
        return SavedEntry(id.toString(), stored.name, created) to stored
    }

    /** The CSV text of a measurement, for sharing. */
    fun export(doc: MeasurementDocument): String = MeasurementFile.write(doc)

    private fun key(id: String): Long = id.toLongOrNull() ?: throw MeasurementFileException("The measurement is not in the open database.")
}
