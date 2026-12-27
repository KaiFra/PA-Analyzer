# Stepped measurement

A stepped measurement runs the same measurement again and again while one parameter changes, and stops by itself once a limit is reached. Stepped in level it is the **maximum level test**: how loud can the system play before it compresses or distorts? Repeated at one level it shows how the system changes as it warms up.

## What can be stepped

- **Level**: the drive level rises from a start to a stop level, for example -30 to 0 dBFS in 3 dB steps.
- **Repeat**: the same level a given number of times, with a pause between the runs. Compression against the first run is then **thermal compression**, or a limiter that pulls in over time.

The measurement itself is either

- a [synchronized sweep](sweep.md), which gives the frequency response and the [harmonic distortion](harmonic-distortion.md) of every step, or
- a [multitone](multitone.md), which gives the response at the tones and the distortion between them (harmonics and intermodulation). Its signal (crest factor, range, tones per octave, period, averages) is set right in the stepped measurement's settings and is its own; the multitone tool keeps its settings. Its level is the RMS level; the peaks lie a crest factor higher, so the levels stop that far below 0 dBFS.

## Limits

After every step the results are checked against the limits in the list under **Stop at**. **Add limit** adds any result of the measurement; the cross removes one. Once one is reached, the series ends: **the next, louder step is not played**. Stop ends the series at any time, also in the middle of a sweep.

| Limit | What it measures | Sweep | Multitone |
|---|---|---|---|
| Compression | Level lost against the first step, median over frequency | yes | yes |
| Compression < 200 Hz, 200 Hz-2 kHz, > 2 kHz | The same in one frequency range | yes | yes |
| THD | Harmonic distortion, averaged over the swept range | yes | |
| THD worst | Highest THD at any single frequency | yes | |
| H2 to H5 worst | Highest level of that harmonic at any frequency | yes | |
| Rub & buzz | Highest [rub and buzz](rub-and-buzz.md) RMS at any frequency | yes | |
| Rub & buzz peak | Highest rub and buzz peak: impulsive buzz and rattles | yes | |
| Multitone distortion | All distortion between the tones, relative to the tones | | yes |
| Multitone distortion worst | Highest distortion around any single tone | | yes |
| Output level | Level at the microphone in dB SPL | yes | yes |

Limits that don't fit the measurement (THD for a multitone) are kept but not used, so switching between sweep and multitone doesn't lose them. Changing a limit after a series re-evaluates the steps measured so far.

Distortion, harmonics and rub and buzz are relative to the fundamental and shown in dB, or in percent if chosen under Settings, Appearance, **Distortion in**: $L = 20 \log_{10} d$, so -20 dB is 10 %, -40 dB is 1 %. The limit sliders move in 1 dB steps either way.

Rub and buzz rises late and steeply: a loose part or a rubbing voice coil stays silent until the cone moves far enough, then it rattles on every cycle. A rub and buzz peak limit (for example -40 dB) stops the series at the first step where that happens, often before THD or compression show anything.

A distortion value counts only when it is at least twice what the background noise alone would read (the multitone measures its noise floor). In a noisy room the quietest steps then don't stop the series.

A clipping microphone always stops the series, because the results of louder steps would be wrong.

## When a step fails

A step can fail although the speaker is fine: a Wi-Fi dropout of a network speaker, a door slamming, a call. The app then measures the same step again, up to three times, with a short pause. Only when all three fail does the series stop with the reason. The steps so far are kept, and **Continue at** goes on with the failed step; **Start over** begins a new series.

Any step can be measured again later: tap its row in the table. The new result takes its place, and the whole series is checked against the limits anew. Continue works as long as the measurement's signal stays the same; the limits and the stop level may change in between.

**Finer steps near a limit**: once a value passes half its limit (or the next step would pass the output level target), the step size halves, down to 0.5 dB. The last step before the limit is then smaller, which spares the speakers and finds the limit more precisely.

## Compression

A linear system plays 3 dB louder when the signal rises by 3 dB. The response relative to the drive (the transfer function) then stays the same from step to step. Compression is what it loses against the first step:

$$
C(f) = H_\text{dB,1}(f) - H_\text{dB,n}(f)
$$

The app reports the median of $C(f)$ over frequency, overall and in three ranges: below 200 Hz, 200 Hz to 2 kHz and above 2 kHz. That shows whether the bass, mids or treble give up first.

## Distortion

THD is the energy average over the swept range:

$$
\text{THD} = 100\,\% \cdot \sqrt{\frac{1}{N} \sum_{i=1}^{N} 10^{\,\text{THD}_\text{dB}(f_i)/10}}
$$

THD worst, H2 to H5 worst and rub and buzz take the highest value at any frequency instead, because a single resonance or a rattle at one frequency is what matters there. Each of them only counts where it lies clearly above what the background noise would read at that frequency.

## Output level

For a sweep, the output level is the level of the sine at the microphone while the sweep passes 200 Hz to 2 kHz, as the [sound level meter](sound-level.md) would show it, unweighted:

$$
L = L_\text{drive} + \overline{H_\text{dB}} + L_\text{cal}
$$

$L_\text{cal}$ is the level of a full-scale sine from the sound level meter's calibration of the microphone in use. Without one the app uses 120 dB and marks the value as an estimate. For a multitone it is the level of the whole signal: its RMS level, plus the energy average of the response over all tones, plus 3 dB because $L_\text{cal}$ refers to a sine's peak.

## Where the limit lies

- **Clean up to**: the last step before the first one over a limit.
- **Reached at**: where a value crossed its limit, interpolated linearly between the step before and the step that reached it.

## Saving

**Save** stores the whole series as one measurement in the open [database](database.md): compression, distortion, harmonics, rub and buzz and output level over the level (or over time), the values above, and the response and distortion of every step. On the measurement's page the step curves can be switched on; they are coloured from the first to the last step. Each step's own data is kept as well, so series of two speakers can be compared like any other measurements.

## The physics

- **Thermal compression**: the voice coil heats up, its resistance rises (copper: +0.4 % per kelvin), so less current flows at the same voltage. 100 K more means about 3 dB less output. It builds up over seconds to minutes, which the repeat mode shows.
- **Excursion limits**: suspension and magnetic field limit how far the cone can move; [distortion](harmonic-distortion.md) rises in the bass.
- **Amplifier and DSP limiters**: reduce the level on purpose, usually seen as compression without much distortion; clipping amplifiers show sudden distortion.

> High levels can damage speakers and hearing. Start low, stay near the system, and protect your ears.

## See also

- [Harmonic distortion and THD](harmonic-distortion.md)
- [Rub and buzz](rub-and-buzz.md)
- [Multitone distortion](multitone.md)
- [Exponential sine sweep](sweep.md)
- [Sound level meter](sound-level.md)
