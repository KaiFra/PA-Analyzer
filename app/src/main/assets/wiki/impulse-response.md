# Impulse response and transfer function

A linear, time-invariant system (a speaker at moderate level, a room, a filter) is completely described by its **impulse response** $h(t)$: what comes out when a single click goes in. Its Fourier transform is the **transfer function** $H(f)$: level and phase for every frequency. Both say the same thing, in time and in frequency.

## Convolution

Any signal is a sum of scaled, shifted clicks, so the output is the sum of scaled, shifted impulse responses:

$$
y(t) = (h * x)(t) = \int_{0}^{\infty} h(\tau)\, x(t - \tau)\, d\tau
$$

In the frequency domain convolution becomes multiplication:

$$
Y(f) = H(f) \cdot X(f) \qquad H(f) = |H(f)|\, e^{j\varphi(f)}
$$

$|H(f)|$ in dB is the [frequency response](frequency-response.md), $\varphi(f)$ the phase. Measuring means estimating $H = Y / X$ with a known $X$: the [sweep](sweep.md) and [deconvolution](deconvolution.md), or music in the [transfer function](transfer-function.md) tool.

## Reading an impulse response

- **Delay**: the first peak arrives after the travel time $d / c$ (2.9 ms per metre) plus any electronic or Bluetooth latency.
- **Direct sound and reflections**: the first peak is the speaker, later peaks are reflections from floor, walls and ceiling. A reflection with an extra path of $\Delta d$ arrives $\Delta d / c$ later.
- **Decay**: in a room the reflections become denser and decay exponentially; the [reverberation time](reverberation.md) is read from it.
- **Polarity**: a first peak pointing down means inverted polarity.

## Delay and phase

A pure delay $\tau$ doesn't change the level but turns the phase linearly with frequency:

$$
H(f) = e^{-j 2\pi f \tau} \qquad \varphi(f) = -2\pi f \tau
$$

This is how [time alignment](time-alignment.md) works: the phase difference between two speakers at the crossover tells their delay difference.

## Reflections and comb filters

The direct sound plus one reflection of relative level $a$ and delay $\tau$ gives

$$
|H(f)| = \left|1 + a\, e^{-j 2\pi f \tau}\right|
$$

with dips at $f = (2m+1) / (2\tau)$, spaced $1/\tau$ apart: a **comb filter**. A floor reflection 1 ms late makes dips at 500 Hz, 1.5 kHz, 2.5 kHz and so on. Comb filters change with every position, which is why they should not be corrected with EQ (see [IR window](ir-window.md) and [averaging positions](position-average.md)).

## See also

- [Deconvolution](deconvolution.md)
- [IR window (gating)](ir-window.md)
- [FFT, resolution and windows](fft-and-windows.md)
