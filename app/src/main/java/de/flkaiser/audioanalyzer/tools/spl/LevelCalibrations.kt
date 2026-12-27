package de.flkaiser.audioanalyzer.tools.spl

import de.flkaiser.audioanalyzer.dsp.LevelCalibration
import de.flkaiser.audioanalyzer.tools.ToolPrefs

/**
 * The sound level calibrations, one per microphone and microphone processing
 * ([de.flkaiser.audioanalyzer.audio.AudioSetup.microphoneKey]): each has its own sensitivity.
 * Set in the sound level meter, also used by the stepped measurement.
 */
class LevelCalibrations(private val prefs: ToolPrefs) {

    /** The calibration of [microphone], or the uncalibrated default. */
    operator fun get(microphone: String): LevelCalibration {
        val offset = prefs.double(key(microphone), Double.NaN)
        return if (offset.isFinite()) LevelCalibration(offset, calibrated = true) else LevelCalibration()
    }

    operator fun set(microphone: String, calibration: LevelCalibration) = prefs.edit {
        if (calibration.calibrated) put(key(microphone), calibration.offsetDb) else remove(key(microphone))
    }

    private fun key(microphone: String) = "spl.offset:$microphone"
}
