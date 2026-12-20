# Octave and 1/3-octave bands

Instead of thousands of FFT bins, a band analyzer shows one bar per octave or per third of an octave, like the classic RTA (real-time analyzer) and graphic equalizers. The bands have equal width on the logarithmic frequency axis, matching hearing.

## Band frequencies

The bands follow IEC 61260-1 in the base-10 system: with the octave ratio $G = 10^{3/10} \approx 1.995$, the exact centre frequencies of 1/3-octave bands are

$$
f_m = 1000\,\text{Hz} \cdot G^{\,n/3} \qquad n = \dots, -1, 0, 1, \dots
$$

and the band edges

$$
f_1 = f_m \cdot G^{-1/(2b)} \qquad f_2 = f_m \cdot G^{1/(2b)}
$$

with $b = 3$ for third octaves and $b = 1$ for octaves. They are labelled with nominal values: 25, 31.5, 40, 50, 63, 80, 100, 125, 160, 200, 250 Hz and so on, the same steps every decade.

## Band levels from the spectrum

A band's level is its power: all spectrum points inside the band are summed. Because each point of a windowed FFT also collects the noise of its neighbours, the sum is divided by the window's equivalent noise bandwidth (ENBW, see [FFT and windows](fft-and-windows.md)):

$$
L_\text{band} = 10 \log_{10}\left( \frac{1}{\mathrm{ENBW}} \sum_{f_1 \le f_k < f_2} 10^{L_k/10} \right)
$$

So a sine inside a band reads its own level, and broadband noise reads its true power in the band. Narrow low bands that contain no FFT point take the nearest point's level, scaled by the ratio of band width to bin width.

## Reading bands

- **Pink noise** (equal power per octave) gives equal bars: the usual reference for tuning with an RTA.
- **White noise** (equal power per hertz) rises by 3 dB per octave, because each band is wider in hertz than the one below.
- Music has falling bars towards the treble; a flat RTA display on music usually means too much treble.

## See also

- [Frequency and octaves](frequency-and-octaves.md)
- [Live spectrum](live-spectrum.md)
- [Frequency weighting A, C and Z](frequency-weighting.md)
