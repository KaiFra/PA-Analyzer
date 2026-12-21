# Stepped measurement

A stepped measurement runs the same measurement again and again while one parameter changes, and stops by itself once a limit is reached. Stepped in level it is the **maximum level test**: how loud can the system play before it compresses or distorts? Repeated at one level it shows how the system changes as it warms up.

## What can be stepped

- **Level**: the drive level rises from a start to a stop level, for example -30 to 0 dBFS in 3 dB steps.
- **Repeat**: the same level a given number of times, with a pause between the runs. Compression against the first run is then **thermal compression**, or a limiter that pulls in over time.

The measurement itself is a [synchronized sweep](sweep.md), which gives the frequency response and the [harmonic distortion](harmonic-distortion.md) of every step.

## Limits

After every step the results are checked against the limits that are switched on. Once one is reached, the series ends: **the next, louder step is not played**. Stop ends the series at any time, also in the middle of a sweep.

| Limit | What it measures |
|---|---|
| Compression | Level lost against the first step, median over frequency |
| THD | Harmonic distortion, averaged over the swept range |
| THD worst | Highest THD at any single frequency |
| Output level | Sine level at the microphone, 200 Hz to 2 kHz, in dB SPL |

A clipping microphone always stops the series, because the results of louder steps would be wrong.

**Finer steps near a limit**: once a value passes half its limit (or the next step would pass the output level target), the step size halves, down to 0.5 dB. The last step before the limit is then smaller, which spares the speakers and finds the limit more precisely.

## Compression

A linear system plays 3 dB louder when the signal rises by 3 dB. The response relative to the drive (the transfer function) then stays the same from step to step. Compression is what it loses against the first step:

$$
C(f) = H_\text{dB,1}(f) - H_\text{dB,n}(f)
$$

The app reports the median of $C(f)$ over frequency, overall and in three ranges: below 200 Hz, 200 Hz to 2 kHz and above 2 kHz. That shows whether the bass, mids or treble give up first.

## Distortion

THD is the energy average over the swept range:

$$
\text{THD} = 100\,\% \cdot \sqrt{\frac{1}{N} \sum_{i=1}^{N} 10^{\,\text{THD}_\text{dB}(f_i)/10}}
$$

## Output level

The output level is the level of the sine at the microphone while the sweep passes 200 Hz to 2 kHz, as the [sound level meter](sound-level.md) would show it, unweighted:

$$
L = L_\text{drive} + \overline{H_\text{dB}} + L_\text{cal}
$$

$L_\text{cal}$ is the level of a full-scale sine from the sound level meter's calibration. Without a calibration the app uses 120 dB and marks the value as an estimate.

## Where the limit lies

- **Clean up to**: the last step before the first one over a limit.
- **Reached at**: where a value crossed its limit, interpolated linearly between the step before and the step that reached it.

## The physics

- **Thermal compression**: the voice coil heats up, its resistance rises (copper: +0.4 % per kelvin), so less current flows at the same voltage. 100 K more means about 3 dB less output. It builds up over seconds to minutes, which the repeat mode shows.
- **Excursion limits**: suspension and magnetic field limit how far the cone can move; [distortion](harmonic-distortion.md) rises in the bass.
- **Amplifier and DSP limiters**: reduce the level on purpose, usually seen as compression without much distortion; clipping amplifiers show sudden distortion.

> High levels can damage speakers and hearing. Start low, stay near the system, and protect your ears.

## See also

- [Harmonic distortion and THD](harmonic-distortion.md)
- [Exponential sine sweep](sweep.md)
- [Sound level meter](sound-level.md)
