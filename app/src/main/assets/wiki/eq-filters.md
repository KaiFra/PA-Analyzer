# Parametric filters

The EQ suggestion uses the filter types found on mixers and speaker processors: **bell** (peak), **low shelf**, **high shelf** and a **high-pass**. Their responses follow the common "Audio EQ Cookbook" (Robert Bristow-Johnson), which most digital mixers use as well.

## Bell (peak)

Raises or lowers a band around $f_0$ by the gain $G$; $Q$ sets the width. In the analog prototype, with $s$ normalized to $\omega_0 = 2\pi f_0$ and $A = 10^{G/40}$:

$$
H(s) = \frac{s^2 + s\,\frac{A}{Q} + 1}{s^2 + \frac{s}{A Q} + 1}
$$

At $f_0$ the gain is $A^2$, which is $G$ dB. The digital version (biquad at 48 kHz) uses

$$
\omega_0 = \frac{2\pi f_0}{f_s} \qquad \alpha = \frac{\sin \omega_0}{2Q}
$$

$$
H(z) = \frac{(1 + \alpha A) - 2\cos\omega_0\, z^{-1} + (1 - \alpha A)\, z^{-2}}{(1 + \alpha / A) - 2\cos\omega_0\, z^{-1} + (1 - \alpha / A)\, z^{-2}}
$$

## Q and bandwidth

Some mixers show the bandwidth $N$ in octaves instead of $Q$. The app lists both:

$$
N = \frac{2}{\ln 2} \operatorname{asinh}\!\left(\frac{1}{2Q}\right) \qquad Q = \frac{1}{2 \sinh\!\left(\frac{\ln 2}{2} N\right)}
$$

| Q | Bandwidth |
| --- | --- |
| 0.5 | 2.5 octaves |
| 0.7 | 1.9 octaves |
| 1.4 | 1 octave |
| 2.9 | 1/2 octave |
| 4.3 | 1/3 octave |

## Shelves

A shelf raises or lowers everything below (low shelf) or above (high shelf) its corner frequency, reaching half of its gain at $f_0$. The app uses a slope of $S = 1$, the steepest without overshoot (equivalent to $Q = 0.71$).

## High-pass

The suggested high-pass is a **Linkwitz-Riley** filter with 24 dB per octave: two 2nd-order Butterworth high-passes in series,

$$
H(s) = \left( \frac{s^2}{s^2 + \sqrt{2}\, s + 1} \right)^2
$$

It is 6 dB down at its corner frequency and falls 24 dB per octave below. It protects the drivers from excursion they can't turn into sound and, on most mixers, is the input's low cut.

## Phase

Every one of these filters is minimum phase: changing the level also turns the phase around $f_0$. For correcting a speaker's own (minimum phase) response this is what you want: the phase gets corrected along with the level. It is one more reason not to EQ room reflections, which are not minimum phase.

## See also

- [EQ suggestion](eq-suggestion.md)
- [Target curve](eq-target.md)
