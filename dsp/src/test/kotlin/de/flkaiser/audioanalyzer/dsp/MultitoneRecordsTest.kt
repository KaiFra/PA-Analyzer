package de.flkaiser.audioanalyzer.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MultitoneRecordsTest {

    private val result: MultitoneResult by lazy {
        val f = doubleArrayOf(100.0, 200.0, 400.0, 800.0)
        MultitoneResult(
            settings = MultitoneSettings(),
            frequencies = f,
            fundamentalDb = doubleArrayOf(-10.0, -9.0, -9.5, -10.0),
            distortionDb = doubleArrayOf(Double.NaN, -45.0, -50.0, Double.NaN),
            noiseDb = doubleArrayOf(Double.NaN, -90.0, -88.0, Double.NaN),
            spectrumHz = doubleArrayOf(150.0, 300.0),
            spectrumDb = doubleArrayOf(-70.0, -72.0),
            noiseSpectrumDb = doubleArrayOf(-110.0, -111.0),
            totalDistortionPercent = 1.2,
            noiseLimitPercent = 0.01,
            clockPpm = 23.4,
            crestFactorDb = 12.0,
            levelDbfs = -20.0,
            inputPeakDbfs = -12.0,
            warnings = listOf("Something to note."),
        )
    }

    @Test
    fun recordHasTheAgreedCurvesAndOpensAgain() {
        val wav = WavFile.write(FloatArray(10), 48_000)
        val record = MultitoneRecords.from(result, "Top L", 1_766_000_000_000L, wav)
        assertEquals(MeasurementType.MULTITONE, record.type)
        assertEquals(Quantity.LEVEL, record.curve("fundamental")?.quantity)
        assertTrue(record.curve("fundamental")!!.primary)
        assertEquals(Quantity.LEVEL, record.curve("distortion")?.quantity)
        assertEquals(Quantity.LEVEL, record.curve("noise")?.quantity)
        val rel = assertNotNull(record.curve("distortion_rel"))
        assertEquals(Quantity.DISTORTION, rel.quantity)
        assertTrue(rel.primary)
        assertEquals(-36.0, rel.y[1], 1e-9)
        assertEquals(CurveRoleId.DISTORTION, rel.role)
        assertEquals(1.2, record.value("total_distortion")!!.value, 1e-9)
        assertNotNull(record.attachment(Attachment.RECORDING))
        val back = MultitoneRecords.result(record)
        assertEquals(result.settings, back.settings)
        assertEquals(-45.0, back.distortionDb[1], 1e-9)
        assertEquals(result.warnings, back.warnings)
    }
}
