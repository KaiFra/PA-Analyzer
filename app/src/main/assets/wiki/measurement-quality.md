# Delay, input level and IR SNR

The measurement details (the **i** button on the Results page) show figures that tell whether a measurement can be trusted. Check them before reading anything into the curves.

## Delay

The time from the start of playback to the arrival of the sweep's [impulse response](impulse-response.md) peak:

$$
t_\text{delay} = t_\text{Bluetooth} + t_\text{system} + \frac{d}{c}
$$

Bluetooth and the audio system of the phone usually add 100 to 300 ms; sound adds 2.9 ms per metre. The app finds the sweep in the recording by itself (see [Deconvolution](deconvolution.md)), so the delay doesn't affect the results. If it exceeds about 2.3 s, the recording may end before the sweep does and the app warns.

## Input peak

The largest sample of the recording in dBFS.

- **Clipped** (0 dBFS): the microphone or the phone's input stage was overloaded. Clipping creates distortion that isn't the speaker's. Lower the volume or move further away.
- **Below -60 dBFS**: so quiet that noise of the phone's electronics matters. Raise the volume or move closer.

Good measurements peak around -20 to -6 dBFS.

## Impulse response SNR

The peak of the impulse response against the RMS of the noise behind it, in the quiet part between the linear response (after the IR window plus 50 ms) and the harmonic responses:

$$
\mathrm{SNR}_\text{IR} = 20 \log_{10} \frac{|h_\text{peak}|}{\sqrt{\tfrac{1}{N} \sum_{n} h_n^2}}
$$

| IR SNR | Meaning |
| --- | --- |
| > 60 dB | Excellent, harmonics far below the noise visible |
| 40 to 60 dB | Good for frequency response and THD down to about 1 % |
| 25 to 40 dB | Frequency response usable, distortion unreliable |
| < 25 dB | Warning: results may be unreliable |

If the largest peak barely stands out of the noise (less than 6 dB above the largest noise sample), the app says no sweep was found: the speaker wasn't audible or not connected. See [SNR and averaging](signal-to-noise.md) for ways to improve it.

## Microphone processing and calibration

The details also show the [microphone processing](mic-processing.md) (Android audio source) and whether a [microphone calibration](mic-calibration.md) was applied.

## See also

- [Signal-to-noise ratio and averaging](signal-to-noise.md)
- [Reading the results](results.md)
