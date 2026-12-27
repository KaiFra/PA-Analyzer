package de.flkaiser.audioanalyzer.audio

import kotlin.math.abs

/**
 * The microphone delivered digital silence. Android does that instead of failing when microphone access is
 * switched off in the quick settings; a real microphone always hisses.
 */
class SilentMicrophoneException : Exception(
    "The microphone delivers only silence. Is microphone access switched off in Android's quick settings, or the microphone muted?",
) {
    override val message: String get() = super.message!!

    companion object {
        /** Less than the last bit of a 16-bit recording. */
        private const val SILENCE = 2.5e-5f

        fun check(recording: FloatArray) {
            if (recording.all { abs(it) < SILENCE }) throw SilentMicrophoneException()
        }
    }
}
