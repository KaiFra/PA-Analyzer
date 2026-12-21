package de.flkaiser.audioanalyzer.dsp

import java.util.Random
import kotlin.math.pow
import kotlin.math.sqrt

/** Synthetic room impulse responses with a known reverberation time. */
object SimulatedRoom {

    /**
     * Direct sound at [directMs] followed by an exponentially decaying diffuse tail
     * (Gaussian noise) whose energy falls by 60 dB in [rt60] seconds, plus a constant
     * noise floor at [noiseDb] re the direct sound.
     *
     * @param reverbDb energy of the whole tail relative to the direct sound
     */
    fun impulseResponse(
        rt60: Double,
        fs: Int = 48_000,
        lengthSec: Double = 3.0,
        directMs: Double = 5.0,
        reverbDb: Double = 0.0,
        noiseDb: Double = -200.0,
        seed: Long = 7,
    ): ImpulseResponse = withBands(mapOf(0 to rt60), fs, lengthSec, directMs, reverbDb, noiseDb, seed)

    /**
     * Like [impulseResponse], with a different reverberation time per octave band
     * (key 0 means broadband). Each band's tail is noise filtered to that octave.
     */
    fun withBands(
        rt60: Map<Int, Double>,
        fs: Int = 48_000,
        lengthSec: Double = 3.0,
        directMs: Double = 5.0,
        reverbDb: Double = 0.0,
        noiseDb: Double = -200.0,
        seed: Long = 7,
    ): ImpulseResponse {
        val n = (lengthSec * fs).toInt()
        val size = Fft.nextPowerOfTwo(n)
        val fft = Fft(size)
        val random = Random(seed)
        val direct = (directMs / 1000.0 * fs).toInt()
        val h = DoubleArray(n)
        for ((band, rt) in rt60) {
            val re = DoubleArray(size)
            val im = DoubleArray(size)
            for (i in 0 until n) re[i] = random.nextGaussian()
            if (band != 0) {
                fft.forward(re, im)
                val center = RoomAcoustics.exactCenter(band)
                for (k in 0 until size) {
                    val f = (if (k <= size / 2) k else size - k) * fs.toDouble() / size
                    val g = sqrt(RoomAcoustics.bandPower(f, center))
                    re[k] *= g
                    im[k] *= g
                }
                fft.inverse(re, im)
            }
            // Energy decays by 60 dB in rt: amplitude 10^(-3 t / rt).
            val tail = DoubleArray(n) { i ->
                if (i <= direct) 0.0 else re[i] * 10.0.pow(-3.0 * (i - direct) / fs / rt)
            }
            val energy = tail.sumOf { it * it }
            val scale = sqrt(10.0.pow(reverbDb / 10.0) / energy)
            for (i in 0 until n) h[i] += tail[i] * scale
        }
        h[direct] += 1.0
        val noise = 10.0.pow(noiseDb / 20.0)
        for (i in 0 until n) h[i] += noise * random.nextGaussian()
        return ImpulseResponse(h, fs, direct)
    }

    /** A system for [SimulatedSystem.record] that plays through the room [ir]. */
    fun convolving(ir: ImpulseResponse): (DoubleArray) -> DoubleArray = { x -> convolve(x, ir.samples) }

    fun convolve(x: DoubleArray, h: DoubleArray): DoubleArray {
        val size = Fft.nextPowerOfTwo(x.size + h.size)
        val fft = Fft(size)
        val xr = DoubleArray(size).also { x.copyInto(it) }
        val xi = DoubleArray(size)
        val hr = DoubleArray(size).also { h.copyInto(it) }
        val hi = DoubleArray(size)
        fft.forward(xr, xi)
        fft.forward(hr, hi)
        for (k in 0 until size) {
            val r = xr[k] * hr[k] - xi[k] * hi[k]
            val i = xr[k] * hi[k] + xi[k] * hr[k]
            xr[k] = r
            xi[k] = i
        }
        fft.inverse(xr, xi)
        return xr.copyOf(x.size)
    }
}
