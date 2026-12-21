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
  the offset so the meter shows the level of a calibrator or a reference meter.
- **DIN 15905-5 log**: readings are collected into seconds. The rating level is the LAeq over
  30 minutes (limit 99 dB(A)), the peak limit is 135 dB(C). The log keeps the moving 30-minute
  LAeq and the 30-minute assessment blocks, which start on the full and the half hour (local
  time). When measuring away from the loudest audience position, the correction K1 (difference
  measured beforehand with pink noise) is added. CSV export holds seconds and blocks.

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
energy average over the swept range (and the worst single frequency); the output level is
drive + mean response 200 Hz-2 kHz + the sound level meter's calibration (SPL of a full-scale
sine). After every step the enabled limits (compression, THD, THD worst, multitone distortion,
output level) are checked; once one is reached, or the microphone clips, `nextLevel()` returns
null and no louder step is played. Values within twice their noise-only reading don't count.
With fine steps the step halves (down to 0.5 dB) once a value passes half its limit or the next
step would pass the output target. The summary gives the last clean step and, per limit, where
it was crossed, interpolated linearly between the steps around it.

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

## PDF report (`PdfDocument`, `ReportRenderer`)

A small PDF 1.4 writer (vector graphics, standard Helvetica fonts, WinAnsi text) and a layout
that flows headings, text, tables and charts onto A4 pages with page numbers. No Android
dependency, so reports are tested on the JVM like the rest of the analysis.
