# Transfer function

Measuring a speaker with music instead of a sweep: the app compares what the phone plays (the reference) with what the microphone picks up. The ratio of the two is the [transfer function](impulse-response.md) of the system, available during a show without playing test signals.

## Dual-channel FFT

Both signals are cut into Hann-windowed blocks (16384 samples, 50 % overlap) and transformed. From the spectra $X$ (reference) and $Y$ (microphone) the cross and auto spectra are averaged over many blocks:

$$
S_{xy}(f) = \overline{X^*(f)\, Y(f)} \qquad S_{xx}(f) = \overline{|X(f)|^2} \qquad S_{yy}(f) = \overline{|Y(f)|^2}
$$

The transfer function is the **H1 estimator**:

$$
H_1(f) = \frac{S_{xy}(f)}{S_{xx}(f)}
$$

Noise at the microphone that isn't in the reference averages out in $S_{xy}$, because its phase is random. Music works as a test signal as long as it covers a frequency over time; averaging collects the frequencies it plays.

## Delay

The microphone hears the music later than the phone plays it: Bluetooth plus the travel time. Before averaging, the app finds the delay with the **phase transform cross-correlation** (GCC-PHAT):

$$
r(\tau) = \mathcal{F}^{-1}\left\{ \frac{X^*(f)\, Y(f)}{|X^*(f)\, Y(f)|} \right\}
$$

Dividing by the magnitude weights all frequencies equally, so the bass-heavy spectrum of music doesn't blur the peak. The delay is the position of the peak of $r$. Without removing it, each block would compare different parts of the music.

## Coherence

How much of the microphone signal is explained by the reference, from 0 to 1:

$$
\gamma^2(f) = \frac{|S_{xy}(f)|^2}{S_{xx}(f)\, S_{yy}(f)}
$$

Low coherence means noise, reverberation longer than the block, other sound sources (audience, stage), or frequencies the music doesn't contain. Points below 0.6 are hidden.

## Display

Magnitude in dB (1/6-octave smoothed), phase and coherence. Compared with the sweep measurement the transfer function has no distortion analysis and needs time to average, but it can run during the show.

## See also

- [Impulse response and transfer function](impulse-response.md)
- [FFT, resolution and windows](fft-and-windows.md)
- [Frequency response](frequency-response.md)
