package de.flkaiser.audioanalyzer.screenshots

import de.flkaiser.audioanalyzer.live.BpmFrame
import de.flkaiser.audioanalyzer.live.LiveSource
import kotlin.math.exp

/** A BPM counter reading for the screenshot: a 128 BPM loop, kicks clearly visible in the envelope. */
internal fun demoBpmFrame(): BpmFrame {
    val rate = 200.0
    val beat = 60 / 128.0
    val envelope = DoubleArray(400) { i ->
        val sinceBeat = (i / rate + 0.1) % beat
        val kick = 14 * exp(-sinceBeat * 60)
        val hat = 4 * exp(-((sinceBeat - beat / 2) * 90).let { it * it })
        kick + hat + 0.6 * ((i * 7919) % 13) / 13.0
    }
    return BpmFrame(bpm = 128.0, confidence = 0.82, warmUp = 1.0, levelDb = -31.0, envelope = envelope, beats = 0, source = LiveSource.MICROPHONE)
}
