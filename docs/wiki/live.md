# Live spectrum and BPM counter

The **Spectrum** and **BPM counter** tiles in the *Live* group of the welcome page open a real-time spectrum analyzer and a tempo counter. Both listen to the microphone or, chosen as **Source** in their settings (gear), to **Phone audio**: what the phone itself plays, for example music from a streaming app, captured digitally before it goes to the speaker. Phone audio needs Android 10 or newer; Android asks for permission each time (the dialog talks about recording or casting the screen, only the audio is used) and shows a notification while capturing. Apps that block capture stay silent. The capture stops when you leave the tool.

## Spectrum

<p>
  <img src="../screenshots/live.png" width="200" alt="Live spectrum with waterfall">
  <img src="../screenshots/tool-rta.png" width="200" alt="1/3-octave bars">
  <img src="../screenshots/live-settings.png" width="200" alt="Spectrum settings with the global audio path on top">
</p>

- The blue curve is the current spectrum, the orange one the peak hold (*Hold* keeps the maximum until you reset it, *Falling* lets it drop by 12 dB/s; tap the chip to switch). The yellow marker shows the strongest peak with frequency, note name and level, handy for hum, feedback or ringing resonances.
- Below, the waterfall shows the last 15 seconds (newest at the top), coloured with the chart's level range (see the colour bar). Zoom, pan and the cursor work on both together; pinch vertically on the spectrum to change the level range and thus the colours.
- Tap the **FFT** label in the corner to switch to **1/3 octave** or **octave** bars (energy per band, IEC 61260 frequencies), for example for pink-noise measurements.
- The gear opens the settings. On top is the audio path that all tools share, with **Change** to the global settings; phone audio uses only its sample rate. Below are the source and the analyzer's own settings, which apply at once: FFT size, decimations (each one halves the sample rate for the lower octaves: twice the resolution there, for example 2.9 Hz per point below 4.8 kHz with the defaults), window, update interval, averaging and peak hold. The analyzer pauses while the settings are open; zoom and cursor stay. Microphone processing is a global audio setting: *Unprocessed* shows what the microphone really picks up, *Default* or *Microphone* often filter the deep bass and adjust the gain.
- Levels are dBFS for tones: a full-scale sine reads 0 dB. In landscape the spectrum gets the whole screen.

More: [Live spectrum](../../app/src/main/assets/wiki/live-spectrum.md), [Microphone processing](../../app/src/main/assets/wiki/mic-processing.md), [Octave bands](../../app/src/main/assets/wiki/octave-bands.md).

## BPM counter

<p>
  <img src="../screenshots/bpm.png" width="200" alt="BPM counter">
  <img src="../screenshots/bpm-settings.png" width="200" alt="BPM counter settings">
</p>

- **Listen** detects the tempo from the microphone or from phone audio. After about 3 seconds the tempo appears; it updates twice a second and settles over the next few seconds. The circle flashes on every detected beat, the graph shows the hits the app hears, the level meter shows the filtered signal and the noise gate (the line across it).
- **Tap** the circle along with the music. The big number is the average since your first tap, **Recent** the last five taps, **Peak** the highest average of the session. Taps count when your finger touches the screen. Pause for more than 3 seconds and the next tap starts a new session; the finished one is shown as "Previous". The microphone is off while tapping.
- **Filters** (or the gear): presets (*Kick & bass*, the default, works for most pop and dance music; *Hi-hats* for music without strong bass; *Full range* for acoustic music), high-pass and low-pass, the tempo range (narrow it if you get half or double the tempo, for example 120-240 for drum & bass) and a noise gate. Changes apply at once and are remembered; the taps stay while the settings are open.

How the tempo is found: [Tempo detection](../../app/src/main/assets/wiki/bpm.md), [Tap tempo](../../app/src/main/assets/wiki/tap-tempo.md).
