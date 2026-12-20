# IR window (gating)

The IR window decides how much of the [impulse response](impulse-response.md) goes into the frequency response. A long window includes the room's reflections; a short one keeps only the direct sound of the speaker, like a measurement in an anechoic room, but loses detail in the bass.

## How it works

The app cuts the linear impulse response from 3 ms before its peak to the window length after it, with soft (raised cosine) edges over the outer 20 % of each side, and transforms only that part. Everything arriving later, every reflection and the reverberation, is left out.

## The trade-off

A window of length $T$ can't resolve frequencies finer than about

$$
\Delta f \approx \frac{1}{T} \qquad f_\text{min} \approx \frac{1}{T}
$$

Below $f_\text{min}$ the curve is only a smooth guess, because less than one period fits into the window.

| Window | Lowest meaningful frequency | Includes |
| --- | --- | --- |
| 5 ms | 200 Hz | Direct sound only, if the first reflection is later than 5 ms |
| 10 ms | 100 Hz | Direct sound and maybe the floor reflection |
| 50 ms | 20 Hz | Early reflections |
| 300 ms (default) | full range | Most of the room |

To keep the floor bounce out, the window must end before it arrives. Its extra path is

$$
\Delta d = \sqrt{d^2 + (h_s + h_m)^2} - \sqrt{d^2 + (h_s - h_m)^2}
$$

($d$: horizontal distance, $h_s$, $h_m$: height of speaker and microphone) and its delay $\Delta d / c$, 2.9 ms per metre.

## Which one to use

- **Tuning a PA for the audience**: the default (300 ms). The audience hears the room too, and the bass needs a long window anyway. Reduce the influence of single positions with [averaging positions](position-average.md) and [smoothing](smoothing.md).
- **Judging the speaker itself** (on-axis response, crossover, treble balance): a short window (5 to 20 ms) removes the room's comb filters above a few hundred hertz.

The window also applies to the [harmonic windows](harmonic-distortion.md): each harmonic gets at most the IR window, or less where the next harmonic follows sooner.

> Changing the IR window doesn't need a new measurement: the recording is stored, and the wrench on the Results page analyses it again.

## See also

- [Frequency response](frequency-response.md)
- [Impulse response and transfer function](impulse-response.md)
- [Reverberation time](reverberation.md)
