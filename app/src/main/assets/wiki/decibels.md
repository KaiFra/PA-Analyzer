# Decibels and levels

The decibel (dB) expresses a ratio on a logarithmic scale. Every level in the app is a ratio to some reference: dBFS to the digital full scale, dB SPL to the threshold of hearing, distortion in dB to the fundamental.

## Definition

For powers (or energies, intensities) and for amplitudes (sound pressure, voltage, sample values):

$$
L = 10 \log_{10} \frac{P}{P_0} = 20 \log_{10} \frac{p}{p_0}
$$

The factor 20 for amplitudes comes from power being proportional to the square of the amplitude, $P \propto p^2$.

| Ratio of amplitudes | Ratio of powers | Level difference |
| --- | --- | --- |
| 1.12 | 1.26 | +1 dB |
| 1.41 | 2 | +3 dB |
| 2 | 4 | +6 dB |
| 3.16 | 10 | +10 dB |
| 10 | 100 | +20 dB |
| 0.01 | 0.0001 | -40 dB |

## The references used in the app

- **dBFS** (full scale): 0 dBFS is the largest sample value of the audio format. A sine at full scale reads 0 dBFS. Frequency responses and spectra in the app are dBFS or dB re full scale out / full scale in, because a phone microphone has no known sensitivity.
- **dB SPL** (sound pressure level): re $p_0 = 20\,\mu\text{Pa}$, the threshold of hearing at 1 kHz. Only the [sound level meter](sound-level.md) shows it, after calibration.
- **dB(A), dB(C)**: SPL after a [frequency weighting](frequency-weighting.md).
- **dB re fundamental**: [distortion](harmonic-distortion.md) and [rub and buzz](rub-and-buzz.md), relative to the level of the tone that caused them.

## Adding levels

Two **uncorrelated** sources (two noise sources, two different songs) add their powers:

$$
L_\Sigma = 10 \log_{10}\left(10^{L_1/10} + 10^{L_2/10}\right)
$$

Two equal levels give +3 dB. A source 10 dB quieter adds only 0.4 dB.

Two **coherent** sources (two speakers playing the same signal) add their pressures with their phase:

$$
p_\Sigma = p_1 + p_2 \quad\Rightarrow\quad L_\Sigma = 20 \log_{10} \left| \frac{p_1 + p_2}{p_0} \right|
$$

In phase that is +6 dB, out of phase it cancels. That is why [sub/top alignment](time-alignment.md) matters and why rooms show deep dips (see [room modes](room-modes.md)).

## Distance

From a point source the sound spreads over a sphere, so the intensity falls with $1/r^2$: **-6 dB per doubling of the distance** in the free field. In a room, the reverberant sound adds a roughly constant level, so the drop becomes smaller further away.

## See also

- [Frequency and octaves](frequency-and-octaves.md)
- [Signal-to-noise ratio and averaging](signal-to-noise.md)
