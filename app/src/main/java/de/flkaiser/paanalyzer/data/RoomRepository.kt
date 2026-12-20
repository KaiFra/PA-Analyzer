package de.flkaiser.paanalyzer.data

import android.content.Context
import de.flkaiser.paanalyzer.dsp.RoomSurvey
import de.flkaiser.paanalyzer.dsp.RoomSurveyFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A saved room survey as listed for opening. */
data class SavedRoom(val id: String, val name: String, val createdAtMillis: Long, val points: Int)

/** Stores room surveys as CSV files (see [RoomSurveyFile]) in the app's private storage. */
class RoomRepository(context: Context) {

    private val dir = File(context.filesDir, "rooms").apply { mkdirs() }

    suspend fun list(): List<SavedRoom> = withContext(Dispatchers.IO) {
        dir.listFiles { f -> f.isFile && f.name.endsWith(EXTENSION) }.orEmpty()
            .mapNotNull { file ->
                runCatching {
                    val survey = RoomSurveyFile.read(file.readText())
                    SavedRoom(file.name, survey.name, survey.createdAtMillis, survey.points.size)
                }.getOrNull()
            }
            .sortedByDescending { it.createdAtMillis }
    }

    suspend fun load(id: String): RoomSurvey = withContext(Dispatchers.IO) { RoomSurveyFile.read(file(id).readText()) }

    /** Writes [survey] under [id], or under a new id if null; returns the id. */
    suspend fun save(survey: RoomSurvey, id: String?): String = withContext(Dispatchers.IO) {
        val target = id ?: newId(survey.createdAtMillis)
        val tmp = File(dir, "$target.tmp")
        tmp.writeText(RoomSurveyFile.write(survey))
        val file = file(target)
        file.delete()
        tmp.renameTo(file)
        target
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) { file(id).delete() }

    private fun newId(millis: Long): String {
        var n = 0
        while (true) {
            val id = "room-$millis${if (n == 0) "" else "-$n"}$EXTENSION"
            if (!File(dir, id).exists()) return id
            n++
        }
    }

    private fun file(id: String): File {
        require(id.endsWith(EXTENSION) && '/' !in id && '\\' !in id) { "Invalid room id" }
        return File(dir, id)
    }

    private companion object {
        const val EXTENSION = ".csv"
    }
}
