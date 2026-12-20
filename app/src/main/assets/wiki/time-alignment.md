# Sub/top time alignment

Subwoofer and top speaker play the same frequencies around the crossover. If their sound arrives at different times, or with opposite polarity, they partly cancel there and the bass gets thin. The alignment tool measures both, and suggests a delay and the polarity that make them add up best.

## The measurement

One playback holds a sweep on the first channel (sub), then the same sweep on the second (top). Both travel over the same Bluetooth link, so its latency cancels out. Both impulse responses are cut from the recording on the same time base with the same 250 ms window, so their phase difference is the acoustic one.

## The physics

Two sources with transfer functions $H_1$ (sub) and $H_2$ (top) add with their phases. Delaying the top by $\tau$ and multiplying by its polarity $s = \pm 1$:

$$
H_\Sigma(f) = H_1(f) + s\, H_2(f)\, e^{-j 2\pi f \tau}
$$

The sum is largest where both phases agree. A time difference $\Delta t$ is a phase difference that grows with frequency:

$$
\Delta\varphi = 360^\circ \cdot f \cdot \Delta t
$$

At a 100 Hz crossover, 2.5 ms (86 cm of path difference) is already 90°; 5 ms is 180°, a cancellation.

## How the delay is found

1. **Crossover**: where the sub's 1/6-octave smoothed response falls below the top's, searched between 30 and 500 Hz.
2. **Score**: around the crossover (one octave), every delay within ±20 ms in 20 µs steps and both polarities are tried. The score is the summation efficiency, 1 when both add perfectly:

$$
\eta(\tau, s) = \frac{\sum_f \left| H_1 + s\, H_2\, e^{-j 2\pi f \tau} \right|^2}{\sum_f \left( |H_1| + |H_2| \right)^2}
$$

3. **Choice**: delays one period apart score almost the same (the phase repeats every $1/f$). Of all delays within 2 % of the best score, the one closest to the difference of the arrival times is suggested, because it also aligns the transients.

The result names which source to delay, the delay in milliseconds and metres ($c\,\tau$), whether to invert the top, and the summed response before and after.

## Good to know

- Measure at the main listening area, not right next to one box. The best delay changes with position; in large venues choose a compromise for the audience area.
- The arrival-time difference alone is not enough: subs and their filters add their own phase shift (group delay), often several milliseconds more than the distance suggests.
- After applying the delay, measure again: the dip around the crossover should be gone.

## See also

- [Impulse response and transfer function](impulse-response.md)
- [Decibels and levels](decibels.md)
