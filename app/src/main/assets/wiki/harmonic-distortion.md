# Harmonic distortion and THD

A loudspeaker playing a pure tone at frequency $f$ also produces tones at $2f$, $3f$, $4f$, ... These **harmonics** are distortion: sound that was not in the signal. **THD** (total harmonic distortion) sums them up relative to the fundamental.

## What you see

- **H2, H3, ... H10**: the level of each harmonic relative to the fundamental, drawn at its absolute level.
- **THD**: all harmonics from H2 up to the chosen order (analysis settings, default 5) together.
- The x axis is the **excitation** frequency $f$, not the frequency $kf$ where the harmonic is heard.

## Definition

With $|H_1(f)|$ the fundamental and $|H_k(kf)|$ the $k$-th harmonic produced by an excitation at $f$:

$$
\mathrm{THD}(f) = \frac{\sqrt{\sum_{k=2}^{N} |H_k(kf)|^2}}{|H_1(f)|}
$$

Each harmonic alone is $d_k(f) = |H_k(kf)| / |H_1(f)|$. The app shows distortion in dB relative to the fundamental; Settings, Appearance, **Distortion in** switches every tool to percent:

$$
L = 20 \log_{10} d \qquad d = 10^{L/20}
$$

| dB | % | Typical meaning |
| --- | --- | --- |
| -20 | 10 | Clearly audible, a speaker at its limit |
| -30 | 3.2 | Audible on sine tones, common in the deep bass |
| -40 | 1 | Typical speaker at moderate level |
| -60 | 0.1 | Very clean |

## How it is measured

The [synchronized exponential sweep](sweep.md) makes each harmonic appear as a separate impulse response, $L \ln k$ before the linear one (see [Deconvolution](deconvolution.md)). The app cuts out each one with a window, transforms it with an FFT and reads $|H_k|$ at $kf$. Because all orders are measured with one sweep, the whole THD curve takes no longer than the frequency response.

Harmonics are only evaluated below the sweep's end frequency (minus 1/6 octave for its fade-out), so H5 of a sweep to 20 kHz ends at 3.6 kHz.

## The physics

A linear system can only change the level and phase of a tone. New frequencies need a **nonlinearity**, where the output is not proportional to the input. Expand it as a power series:

$$
y = a_1 x + a_2 x^2 + a_3 x^3 + \dots
$$

With $x = A \cos\omega t$ the quadratic term gives $\cos^2\omega t = \tfrac{1}{2}(1 + \cos 2\omega t)$: a second harmonic. The cubic term gives $\cos^3\omega t = \tfrac{3}{4}\cos\omega t + \tfrac{1}{4}\cos 3\omega t$: a third harmonic. Hence:

- **Even harmonics** (H2, H4) come from **asymmetric** nonlinearities: the speaker behaves differently moving out than moving in.
- **Odd harmonics** (H3, H5) come from **symmetric** ones, for example a suspension that gets stiff at both ends, or clipping.

In a loudspeaker the main sources are:

- **Force factor** $Bl(x)$: the voice coil leaves the magnetic gap at large excursion $x$, the drive force drops.
- **Stiffness** $K_{ms}(x)$: spider and surround get harder at large excursion.
- **Inductance** $L_e(x, i)$: the coil's inductance changes with position and current.
- **Amplifier or DSP limiting**: clipping makes strong odd harmonics.

Excursion rises by 12 dB per octave towards low frequencies at constant sound pressure, so distortion usually rises steeply in the bass. A small 2nd harmonic is hardly audible; high orders (H5 and above) sound harsh at much lower levels.

> Background noise and room reflections also land in the harmonic windows. If THD looks implausibly high everywhere, check the [IR SNR](measurement-quality.md) first.

## See also

- [Rub and buzz](rub-and-buzz.md)
- [Stepped measurement and maximum level](stepped.md)
- [Exponential sine sweep](sweep.md)
