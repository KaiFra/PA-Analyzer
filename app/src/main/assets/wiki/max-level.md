# Maximum level test

How loud can the system play before it compresses or distorts? The test plays sweeps at rising levels and compares each with the quietest one. Where the response stops rising as much as the signal, the system is at its limit.

## The sequence

Sweeps at rising levels, for example -30 to 0 dBFS in 3 dB steps. Each sweep gives a frequency response and, from the [synchronized sweep](sweep.md), the [harmonic distortion](harmonic-distortion.md).

## Compression

A linear system plays 3 dB louder when the signal rises by 3 dB. Compression is what is missing:

$$
C(f) = \big(L_\text{in} - L_\text{in,ref}\big) - \big(L_\text{out}(f) - L_\text{out,ref}(f)\big)
$$

relative to the quietest step. The app reports the median over frequency, overall and in three ranges: below 200 Hz, 200 Hz to 2 kHz and above 2 kHz. That shows whether the bass, mids or treble give up first.

## Where it stops

- **Compression of 1 dB** or **THD of 3 %** mark where the system starts to limit.
- The sequence stops early at **3 dB** compression, **10 %** THD or when the microphone clips, to spare the speakers.

## The physics

- **Thermal compression**: the voice coil heats up, its resistance rises (copper: +0.4 % per kelvin), so less current flows at the same voltage. 100 K more means about 3 dB less output. It builds up over seconds.
- **Excursion limits**: suspension and magnetic field limit how far the cone can move; [distortion](harmonic-distortion.md) rises in the bass.
- **Amplifier and DSP limiters**: reduce the level on purpose, usually seen as compression without much distortion; clipping amplifiers show sudden distortion.

> High levels can damage speakers and hearing. Start low, stay near the system, and protect your ears.

## See also

- [Harmonic distortion and THD](harmonic-distortion.md)
- [Exponential sine sweep](sweep.md)
