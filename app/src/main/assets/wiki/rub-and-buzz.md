# Rub and buzz

Rattles, a voice coil rubbing on the magnet, loose parts, air leaks and buzzing grilles produce short, sharp sounds at frequencies far above the tone that excites them. The harmonic analysis up to H10 can't see them. Rub and buzz measures this high-order, often impulsive energy.

## What you see

- **R&B RMS**: energy above the cut-off order, relative to the fundamental.
- **R&B peak**: the largest instantaneous value of that energy, relative to the fundamental's RMS. Impulsive defects show a peak far above the RMS.
- **R&B noise**: the same measure applied to the background noise recorded before the sweep.

Values far above the noise curve point to a mechanical problem. Values on the noise curve are just noise.

## How it is measured

A **tracking high-pass**: the recording is cut into frames of about 85 ms (a quarter frame apart, Hann window). In each frame the sweep plays a known frequency range $f_\text{low}$ to $f_\text{high}$. Everything above

$$
f_c = m \cdot f_\text{high}
$$

up to 20 kHz is the residual; $m$ is the start order (default 10, analysis settings). Per frame:

$$
\mathrm{R\&B}_\text{RMS} = 10 \log_{10} \frac{\sum_{f > f_c} |Y(f)|^2}{\sum_{f \approx f_\text{sweep}} |Y(f)|^2}
$$

For the peak value, only the residual bins are transformed back to a time signal (the window divided out in the middle half of the frame), and its largest absolute value $\hat{r}$ is compared with the fundamental's RMS:

$$
\mathrm{R\&B}_\text{peak} = 20 \log_{10} \frac{\hat{r}}{\mathrm{RMS}_\text{fundamental}}
$$

The noise curve uses the averaged spectrum of the silence before the sweep, put through the same residual band and divided by the same fundamental power, frame by frame.

## Why high orders

A defect that touches only at the extreme of each movement acts like a click once or twice per period. A train of clicks has a spectrum full of high harmonics, decaying slowly with order. Normal nonlinearities of a speaker ([Bl, stiffness](harmonic-distortion.md)) produce mostly low orders that fall off quickly. Above about the 10th order the defect dominates. The **crest factor** (peak over RMS) is high for clicks and about 3 dB for noise or a sine.

## Good to know

- Rub and buzz appears mostly in the bass, where the cone moves furthest; sweep the range where the speaker works hard.
- Background noise counts as rub and buzz. In a noisy room compare with the noise curve, raise the level or measure closer.
- A high start order sees only the most impulsive defects; a low one (5) also catches milder ones but mixes in ordinary distortion.

## See also

- [Harmonic distortion and THD](harmonic-distortion.md)
- [Reading the results](results.md)
