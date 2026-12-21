# Reverberation time

After a sound stops, a room keeps sounding while the reflections die away. The reverberation time RT60 is how long the sound takes to decay by 60 dB, roughly from loud to inaudible. It decides whether a room sounds dry or reverberant and how clear speech and music come across.

## What you see

- **RT60** from T30 (or T20): the reverberation time in seconds.
- **EDT** (early decay time): the first 10 dB of the decay, scaled to 60 dB.
- Per octave band (63 Hz to 8 kHz) and as "Overall": the mean of 500 Hz and 1 kHz ("T30 mid", ISO 3382-1).

| Room | Typical RT60 (mid) |
| --- | --- |
| Living room | 0.3 to 0.5 s |
| Club, bar | 0.6 to 1.2 s |
| Multi-purpose hall | 1.2 to 2 s |
| Church | 2 to 6 s |

For amplified music shorter is easier: below about 1.2 s the sound stays clear. Long reverberation in the bass makes it boomy.

## The decay curve

The app measures the [impulse response](impulse-response.md) $h(t)$ with a sweep (silence after it at least 3 s, so the decay is recorded) and filters it into octave bands. Squaring and integrating it backwards from the end gives the **Schroeder decay curve**, the average of infinitely many interrupted-noise decays:

$$
E(t) = \int_t^{\infty} h^2(\tau)\, d\tau \qquad L(t) = 10 \log_{10} \frac{E(t)}{E(0)}
$$

A straight line is fitted to $L(t)$ in a range below the start, and its slope $m$ (dB per second) is extrapolated to 60 dB:

| Value | Range of the fit |
| --- | --- |
| EDT | 0 to -10 dB |
| T20 | -5 to -25 dB |
| T30 | -5 to -35 dB |

$$
T = \frac{-60\,\text{dB}}{m}
$$

## Noise

Background noise doesn't decay, so it would bend the curve and make the reverberation look longer. Following Lundeby et al. (1995) the app estimates the noise floor behind the decay, fits a line to the decay above it, and iterates until their crossing point settles. The impulse response is cut there, and the energy the noise hides is added back from the fitted line. A value is only given when the decay starts at least 10 dB further above the noise than its range needs: 45 dB of dynamic range for T30, 35 dB for T20.

## The physics

In a diffuse field the sound energy decays exponentially; each reflection removes a share $\alpha$ (the absorption coefficient) of the energy. Sabine's formula relates the reverberation time to the room volume $V$ and the absorption area $A = \sum_i \alpha_i S_i$:

$$
T_{60} = 0.161\,\frac{\text{s}}{\text{m}} \cdot \frac{V}{A}
$$

Large rooms reverberate longer, absorbing surfaces (curtains, audience, upholstered seats) shorten it. An audience can halve the reverberation time of an empty hall. Most materials absorb little bass, so RT60 is usually longest at low frequencies.

**EDT** reacts more to the direct sound and early reflections: near the speaker it is shorter than T30, far away about equal. It matches the perceived reverberance better.

## See also

- [Clarity and definition](clarity.md)
- [Room map](room-map.md)
- [Room modes](room-modes.md)
