# Room map

The room map shows how speakers cover a room: walk through the listening area, measure at several spots, and the app draws a heatmap of the level, the reverberation time and the clarity on a floor plan. It also finds the room's low-frequency modes and shows where they are loud and where they cancel.

<p>
  <img src="../screenshots/room-level.png" width="200" alt="Room map: level relative to the average">
  <img src="../screenshots/room-rt60-dark.png" width="200" alt="Room map: reverberation time with point details">
  <img src="../screenshots/room-mode.png" width="200" alt="Room map: level of a room mode">
</p>
<p>
  <img src="../screenshots/room-landscape-dark.png" width="600" alt="Room map in landscape: clarity C80">
</p>

<sub>The screenshots show a simulated hall: speakers at the front, a balcony over the last row (drier and quieter there), modes at 43 Hz across the width and 71 Hz along the depth.</sub>

## Measuring

1. Connect the speakers as for a normal measurement (see [Getting started](getting-started.md#first-measurement)) and set the level with the Frequency response tool first. The room map uses the same level and length unless its settings (gear) say otherwise; **As Measure** goes back to them.
2. Open the **Room map** tile on the welcome page.
3. Choose how the app knows where you are:
   - **Camera** (default where supported): Google Play Services for AR (ARCore) follows the phone with the camera and the motion sensors. Hold the phone upright with the camera facing into the room and walk slowly. The dot and wedge (in the text colour, with a light or dark ring) show where you are and where the camera looks; the small camera image shows what the tracking sees.
   - **Tap on map**: tap your position on the grid (1 square = 1 m). Works on every phone.
4. Optional: stand at the speaker and press **Speaker here**, so the map shows it.
5. At each spot stand still and press **Measure here**. The sweep plays, the room decays in the silence after it (at least 3 s), and the point appears on the map. 5-10 spots spread over the listening area are a good start; more spots give a finer map.

Every room is saved automatically after each point, into the open [database](database.md). Tap the room's name to open another one, start a new one, rename or delete it; the share button exports it as CSV (one row per point and octave band, plus the low-frequency responses), readable by spreadsheets.

### Alignment

Camera positions are relative to where tracking started. If tracking is restarted (gear → **Restart tracking**, a new app start, or after opening a saved room), the map and the camera no longer agree. The status line says so, and **Measure here** asks before it adds a point in the wrong place. Stand on a measured point, tap it and choose **I'm standing here**: the first point shifts the map, a second point a few metres away (at least 1 m) also fixes the rotation. With a single point on the map, the marked speaker is the second spot: stand there and press **Speaker here**. Or start a **New room**. The same applies when points placed by hand are followed by camera points.

Tracking needs light and some visual detail. Plain walls, darkness and fast movement interrupt it; the status line says what to do. Like any visual odometry it drifts a little over long walks (typically a few percent of the distance), so align again on a known point after long walks; one point is enough then. The tool's settings (gear) don't interrupt it; the global settings and the wiki pause it until you return.

## What the map shows

Pick the quantity with the chips above the legend and the frequency range with the chips below:

| Quantity | Meaning | Good to know |
| --- | --- | --- |
| **Level** | How loud the speakers are at each spot, relative to the power average of all spots (dB) | **Overall** is 125 Hz-8 kHz with equal weight per octave, like pink noise. Look for differences of more than ±3 dB. The point details show the absolute level (dB re full scale, with the microphone calibration applied). |
| **RT60** | Reverberation time: how long the room takes to decay by 60 dB (s) | T30 from the decay between -5 and -35 dB; T20 (-5 to -25 dB) when the decay isn't long enough. **Overall** is the mean of 500 Hz and 1 kHz ("T30 mid", ISO 3382-1). |
| **EDT** | Early decay time: the first 10 dB of the decay, scaled to 60 dB (s) | Closer to how reverberant it *sounds*; shorter near the speaker, where the direct sound dominates. |
| **C80** | Clarity for music: energy of the first 80 ms against the rest (dB) | Higher is clearer. Around -2 to +2 dB suits orchestral music; amplified pop and speech want more. |
| **C50** | Clarity for speech: first 50 ms against the rest (dB) | Above 0 dB speech is usually clear. |
| **D50** | Definition: share of the energy in the first 50 ms (%) | Another view of C50: 50 % equals C50 = 0 dB. |

Octave bands (63 Hz-8 kHz) appear when the sweep covered them. With **Level** selected, the room's modes are listed too (e.g. **Mode 43 Hz**): the map then shows the level at that single frequency, so standing waves appear as loud and quiet zones a few metres apart. That is where a sub placement change, a second sub or an EQ cut helps, and where not to put the mixing desk.

The map between the points is interpolated by inverse distance weighting: it passes through every measured value and never leaves their range. Far from all points it fades out, because nobody measured there.

## How it works

- **Impulse response**: the normal sweep measurement (exponential sweep, deconvolution), with the silence after the sweep extended to at least 3 s so the decay of the highest frequencies is recorded. The linear impulse response is taken up to where the harmonic responses would start.
- **Octave bands**: zero-phase filters with the magnitude of a 3rd-order Butterworth band-pass (the IEC 61260 class 1 shape), applied in the frequency domain. Band levels are the mean |H|² over the band, read from the spectrum.
- **Noise and truncation** (Lundeby et al., 1995): the noise floor is estimated behind the decay, a line is fitted to the decay above it, and the two are iterated until their crossing point settles. The impulse response is truncated there and the energy the noise hides is added back from the fitted decay (ISO 3382-1, 5.3.3).
- **Decay curve**: Schroeder backward integration. EDT, T20 and T30 are least-squares line fits to the decay curve in their ranges; a value is only given when the decay starts at least 10 dB further above the noise floor than its range needs (T30 needs 45 dB of dynamic range, T20 35 dB).
- **Clarity and definition**: energy before and after 50 / 80 ms, from the direct sound's onset (the first sample within 20 dB of the peak).
- **Room modes**: every point keeps its response from 20 to 300 Hz (500 ms window, 1/24 octave). Peaks of the power-averaged response that stand out by at least 6 dB within half an octave are listed as modes.
- **Camera tracking**: ARCore's camera pose, projected onto the floor (gravity is known, so up is up). No planes, images or depth are used or stored; only the position.

All signal processing lives in the `:dsp` module and is tested on the JVM: exponential decays with known reverberation time (with and without noise floors, per octave band, with strong direct sound), clarity against the analytic values, a full sweep measurement through a simulated room, the interpolation, the room mode finder, the alignment and the CSV format.

## Limitations

- Phone microphones: reverberation times and clarity are ratios within one measurement, so they don't need a calibrated microphone. Absolute levels do; differences between spots measured with the same phone and settings are fine.
- Reverberation times need dynamic range: 35-45 dB between the decay's start and the background noise. In a noisy room raise the volume, or use a longer or louder sweep (gear → Sweep). Values that can't be evaluated show as "–".
- Very short reverberation (< 0.1 s) and the 63 Hz band in small rooms are at the limit of octave filters (the filter's own ringing).
- Camera tracking works best in lit rooms with some structure. The positions are good enough for a coverage map (a few tens of centimetres), not for surveying.
