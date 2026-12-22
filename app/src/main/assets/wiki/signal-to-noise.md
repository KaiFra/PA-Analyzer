# Signal-to-noise ratio and averaging

Every measurement also records background noise: air conditioning, traffic, people, the phone's own electronics. The signal-to-noise ratio (SNR) says how far the wanted signal is above it. Low SNR makes curves ragged and distortion look higher than it is.

## Definition

$$
\mathrm{SNR} = 10 \log_{10} \frac{P_\text{signal}}{P_\text{noise}} \;\text{dB}
$$

For the sweep measurement the app reports the **impulse response SNR**: the peak of the [impulse response](impulse-response.md) against the RMS of the noise after it (see [Delay, input level and IR SNR](measurement-quality.md)). Above 40 dB is comfortable, below 25 dB the app warns.

## How to improve it

| Measure | Gain |
| --- | --- |
| Speaker 6 dB louder | +6 dB |
| Sweep twice as long | about +3 dB |
| Twice as many averages | +3 dB |
| Microphone closer to the speaker | +6 dB per halved distance (free field) |
| Quieter room, lower ventilation | as much as the noise drops |

## Why averaging helps

The signal is the same in every repetition, the noise is random. Averaging $M$ repetitions keeps the signal amplitude but the noise amplitudes add like random numbers: their RMS grows only with $\sqrt{M}$. Divided by $M$:

$$
\frac{\text{noise}}{\text{signal}} \propto \frac{\sqrt{M}}{M} = \frac{1}{\sqrt{M}} \quad\Rightarrow\quad \Delta\mathrm{SNR} = 10 \log_{10} M
$$

+3 dB per doubling, +9 dB for 8 averages. The app aligns each repetition on its own impulse response peak before averaging, so a Bluetooth link with varying latency doesn't blur the result. Averaging complex spectra (with phase) is what removes noise; averaging only magnitudes would not.

A longer sweep works the same way: twice the duration puts twice the energy into each frequency, while the noise per frequency stays the same.

## Noise in the bass

Room noise is usually strongest in the bass, while phone microphones are weakest there. The exponential [sweep](sweep.md) puts more energy into the bass (its spectrum is pink), which partly compensates.

> Short loud noises (a door, a cough) are not random noise. Repeat the measurement rather than averaging them away.

## See also

- [Delay, input level and IR SNR](measurement-quality.md)
- [Exponential sine sweep](sweep.md)
