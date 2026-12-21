package de.flkaiser.audioanalyzer.screenshots

import de.flkaiser.audioanalyzer.dsp.Fft
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import de.flkaiser.audioanalyzer.dsp.ImpulseResponse
import de.flkaiser.audioanalyzer.dsp.RoomAcoustics
import de.flkaiser.audioanalyzer.dsp.RoomModes
import de.flkaiser.audioanalyzer.dsp.RoomPoint
import de.flkaiser.audioanalyzer.dsp.RoomSurvey
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A simulated hall for the room map screenshots: 12 m wide, the speakers at the front, a
 * balcony over the last row (drier and quieter there), and two room modes whose
 * loud and quiet zones lie across the room.
 */
object DemoRoom {

    private const val FS = 48_000
    val speaker = FloorPosition(0.0, -8.0)

    /** Reverberation time per octave band in the open hall. */
    private val RT = mapOf(63 to 1.9, 125 to 1.7, 250 to 1.45, 500 to 1.25, 1000 to 1.15, 2000 to 1.0, 4000 to 0.85, 8000 to 0.7)

    val survey: RoomSurvey by lazy {
        val spots = listOf(
            -4.0 to -5.0, 0.0 to -5.0, 4.0 to -5.0,
            -4.5 to -1.0, 0.0 to -1.5, 4.0 to -1.0,
            -4.0 to 2.5, 0.5 to 2.0, 4.5 to 2.5,
            -3.5 to 5.5, 0.0 to 6.0, 3.5 to 5.5,
        )
        val points = spots.mapIndexed { i, (x, y) -> point(i + 1, FloorPosition(x, y)) }
        RoomSurvey("Town hall", CREATED, points, speaker)
    }

    private fun point(id: Int, p: FloorPosition): RoomPoint {
        val underBalcony = p.y > 4.0
        val distance = p.distanceTo(speaker)
        val ir = impulseResponse(distance, rtScale = if (underBalcony) 0.75 else 1.0, reverbDb = if (underBalcony) -4.0 else 0.0, seed = id.toLong())
        return RoomPoint(
            id = id,
            label = "P$id",
            position = p,
            tracked = true,
            createdAtMillis = CREATED + id * 60_000L,
            analysis = RoomAcoustics.analyze(ir),
            irSnrDb = 62.0 - id * 0.5,
            lowFrequency = lowFrequency(p),
        )
    }

    private fun impulseResponse(distance: Double, rtScale: Double, reverbDb: Double, seed: Long): ImpulseResponse {
        val n = (1.6 * FS).toInt()
        val size = Fft.nextPowerOfTwo(n)
        val fft = Fft(size)
        val random = Random(seed)
        val direct = (0.004 * FS + distance / 343.0 * FS).toInt()
        val h = DoubleArray(n)
        // Diffuse field 10 dB below the direct sound at 1 m, the same everywhere.
        val tailEnergy = 0.1 * 10.0.pow(reverbDb / 10.0)
        for ((band, rt0) in RT) {
            val rt = rt0 * rtScale
            val re = DoubleArray(size)
            val im = DoubleArray(size)
            for (i in 0 until n) re[i] = random.nextGaussian()
            fft.forward(re, im)
            val center = RoomAcoustics.exactCenter(band)
            for (k in 0 until size) {
                val f = (if (k <= size / 2) k else size - k) * FS.toDouble() / size
                val g = sqrt(RoomAcoustics.bandPower(f, center))
                re[k] *= g
                im[k] *= g
            }
            fft.inverse(re, im)
            val tail = DoubleArray(n) { i -> if (i <= direct) 0.0 else re[i] * 10.0.pow(-3.0 * (i - direct) / FS / rt) }
            val scale = sqrt(tailEnergy / RT.size / tail.sumOf { it * it })
            for (i in 0 until n) h[i] += tail[i] * scale
        }
        h[direct] += 1.0 / distance
        for (i in 0 until n) h[i] += 1e-4 * random.nextGaussian()
        return ImpulseResponse(h, FS, direct)
    }

    /** Flat response with two modes: 43 Hz across the width, 71 Hz along the depth. */
    private fun lowFrequency(p: FloorPosition): DoubleArray {
        val g43 = 10.0.pow((8.0 + 8.0 * cos(2 * PI * p.x / 12.0)) / 20.0)
        val g71 = 10.0.pow((10.0 + 6.0 * cos(2 * PI * (p.y + 8) / 9.6)) / 20.0)
        return DoubleArray(RoomModes.GRID.size) { i ->
            val f = RoomModes.GRID[i]
            fun peak(f0: Double, g: Double, q: Double): Double {
                val x = q * (f / f0 - f0 / f)
                return (g - 1) / sqrt(1 + x * x)
            }
            val amplitude = 1.0 + peak(43.0, g43, 12.0) + peak(71.0, g71, 12.0)
            20.0 * log10(maxOf(amplitude, 0.05)) - 12.0
        }
    }

    private const val CREATED = 1_734_620_000_000L
}
