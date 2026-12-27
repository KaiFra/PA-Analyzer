package de.flkaiser.audioanalyzer.ui

import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.dsp.MicCalibration

/** A way to correct the microphone when a recording is analysed again; null [calibration] is none. */
data class CalibrationOption(val calibration: MicCalibration?, val label: String)

/**
 * The microphone calibrations a recording can be analysed again with. The one it was measured with
 * is stored with it and stays the choice, whatever is loaded in the settings by now.
 *
 * Earlier versions stored only its name: if that one isn't loaded, nothing is [preselected],
 * so the result is not replaced by one with another correction before the user has chosen it.
 */
class CalibrationChoices private constructor(val options: List<CalibrationOption>, val preselected: CalibrationOption?, val missing: String?) {
    companion object {
        fun of(result: MeasurementResult, loaded: MicCalibration?): CalibrationChoices {
            val own = result.calibrationCurve ?: loaded?.takeIf { it.name == result.calibration }
            val before = CalibrationOption(own, if (own == null) "None, as before" else "“${own.name}”, as before")
            val known = own != null || result.calibration == null
            val options = buildList {
                if (known) add(before)
                if (loaded != null && !loaded.sameAs(own)) add(CalibrationOption(loaded, "“${loaded.name}”, loaded now"))
                if (result.calibration != null) add(CalibrationOption(null, "None"))
            }
            return CalibrationChoices(options, before.takeIf { known }, result.calibration.takeIf { !known })
        }
    }
}
