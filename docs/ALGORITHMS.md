# How the measurements work

The signal processing lives in the pure Kotlin module `:dsp` and is unit-tested on the JVM
(`./gradlew :dsp:test`). This page explains the methods behind the tools added in 0.5.

## Sound level meter (`SoundLevelMeter`, `FrequencyWeighting`, `LevelLog`)

- **Frequency weighting**: A and C weighting after IEC 61672-1, built from the analog poles
  (20.6 Hz, 107.7 Hz, 737.9 Hz, 12.2 kHz) as first-order sections with the bilinear transform.
  At 44.1/48 kHz the digital filter is within 0.1 dB of the standard up to 5 kHz and inside the
  class 1 tolerances up to 16 kHz. Z means unweighted.
- **Time weighting**: exponential averaging of the squared signal with 125 ms (Fast) or 1 s
  (Slow). Fast decays at 34.7 dB/s as the standard requires.
- **Leq and peak**: energy averages per reading interval and since start; LCpeak is the largest
  absolute C-weighted sample.
- **Calibration**: levels are referred to a sine, so a full-scale sine reads the calibration
  offset (default 120 dB, a rough guess for phone microphones). "Calibrate to reference" shifts
  the offset so the meter shows the level of a calibrator or a reference meter. The offset is
  stored per microphone and microphone processing (`AudioSetup.microphoneKey`). A new one also
  shifts the seconds this microphone has logged.
- **DIN 15905-5 log**: readings are collected into seconds. The rating level is the LAeq over
  30 minutes (limit 99 dB(A)), the peak limit is 135 dB(C). The log keeps the moving 30-minute
  LAeq and the 30-minute assessment blocks, which start on the full and the half hour (local
  time). When measuring away from the loudest audience position, the correction K1 (difference
  measured beforehand with pink noise) is added. Seconds without readings are listed as gaps
  (from two in a row); averages cover only what was measured. CSV export holds seconds, blocks
  and gaps.

A phone microphone is no class 1 or class 2 instrument. The log is a good guide for the mixing
desk, not a certified measurement.

## 1/3-octave bands (`OctaveBands`)

Band centres and edges follow IEC 61260-1 (base 10, G = 10^0.3). Band levels are computed from
the live analyzer's multi-resolution spectrum: the power of all points inside a band is summed
and divided by the window's equivalent noise bandwidth (Hann 1.5, Blackman-Harris 2.0, flat top
3.8 bins), so a sine reads its level and broadband noise its true band power. Narrow low bands
without a point take the nearest point scaled to the band width.

## Sub/top time alignment (`TwoSweepPlan`, `TimeAlignmentAnalyzer`)

One playback holds a sweep on the first channel (sub), then the same sweep on the second
(top). Both travel over the same Bluetooth link, so its latency cancels out. Both impulse
responses are cut from the recording on the same time base and windowed identically (250 ms),
so their phase difference is the acoustic one.

The crossover is where the sub's (1/6-octave smoothed) response falls below the top's
(30-500 Hz). Around it (one octave), every delay in ±20 ms (20 µs steps) and both polarities are
tried; the score is the summation efficiency Σ|H₁ + s·H₂·e^(−jωτ)|² / Σ(|H₁| + |H₂|)², 1 when
both add perfectly. Several delays one period apart score almost the same; of those within 2 %
of the best, the one closest to the difference of the arrival times is suggested. The result
names the source to delay, the delay (also in metres), whether to invert the top, and the summed
response before and after.

## Feedback finder (`FeedbackFinder`)

On every live spectrum, local maxima are compared with the median of their ±1/3-octave
surroundings (leaving out ±1/24 octave). Peaks 15 dB above it (adjustable) are tracked from
spectrum to spectrum (same frequency within 1/24 octave). A peak that stays 0.3 s and does not
decay (a struck note decays, feedback stays or grows) counts as ringing. Each frequency gets a
notch suggestion (peak filter, Q 10, −6 dB) that gets 3 dB deeper each time the frequency rings
again, down to −12 dB. Short blips, decaying notes, glides and broad bumps are ignored.

## Stepped measurement and maximum level (`StepPlan`, `StepSeries`, `SweepSteps`)

A measurement is repeated while one parameter changes: the level rises (e.g. -30 to 0 dBFS in
3 dB steps), or the same level is repeated with pauses (thermal compression). Each step is
handed to `StepSeries` as a `StepObservation`: the response relative to the drive and the
metrics the measurement computes itself. Compression is the median level lost against the
first step, overall and below 200 Hz / 200 Hz-2 kHz / above 2 kHz. For sweeps, THD is the
energy average over the swept range (and the worst single frequency); H2-H5 and rub & buzz
(RMS and peak) are the highest value at any frequency; the output level is
drive + mean response 200 Hz-2 kHz + the sound level meter's calibration (SPL of a full-scale
sine). For multitones, the distortion between the tones overall and at the worst tone. After
every step the plan's limits (a list of `StepLimit`, any `StepMetric` of the measurement) are
checked; once one is reached, or the microphone clips, `nextLevel()` returns null and no louder
step is played.

**Noise.** A limit only sees the part of a metric that is certainly not noise
(`StepObservation.certain`). For sweeps, `PreparedMeasurement.noiseOnly()` repeats the silence
before the sweep, and the one from 1 s after it, (forwards and backwards in turn) to the length
of the recording and sends each through the same deconvolution and harmonic windows, averaged
over four places of the impulse response. A third reading puts the same windows into the end of
the sweep's own impulse response, which has heard only the noise during the sweep, but also the
room's decay. In each, the larger of the value smoothed like the curve and over one octave is
taken; per frequency the lowest of the three counts, so a voice before or after the sweep hides
nothing. For multitones, the noise of the silent periods is scaled down to what differs between
the periods of the tone when it is more than twice that. Averages (THD, multitone distortion)
count when they are at least twice their noise-only reading, otherwise only their part from
frequencies clearly above the noise counts. Worst values are the highest among the frequencies
clearly above their own noise: + 10 dB for THD and H2-H5 (a narrow band fluctuates), + 6 dB for
rub & buzz RMS and multitone tones, + 18 dB for the rub & buzz peak (6 dB and 12 dB crest). In
simulated rooms with a linear speaker no limit was reached.

**Disturbances** (`StepSeries.disturbed`, `StepTries`). A step is measured again, at most three
times, when its signal-to-noise ratio (sweep: peak of the impulse response over its noise;
multitone: tones over everything that differs between the periods) falls 10 dB short of the
expected one, or 3 dB if the step reaches a limit other than compression (gain that gives in
during the signal lowers the ratio by itself). Expected is the ratio of the step before, plus
the rise of the output while the background noise sets it. The first step is compared with the
silence around the signal, by 10 dB. A coherent part of the response (1/12 octave) more than 10
dB plus the level step below the step before is a dropout. A dropout in the first step shows
only against the second one; the series then begins again, once. Two tries that agree within 3
dB count as they are (the one that reaches a limit, if only one does), else the one with the
best ratio, unless the last try failed altogether. Recordings without a sweep (peak less than 6
dB above the largest noise sample) or cut off count as failed; digital silence ends the series.

With fine steps the step halves (down to 0.5 dB) once a value passes half its limit or the
next step would pass the output target. The summary
gives the last clean step and, per limit, where it was crossed, interpolated linearly between
the steps around it (or at the later one, if the earlier was over the limit from noise alone). The
series keeps its observations: `replace()` puts a step measured again
in place, `withPlan()` applies changed limits, and both evaluate the whole series anew. It can go
on after an interruption with the same signal; `StepPlan.continuedAs()` says what may change.

## Multitone distortion (`MultitoneSignal`, `MultitonePlayback`, `MultitoneAnalyzer`)

- **Signal**: tones at $f_i = k_i f_s / N$, $N$ a power of two (one period), $R$ per octave from the start frequency, each rounded to the nearest **odd** bin so even-order products fall between the tones. Equal amplitudes (pink). Phases: 16 pseudo-random sets with fixed seeds, the one closest to the crest factor target; if all are above it, the lowest is improved with the clipping algorithm (clip at 2 x RMS, keep the phases at the tone bins, impose the amplitudes again). Sparse log-spaced tones reach about 10.5 dB at best.
- **Sequence**: lead, 2 silent periods (noise), gap, 1 + M periods of tone plus 0.2 s guard, tail; the recording runs 1.5 s longer for output latency.
- **Onset**: 5 ms RMS blocks; threshold halfway in dB between the 10th and 90th percentile; the first quarter second mostly above it.
- **Clock offset**: coarse ratio from the FFT cross-correlation of the first and last analysed period (search up to 2000 ppm, parabolic peak). Refined twice from the phase advance of every tone between consecutive periods (weighted least squares, $\delta = -\sum w s_i k_i / (2\pi \sum w k_i^2)$), the first pass only with tones that can't wrap. Resampling with a Kaiser-windowed sinc (48 taps, beta 8, 512 interpolated phases).
- **Analysis**: per period FFT without window; mean spectrum (fundamental and distortion), spread between periods (non-coherent part), noise power of the silent periods divided by M. Band level of tone $i$: all unexcited bins between tones $i-1$ and $i+1$. TMD over all unexcited bins from the first to the last tone. Spectrum view: highest unexcited bin per 1/96 octave.
- **Checks**: input clipping, weak correlation, tones changing between periods (spread at the tones above 1e-4 and 10 x the noise), distortion that does not repeat (spread between the tones above 4 x noise and 30 % of the distortion), distortion within 3 dB of the noise.

## Live transfer function (`DelayFinder`, `LiveTransferFunction`)

Dual-channel FFT of the phone's own audio (reference) and the microphone. The delay between
them (Bluetooth plus sound travel) is found with the phase transform cross-correlation
(GCC-PHAT), which weights all frequencies equally and so works with music. With the delay
removed, Hann-windowed blocks (16384 samples, 50 % overlap) are averaged into the cross and
auto spectra. The transfer function is H₁ = S_xy / S_xx, smoothed to 1/6 octave, with the
coherence |S_xy|² / (S_xx·S_yy) showing where the estimate can be trusted (points below 0.6 are
hidden).

## Sending EQ to a mixer (`OscMessage`, `OscClient`, `MixerEq`)

OSC 1.0 over UDP to Behringer X32/Midas M32 (port 10023) and X Air (XR12/16/18, port 10024).
EQ parameters are floats 0..1: frequency logarithmic 20 Hz-20 kHz, gain linear ±15 dB, Q
logarithmic 10-0.3, all quantized to the mixer's steps. Channels have 4 bands, buses and the
main mix 6. The high-pass goes to the preamp low cut on channels, elsewhere to band 1 (low cut).
Filters that don't fit are dropped (the weakest first) and the remaining bands set flat. The
mapping follows the published X AIR protocol and the community X32 OSC documentation; it has not
been tested on every mixer model.

The Behringer WING (`WingEq`, port 2223) takes plain values (Hz, dB, Q) and text for enums. Its
standard EQ (`mdl` STD) has a low and a high band (`l`, `h`: bell or shelf) around 4 bells on
channels and 6 on buses and mains. Shelves go to the low or high band; bells fill the bands
between them by frequency and use the low and high band only when those are full. The high-pass is
the channel's low cut (`flt/lc`, 24 dB/oct); on buses and mains it is the low band as LR24. The
WING gives up another band for a cut that steep. The documentation doesn't say which one; band 1
is assumed and left empty. The mapping follows "WING Remote Protocols" (P.-G. Maillot, firmware
3.0.5) and has not been tested on a WING.

`MixerEq.send` asks the mixer who it is, sends the settings, reads each one back and sends those
that don't match again, up to three rounds and 10 s. What is still missing then is reported. On
the WING the EQ model is sent and confirmed first, as the other models use the same addresses for
other things.

## PDF report (`PdfDocument`, `ReportRenderer`)

A small PDF 1.4 writer (vector graphics, standard Helvetica fonts, WinAnsi text) and a layout
that flows headings, text, tables and charts onto A4 pages with page numbers. No Android
dependency, so reports are tested on the JVM like the rest of the analysis.
