package de.flkaiser.paanalyzer.data

import android.content.Context
import de.flkaiser.paanalyzer.dsp.MeasurementRecord
import de.flkaiser.paanalyzer.ui.AppMessages

/** Saves a tool's result into the open database and tells the user where it went (snackbar). */
suspend fun saveToolRecord(context: Context, record: MeasurementRecord, target: SaveTarget) {
    try {
        val (_, objectName) = MeasurementDatabases.get(context).save(record, target)
        AppMessages.show("Saved “${record.name}” in $objectName")
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        AppMessages.show("Could not save: ${e.message ?: e.javaClass.simpleName}")
    }
}
