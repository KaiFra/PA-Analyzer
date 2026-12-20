# FFT, resolution and windows

The fast Fourier transform (FFT) splits a block of $N$ samples into $N/2 + 1$ frequencies. It is the basis of every spectrum in the app. Its block length decides how fine the frequency resolution is and how fast the display reacts.

## Discrete Fourier transform

$$
X[k] = \sum_{n=0}^{N-1} w[n]\, x[n]\, e^{-j 2\pi k n / N}
$$

$x[n]$ are the samples, $w[n]$ the window. Bin $k$ belongs to the frequency $f_k = k\, f_s / N$, where $f_s$ is the sample rate.

## Resolution and time

The bins are spaced by

$$
\Delta f = \frac{f_s}{N} \qquad T = \frac{N}{f_s} = \frac{1}{\Delta f}
$$

Finer resolution needs a longer block. At 48 kHz with $N = 4096$: $\Delta f = 11.7$ Hz and $T = 85$ ms. That is plenty in the treble but coarse in the bass, where 11.7 Hz is a third of an octave at 40 Hz. The [live spectrum](live-spectrum.md) therefore halves the sample rate for the lower octaves (decimation): with the same $N$, each halving doubles the resolution there.

## Leakage and windows

The FFT assumes the block repeats forever. A tone that doesn't fit a whole number of periods into the block has a jump at the block edges and its energy leaks into neighbouring bins. A **window** fades the block in and out to reduce this. The app offers three:

| Window | Main lobe | Highest side lobe | Good for |
| --- | --- | --- | --- |
| Hann | 4 bins | -31 dB | All-round |
| Blackman-Harris (4 term) | 8 bins | -92 dB | Quiet tones next to loud ones (default) |
| Flat top | 10 bins | -93 dB | Exact levels of tones |

Each is a sum of cosines, for example Hann:

$$
w[n] = 0.5 - 0.5 \cos\frac{2\pi n}{N}
$$

## Levels of tones and noise

The app scales spectra so that a sine reads its own level (a full-scale sine reads 0 dBFS):

$$
L_k = 20 \log_{10} \frac{2\,|X[k]|}{\sum_n w[n]}
$$

Noise spreads over all bins, so its level per bin depends on $\Delta f$ and on the window's **equivalent noise bandwidth** (ENBW: Hann 1.5 bins, Blackman-Harris 2.0, flat top 3.8). That is why band levels ([octave bands](octave-bands.md)) correct by the ENBW, and why a noise floor looks lower with a longer FFT while tones stay put.

## See also

- [Live spectrum](live-spectrum.md)
- [Impulse response and transfer function](impulse-response.md)
- [Frequency and octaves](frequency-and-octaves.md)
