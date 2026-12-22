# Exponential sine sweep

The test signal of the frequency response tool: a sine tone that glides from the start to the end frequency, slowly in the bass and quickly in the treble. From one sweep the app gets the frequency response, every harmonic and rub & buzz.

## The signal

The frequency rises exponentially with time, so every octave takes the same time:

$$
f(t) = f_1\, e^{t/L} \qquad x(t) = A \sin\!\left(2\pi f_1 L \left(e^{t/L} - 1\right)\right)
$$

$L$ is the sweep rate: the time it takes to sweep by a factor of $e$. For a sweep from $f_1$ to $f_2$ in the time $T$:

$$
L = \frac{T}{\ln(f_2/f_1)}
$$

Because the sweep spends equal time per octave, its spectrum falls by 3 dB per octave like pink noise. The bass gets more energy, which helps against the low-frequency noise that is always present in rooms.

## Why exponential

After [deconvolution](deconvolution.md) a nonlinear system answers an exponential sweep with a row of impulse responses: the linear one at the sweep's arrival, and one for every harmonic $k$ **earlier** by

$$
\Delta t_k = L \ln k
$$

The 2nd harmonic of the moment $t$ is $2f(t) = f(t + L\ln 2)$: exactly the frequency the sweep reaches $L \ln 2$ later. So all harmonic distortion appears before the linear response in time, where a window can cut it out cleanly. That is why the app can show [harmonic distortion](harmonic-distortion.md) without a separate measurement, and why the frequency response is free of distortion products.

## Synchronized sweep

The app uses the **synchronized** sweep of Novak et al. (2015): $L$ is rounded so that $f_1 L$ is a whole number,

$$
L = \frac{1}{f_1} \operatorname{round}\!\left(\frac{f_1 T}{\ln(f_2/f_1)}\right)
$$

Then every harmonic starts in phase with the fundamental, and the harmonic responses have the correct phase, not only the correct magnitude. The actual duration therefore differs slightly from the one you set.

The sweep fades in over its first 1/3 octave and out over its last 1/12 octave, so it starts and ends without a click.

## Settings and what they do

| Setting | Effect |
| --- | --- |
| Start and end frequency | Range of all results. Harmonic $k$ ends at $f_2/k$. |
| Duration | Longer sweeps: more energy per frequency, so about 3 dB better SNR per doubling, and more time between the harmonics. |
| Level | Digital level of the sweep. The amplifier volume sets the acoustic level. |
| Averages | Several sweeps in a row, aligned and averaged (see [SNR and averaging](signal-to-noise.md)). |
| Silence before | Used to estimate the background noise. |
| Silence after | Must cover the room's reverberation, otherwise the tail of one sweep falls into the next. |

Output, channel and sample rate are not part of the sweep: they are global for all tools (see [Audio settings](audio-setup.md)). **Copy settings from last run** appears when another tool played a different sweep last and takes over its range, length and level.

> A sweep is robust against short noises: a cough during the sweep only affects the frequencies played at that moment, and after deconvolution it spreads out as low-level noise instead of a peak.

## See also

- [Audio settings](audio-setup.md)
- [Deconvolution](deconvolution.md)
- [IR window (gating)](ir-window.md)
- [Harmonic distortion and THD](harmonic-distortion.md)
