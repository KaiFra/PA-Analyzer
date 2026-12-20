# Frequency weighting A, C and Z

Hearing is much less sensitive in the deep bass and the extreme treble, especially at moderate levels. Frequency weightings filter the signal before the level is computed, so that the number matches the loudness or the hearing risk better.

## The curves

**A weighting** follows the ear's sensitivity at moderate levels (roughly the 40 phon contour). It ignores much of the bass: -19 dB at 100 Hz, -30 dB at 50 Hz. It is the basis of hearing protection rules and noise limits.

**C weighting** is almost flat (-3 dB at about 31.5 Hz and 8 kHz). It is used for peaks and to judge bass-heavy sound, where the ear is closer to flat at high levels.

**Z weighting** is no weighting at all (zero).

## Formulas (IEC 61672-1)

$$
R_A(f) = \frac{12194^2\, f^4}{(f^2 + 20.6^2)\, \sqrt{(f^2 + 107.7^2)(f^2 + 737.9^2)}\, (f^2 + 12194^2)}
$$

$$
R_C(f) = \frac{12194^2\, f^2}{(f^2 + 20.6^2)(f^2 + 12194^2)}
$$

$$
A(f) = 20 \log_{10} R_A(f) + 2.00\,\text{dB} \qquad C(f) = 20 \log_{10} R_C(f) + 0.06\,\text{dB}
$$

The constants normalize both to 0 dB at 1 kHz. The poles at 20.6 Hz, 107.7 Hz, 737.9 Hz and 12.2 kHz are the corner frequencies of the analog filters the standard describes.

| Frequency | A | C |
| --- | --- | --- |
| 31.5 Hz | -39.4 dB | -3.0 dB |
| 63 Hz | -26.2 dB | -0.8 dB |
| 125 Hz | -16.1 dB | -0.2 dB |
| 250 Hz | -8.6 dB | 0.0 dB |
| 1 kHz | 0 dB | 0 dB |
| 4 kHz | +1.0 dB | -0.8 dB |
| 8 kHz | -1.1 dB | -3.0 dB |

## How the app filters

The analog poles become digital first-order sections with the bilinear transform. At 44.1 and 48 kHz the digital filter is within 0.1 dB of the standard up to 5 kHz and within the class 1 tolerances up to 16 kHz.

## dB(A) against dB(C) at a concert

The difference between C and A level says how much of the energy is bass. With modern dance music LCeq is often 10 to 15 dB above LAeq. A limit in dB(A) alone allows a lot of bass, which is why rules for events also limit the C-weighted peak (see [DIN 15905-5](din-15905.md)).

## See also

- [Sound level meter](sound-level.md)
- [Octave and 1/3-octave bands](octave-bands.md)
