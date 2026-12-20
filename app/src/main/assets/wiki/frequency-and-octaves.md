# Frequency and octaves

Hearing works on ratios: 100 Hz to 200 Hz sounds like the same step as 1 kHz to 2 kHz. That is why all frequency axes in the app are logarithmic and why bands, smoothing and EQ widths are given in octaves.

## Octaves and decades

An **octave** is a doubling of the frequency, a **decade** a factor of ten (3.32 octaves). The distance between two frequencies in octaves is

$$
n = \log_2 \frac{f_2}{f_1}
$$

The audible range, 20 Hz to 20 kHz, spans 10 octaves. On a logarithmic axis each octave gets the same width, so the bass is as visible as the treble.

## Fractional octaves

A $1/b$-octave band around a centre frequency $f_m$ reaches from

$$
f_\text{low} = f_m \cdot 2^{-1/(2b)} \qquad \text{to} \qquad f_\text{high} = f_m \cdot 2^{1/(2b)}
$$

Its width grows with frequency: a 1/3-octave band is 23 % of its centre frequency wide, so 4.6 Hz at 20 Hz but 4.6 kHz at 20 kHz. Fractional octaves appear in [smoothing](smoothing.md), [octave bands](octave-bands.md) and the bandwidth of [EQ filters](eq-filters.md).

## Wavelength

Sound travels at about $c = 343\,\text{m/s}$ (at 20 °C). The wavelength is

$$
\lambda = \frac{c}{f}
$$

| Frequency | Wavelength |
| --- | --- |
| 50 Hz | 6.9 m |
| 100 Hz | 3.4 m |
| 1 kHz | 34 cm |
| 10 kHz | 3.4 cm |

Objects much smaller than a wavelength hardly affect the sound; objects much larger reflect and shade it. That is why the bass fills the whole room, and why [room modes](room-modes.md) appear where room dimensions are a few half wavelengths.

## Notes

The [live spectrum](live-spectrum.md) names the nearest note of the equal-tempered scale (A4 = 440 Hz). One semitone is 1/12 octave, one cent 1/100 semitone:

$$
n = 69 + 12 \log_2 \frac{f}{440\,\text{Hz}}
$$

$n$ is the MIDI note number (69 = A4, 60 = C4). The deviation from the nearest note in cents is $100\,(n - \operatorname{round}(n))$.

## See also

- [Smoothing](smoothing.md)
- [Octave and 1/3-octave bands](octave-bands.md)
- [Decibels and levels](decibels.md)
