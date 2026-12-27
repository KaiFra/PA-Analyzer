# Reading the results

The Results page draws everything the sweep revealed in one chart with one dB axis: the frequency response (**Fundamental**), the distortion (**THD**, **H2** to **H10**) and **rub & buzz**. Tap a chip below the chart to show or hide a curve, tap the chart for a cursor.

## One axis for everything

Distortion and rub & buzz are drawn at their **absolute** level: the fundamental plus their level relative to it, like in a spectrum. A THD curve 40 dB below the fundamental means 1 % distortion. The cursor chips show the relative values:

- **Fundamental**: level in dB (re digital full scale, see [Decibels and levels](decibels.md)).
- **THD, H2 to H10 and R&B**: relative to the fundamental, in dB or in %, as chosen under Settings, Appearance, *Distortion in*.

The horizontal axis is the **excitation frequency**: the frequency the speaker was playing. A point of H3 at 100 Hz is the 300 Hz overtone produced while the sweep played 100 Hz.

## The curves

| Curve | What it shows | Article |
| --- | --- | --- |
| Fundamental | Level of the whole chain against frequency | [Frequency response](frequency-response.md) |
| THD | All harmonics together (H2 up to the chosen order) | [Harmonic distortion](harmonic-distortion.md) |
| H2 to H10 | Each harmonic on its own | [Harmonic distortion](harmonic-distortion.md) |
| R&B RMS, R&B peak | Energy far above the excitation frequency | [Rub and buzz](rub-and-buzz.md) |
| R&B noise | The same measure applied to background noise | [Rub and buzz](rub-and-buzz.md) |

## What to look at first

1. The quality figures under the **i** button: [IR SNR, input level and delay](measurement-quality.md). A noisy measurement makes every curve unreliable.
2. The fundamental: roll-off in the bass and treble, peaks and dips.
3. THD in the bass: rises as the speaker approaches its excursion limit.
4. Rub & buzz above its noise curve: a mechanical problem.

> The analysis settings (wrench) change [smoothing](smoothing.md), [IR window](ir-window.md), the number of harmonics and the rub & buzz order. The recording is stored, so changing them analyses the same measurement again.

## See also

- [Exponential sine sweep](sweep.md)
- [Comparing measurements](compare.md)
- [Averaging positions](position-average.md)
