# Wiki

What every result of Audio Analyzer means, how the app computes it and the physics behind it. Each tool links here with the **?** button in its top bar. The articles are also readable on GitHub.

## Basics

- [Decibels and levels](decibels.md) - dB, dBFS and dB SPL, and how levels add up
- [Frequency and octaves](frequency-and-octaves.md) - Logarithmic frequency axis, octaves, bands and notes
- [FFT, resolution and windows](fft-and-windows.md) - How a spectrum is computed and what limits it
- [Signal-to-noise ratio and averaging](signal-to-noise.md) - Why louder and longer measurements are cleaner
- [Impulse response and transfer function](impulse-response.md) - The two descriptions of a linear system
- [Audio settings](audio-setup.md) - Output, input, sample rate and processing for all tools

## Databases

- [Measurement databases](database.md) - Objects, measurements of every tool, comparing and the database file

## Frequency response

- [Reading the results](results.md) - What each curve on the Results page shows
- [Exponential sine sweep](sweep.md) - The test signal and why it separates distortion from the response
- [Deconvolution](deconvolution.md) - From the recording to the impulse response
- [IR window (gating)](ir-window.md) - Removing reflections, and the price in the bass
- [Frequency response](frequency-response.md) - The fundamental curve: level against frequency
- [Harmonic distortion and THD](harmonic-distortion.md) - Overtones a speaker adds, and where they come from
- [Rub and buzz](rub-and-buzz.md) - Rattles, rubbing voice coils and other high-order distortion
- [Smoothing](smoothing.md) - Fractional-octave averaging of a curve
- [Delay, input level and IR SNR](measurement-quality.md) - The quality figures of a measurement
- [Microphone calibration](mic-calibration.md) - Correcting the microphone's own response
- [Network output (UPnP/DLNA)](network-output.md) - Playing the sweep on a Wi-Fi receiver or speaker
- [Averaging positions](position-average.md) - A spatial average for EQ decisions
- [Comparing measurements](compare.md) - Before/after, left/right, and level alignment

## EQ

- [EQ suggestion](eq-suggestion.md) - How the suggested filters are found
- [Target curve](eq-target.md) - Flat, tilt and bass boost
- [Parametric filters](eq-filters.md) - Bell, shelf and high-pass: formulas, Q and bandwidth

## Live

- [Live spectrum](live-spectrum.md) - Real-time analyzer, peak hold, waterfall and note names
- [Microphone processing](mic-processing.md) - Android's audio sources and what they do to the signal
- [Tempo detection (BPM)](bpm.md) - Onset envelope and autocorrelation
- [Tap tempo](tap-tempo.md) - Counting the tempo from taps
- [Octave and 1/3-octave bands](octave-bands.md) - Band levels of the real-time analyzer

## Sound level

- [Sound level meter](sound-level.md) - dB(A), dB(C), Leq, peak and time weighting
- [Frequency weighting A, C and Z](frequency-weighting.md) - Why the meter filters the signal
- [DIN 15905-5](din-15905.md) - Protecting the audience's hearing at events

## Tuning tools

- [Sub/top time alignment](time-alignment.md) - Delay and polarity at the crossover
- [Feedback](feedback.md) - Why systems howl, and how notches help
- [Stepped measurement](stepped.md) - Level steps up to a limit: maximum level, compression, distortion
- [Multitone distortion](multitone.md) - Harmonics and intermodulation with many tones at once
- [Transfer function](transfer-function.md) - Measuring with music: dual-channel FFT and coherence

## Room acoustics

- [Reverberation time](reverberation.md) - RT60, T20, T30 and EDT
- [Clarity and definition](clarity.md) - C50, C80 and D50
- [Room modes](room-modes.md) - Standing waves in the bass
- [Room map](room-map.md) - Heatmaps of a room from many positions

## About the app

- [Licences](licences.md) - Libraries in the app and their licences
