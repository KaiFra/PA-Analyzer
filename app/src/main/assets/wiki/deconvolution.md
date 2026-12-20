# Deconvolution

The recording contains the sweep as it came out of the speaker and the room. Deconvolution divides the played sweep out again, so what remains is the system itself: its [impulse response](impulse-response.md), with the harmonic responses in front of it.

## Spectral division

The recording $y$ is the sweep $x$ convolved with the system, $Y(f) = H(f)\, X(f)$. So in principle $H = Y / X$. Dividing by a spectrum that is nearly zero somewhere (outside the sweep's range) would blow up noise, so the app divides with a small regularization $\varepsilon$:

$$
H(f) = \frac{Y(f)\, X^*(f)}{|X(f)|^2 + \varepsilon} \qquad \varepsilon = 10^{-6} \max_f |X(f)|^2
$$

$X^*$ is the complex conjugate. Inside the swept range $|X|^2 \gg \varepsilon$ and this is the exact inverse; outside it fades to zero instead of amplifying noise.

## Band edges

Above the sweep the result is faded out with a raised cosine over 1/3 octave. At the low end a gentle zero-phase fade would ring **before** the impulse (it is symmetric in time), and the [IR window](ir-window.md) would cut that ringing off, leaving a dip in the bass. The app uses a causal 8th-order Butterworth high-pass at half the start frequency instead, whose ringing comes after the impulse and stays inside the window.

## Finding the sweep

The app doesn't need to know the Bluetooth latency. It deconvolves the whole recording once, finds the largest peak of the impulse response and refines its position between samples with a parabola through the peak and its neighbours:

$$
\delta = \frac{1}{2}\, \frac{a - c}{a - 2b + c}
$$

($a$, $b$, $c$: magnitudes before, at and after the peak). The time from the start of playback to this peak is the **delay** shown in the [measurement details](measurement-quality.md).

## Averages

With several averages, every repetition is deconvolved on its own, shifted to the peak position of the first (a fractional shift is a linear phase, $e^{j 2\pi f \Delta t}$) and the complex spectra are averaged. Then the noise averages out while the response stays (see [SNR and averaging](signal-to-noise.md)).

## What comes out

A circular impulse response of the length of one sweep period:

- the **linear response** at the arrival time,
- the **harmonic responses** $L \ln k$ earlier (they wrap around to the end of the buffer),
- noise in between, used to compute the IR SNR.

The [harmonic analysis](harmonic-distortion.md) cuts each part out with its own window; the [frequency response](frequency-response.md) is the FFT of the linear part.

## See also

- [Exponential sine sweep](sweep.md)
- [IR window (gating)](ir-window.md)
