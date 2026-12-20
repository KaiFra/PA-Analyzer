# Smoothing

Smoothing averages each point of a curve with its neighbours within a fraction of an octave. It hides narrow details (comb filters, single bins) so that broad trends, the ones an EQ can and should correct, become visible.

## How it works

For $1/b$-octave smoothing the value at frequency $f$ is the average **power** of all spectrum points between

$$
f \cdot 2^{-1/(2b)} \quad\text{and}\quad f \cdot 2^{1/(2b)}
$$

$$
\bar{P}(f) = \frac{1}{|B_f|} \sum_{k \in B_f} |H(f_k)|^2 \qquad L(f) = 10 \log_{10} \bar{P}(f)
$$

The window is wider in hertz at high frequencies but constant in octaves, matching the logarithmic frequency axis and hearing. Averaging power (not dB) means narrow dips are filled less aggressively than peaks are spread, which is closer to what you hear.

## Which fraction

| Smoothing | Window | Use |
| --- | --- | --- |
| None | single bins | Raw detail, e.g. to find a resonance frequency |
| 1/24 octave | 3 % of $f$ | Fine detail, modes in the bass |
| 1/12 octave (default) | 6 % | Detailed but readable |
| 1/6 octave | 12 % | EQ decisions (the [EQ suggestion](eq-suggestion.md) always works on 1/6 octave) |
| 1/3 octave | 23 % | Overall tonal balance, comparable to many RTA displays |

Hearing resolves frequency roughly in critical bands, about 1/4 to 1/3 octave wide over most of the range. Details much narrower than that are hardly audible as tonal colour.

> Smoothing changes only what is drawn. It doesn't make a noisy measurement better: see [SNR and averaging](signal-to-noise.md).

## See also

- [Frequency and octaves](frequency-and-octaves.md)
- [Frequency response](frequency-response.md)
