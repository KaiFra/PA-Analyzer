package de.flkaiser.audioanalyzer

import de.flkaiser.audioanalyzer.data.ImportFile
import de.flkaiser.audioanalyzer.data.ImportPlan
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportPlanTest {
    private fun plan(vararg names: String) = ImportPlan(names.map { ImportFile(it, it, isWav = it.endsWith("wav", ignoreCase = true)) })
    private fun pairs(plan: ImportPlan<String>) = plan.measurements.map { it.csv.name to it.wav?.name }

    @Test
    fun everyCsvGetsTheRecordingOfItsName() {
        val plan = plan("B.wav", "A.csv", "Top left, v1.2.csv", "a.WAV", "B.csv", "C.wav")
        assertEquals(listOf("A.csv" to "a.WAV", "Top left, v1.2.csv" to null, "B.csv" to "B.wav"), pairs(plan))
        assertEquals(listOf("C.wav (no CSV file of this name)"), plan.leftOut.map { it.toString() })
    }

    @Test
    fun aRecordingThatCouldBelongToTwoMeasurementsIsNotTaken() {
        // From two folders: nothing tells whose recording it is.
        val twoCsv = plan("A.csv", "A.csv", "A.wav")
        assertEquals(listOf("A.csv" to null, "A.csv" to null), pairs(twoCsv))
        assertEquals(listOf("A.wav (several files of this name)"), twoCsv.leftOut.map { it.toString() })
        val twoWav = plan("A.csv", "A.wav", "a.wav", "A.wav")
        assertEquals(listOf("A.csv" to null), pairs(twoWav))
        assertEquals(3, twoWav.leftOut.size)
        // Providers without file names.
        assertEquals(listOf("" to null), pairs(ImportPlan(listOf(ImportFile("1", "", false), ImportFile("2", "", true)))))
    }

    @Test
    fun theSameSpellingComesFirst() {
        assertEquals(listOf("top.csv" to "top.wav", "Top.csv" to "Top.wav"), pairs(plan("top.csv", "Top.csv", "Top.wav", "top.wav")))
        assertEquals(listOf("top.csv" to null, "Top.csv" to "Top.wav"), pairs(plan("top.csv", "Top.csv", "Top.wav")))
    }

    @Test
    fun aSingleRecordingOfAnotherNameIsNotTaken() {
        val plan = plan("A.csv", "B.wav")
        assertEquals(listOf("A.csv" to null), pairs(plan))
        assertEquals(listOf("B.wav"), plan.leftOut.map { it.name })
    }
}
