# Frequency response

The frequency response tool plays an exponential sine sweep, records it with the microphone and shows the response of the whole chain (output, amp, speakers, room, mic), the harmonic distortion and rub & buzz in one chart. It has three tabs: **Sweep** (start a measurement), **Results** and [EQ](eq.md).

<p>
  <img src="../screenshots/measure.png" width="200" alt="Sweep tab">
  <img src="../screenshots/results-portrait.png" width="200" alt="Results: fundamental and THD">
  <img src="../screenshots/compare.png" width="200" alt="Comparing before and after EQ">
</p>

## Results

- All curves share one dB axis: distortion and rub & buzz are drawn at their absolute level (fundamental + relative level), like in a spectrum. Tap the chips below the chart to show or hide curves; by default only the fundamental and THD are shown.
- Tap or drag on the chart for a cursor. The chips then show the values at the cursor: the fundamental in dB, distortion and rub & buzz relative to the fundamental, in dB or in % as chosen under **Settings → Appearance → Distortion in**.
- Pinch horizontally to zoom the frequency axis, vertically to zoom the level axis; drag with two fingers to pan; double-tap to reset.
- Turn the phone sideways to view curves: the system bars hide and the curve list moves to a side panel you can hide.
- The wrench holds the **analysis settings**: smoothing (a slider from none to 1/3 octave), IR window, number of harmonics and rub & buzz start order. By default they also apply to new measurements. The raw recording is kept with every measurement, so changing them evaluates it again without measuring again (sweep settings are part of the recording and stay fixed).

What each curve means: [Reading the results](../../app/src/main/assets/wiki/results.md).

<img src="../screenshots/results-landscape.png" width="790" alt="Results in landscape with harmonics and rub &amp; buzz">

## Compare and average

- **Compare**: tick saved measurements in the list and choose **Compare** to draw their fundamental (and THD, when shown) on top of the open measurement, for example before/after EQ, left/right or two venues. The chips show each one's level at the cursor and the difference to the open measurement; tap a chip to remove it. **Align levels** shifts them to the open measurement's level at 200 Hz - 2 kHz.
- **Average several positions**: measure 3-5 spots in the listening area and save each, then tick them in the list of saved measurements and choose **Average**. The positions are aligned in level at 200 Hz - 2 kHz and power-averaged (like REW's RMS average): dips from room reflections at one spot are filled by the others, while resonances of the speaker stay. The average is saved as a new measurement, so the EQ tab can use it.

More: [Comparing measurements](../../app/src/main/assets/wiki/compare.md), [Averaging positions](../../app/src/main/assets/wiki/position-average.md).

## Save, share, import

**Save** puts the measurement into the open [database](database.md), together with its recording; the list button opens the saved frequency responses (open, rename, delete) and imports CSV files. **Share** sends the measurement as CSV (readable by spreadsheets) plus the recording as 32-bit float WAV (for example for Audacity or REW). Import both files together to get a fully re-analysable copy, for example on another phone. Several measurements can be imported at once: every CSV takes the WAV of the same name, and the app says what it left out. Files of the same name from different folders can't be told apart: import them one measurement at a time.

## Sweep settings

<img src="../screenshots/sweep-settings.png" width="200" alt="Sweep settings">

The sweep belongs to this tool (gear in its top bar). Output, channel, input and sample rate are global ([Getting started](getting-started.md#audio-settings)). **Copy settings from last run** takes over the sweep another tool played last.

| Setting | Default | Notes |
| --- | --- | --- |
| Start / end frequency | 20 Hz - 20 kHz | End frequency at most 0.475 × sample rate |
| Duration | 5 s | 1-15 s. Rounded slightly so all harmonics stay phase-synchronous |
| Level | -20 dBFS | Digital level of the sweep; the amplifier volume sets the acoustic level |
| Averages | 1 | Up to 8 sweeps in one stream, aligned and averaged (+3 dB SNR per doubling) |
| Silence before / after | 0.5 s / 1.5 s | Before: noise estimate. After: must cover the room's reverberation |
| IR window¹ | 300 ms | Gating. Short windows (about 10 ms) remove reflections but lose bass resolution |
| Harmonics up to¹ | 5 | THD sums H2 up to this order (max 10) |
| R&B from order¹ | 10 | Rub & buzz counts everything above this multiple of the sweep frequency |
| Smoothing¹ | 1/12 octave | None, 1/24, 1/12, 1/6, 1/3 octave |

¹ Analysis settings: set with the wrench on the Results tab.

How the sweep, the deconvolution and the distortion analysis work: [Exponential sine sweep](../../app/src/main/assets/wiki/sweep.md), [Deconvolution](../../app/src/main/assets/wiki/deconvolution.md), [Harmonic distortion](../../app/src/main/assets/wiki/harmonic-distortion.md), [Rub and buzz](../../app/src/main/assets/wiki/rub-and-buzz.md).
