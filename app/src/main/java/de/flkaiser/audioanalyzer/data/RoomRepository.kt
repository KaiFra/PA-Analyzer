package de.flkaiser.audioanalyzer.data

import android.content.Context
import de.flkaiser.audioanalyzer.dsp.Attachment
import de.flkaiser.audioanalyzer.dsp.MeasurementFileException
import de.flkaiser.audioanalyzer.dsp.RoomRecords
import de.flkaiser.audioanalyzer.dsp.RoomSurvey

/** A saved room survey as listed for opening. */
data class SavedRoom(val id: String, val name: String, val createdAtMillis: Long, val points: Int)

/** The room surveys of the open database (see [MeasurementDatabases]); ids are the database ids as text. */
class RoomRepository(context: Context) {

    private val databases = MeasurementDatabases.get(context)

    fun list(state: DatabasesState = databases.state.value): List<SavedRoom> =
        state.active?.records.orEmpty().filter { it.type == RoomRecords.TYPE }.map { r ->
            SavedRoom(r.id.toString(), r.name, r.createdAtMillis, r.values.firstOrNull { it.key == "points" }?.value?.toInt() ?: 0)
        }

    suspend fun load(id: String): RoomSurvey = RoomRecords.survey(databases.load(key(id), listOf(Attachment.DATA)))

    /**
     * Writes [survey] under [id] of the open database, or as a new measurement of the active object if null; returns the id.
     * Fails if it was deleted meanwhile, or another database than [fileName] opened.
     */
    suspend fun save(survey: RoomSurvey, id: String?, fileName: String? = databases.state.value.active?.fileName): String {
        val record = RoomRecords.from(survey)
        val key = id?.toLongOrNull() ?: return databases.save(record).toString()
        databases.replace(key, record, fileName ?: throw MissingRecordException())
        return id
    }

    suspend fun delete(id: String) = databases.delete(listOf(key(id)))

    private fun key(id: String): Long = id.toLongOrNull() ?: throw MeasurementFileException("The survey is not in the open database.")
}
