# Live spectrum

A real-time analyzer: about 20 times per second it computes the spectrum of the last fraction of a second from the microphone or from what the phone plays. It shows which frequencies are present right now, finds the strongest tone and keeps a waterfall of the last 15 seconds.

## What you see

- **Spectrum**: the current level per frequency in dBFS. A full-scale sine reads 0 dB.
- **Peak hold**: the maximum per frequency. *Hold* keeps it until reset, *Falling* lets it drop by 12 dB per second.
- **Peak marker**: the strongest tone above 20 Hz with frequency, nearest note and level.
- **Waterfall**: time running downwards (newest on top), colour for level.
- **View**: FFT line, or [1/3-octave and octave bands](octave-bands.md).

## How it is computed

Every update interval the newest $N$ samples (the FFT size) are windowed and transformed (see [FFT and windows](fft-and-windows.md)). The level of each bin is scaled so a sine reads its amplitude:

$$
L_k = 10 \log_{10}\left( \frac{4\, |X[k]|^2}{\left(\sum_n w[n]\right)^2} \right) \;\text{dBFS}
$$

**Multi-resolution.** The resolution $f_s / N$ is fine in the treble but coarse in the bass. So the signal is also low-pass filtered (65-tap half-band filter, about 100 dB stopband) and every second sample dropped, which halves the sample rate. The same FFT then has twice the resolution in the octaves below. With the default 2 decimations at 48 kHz and $N = 4096$ the resolution is 2.9 Hz below 4.8 kHz. The price: those bands react more slowly, because their FFT covers a longer time.

**Averaging.** Successive spectra are averaged exponentially (in power) with the factor $a$:

$$
\bar{P}_t = a\, \bar{P}_{t-1} + (1 - a)\, P_t \qquad \tau = -\frac{\Delta t}{\ln a}
$$

With $a = 0.5$ and 50 ms updates the time constant is 72 ms.

**Peak frequency.** The strongest bin is refined with a parabola through it and its neighbours (in dB), which finds a tone's frequency to a fraction of a bin. Its note uses the equal-tempered scale (see [Frequency and octaves](frequency-and-octaves.md)).

## Sources

Chosen in the settings of the spectrum and the BPM counter (gear):

- **Microphone**: the input chosen in the settings, with its [calibration](mic-calibration.md) and [processing](mic-processing.md).
- **Phone audio**: what other apps play, captured digitally before Bluetooth (Android 10 and newer). Shows the music itself, without speaker or room.

## Typical uses

- Hum (50 Hz and its harmonics), ringing resonances and [feedback](feedback.md) frequencies.
- The tonal balance of the music compared with what arrives in the room.
- Checking a speaker's range with pink noise (use the band view and averaging).

## See also

- [FFT, resolution and windows](fft-and-windows.md)
- [Octave and 1/3-octave bands](octave-bands.md)
- [Feedback](feedback.md)
