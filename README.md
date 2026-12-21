# Audio Analyzer

(Formerly PA Analyzer, now with the BPM Counter built in.)

Android app for measuring a PA system with your phone: it plays an exponential sine sweep over Bluetooth, records it with the microphone and shows, in one chart,

- **Fundamental**: frequency response of the whole chain (Bluetooth, amp, speakers, room, mic)
- **Distortion**: THD and the individual harmonics H2…H10
- **EQ suggestions**: parametric EQ settings (bells, shelves, a high-pass) to type into your mixer or speaker processor
- **Live spectrum**: a real-time analyzer with waterfall for the microphone or for what the phone plays
- **BPM counter**: the tempo of the music, detected from the microphone or the phone's audio, or tapped along
- **Sub/top alignment**: delay and polarity for sub and tops from one stereo sweep sequence
- **Max level test**: sweeps at rising levels until the PA compresses or distorts
- **Feedback finder**: ring out monitors, with notch filters to set
- **Sound level meter**: LAeq, LCpeak and a 30-minute log after DIN 15905-5
- **Transfer function**: what the phone plays against what the mic hears, live with music
- **RTA bars**: the live spectrum in 1/3-octave or octave bands
- **Send EQ to the mixer** (Behringer X32 / X Air over Wi-Fi) and a **PDF report**
- **Rub & buzz**: energy far above the excitation frequency (default: above the 10th harmonic), RMS and peak, with a noise-floor reference, to find rattles, rubbing voice coils and loose parts
- **Room map**: walk through the room and measure at several spots; the app tracks where you are with the camera and draws heatmaps of level, reverberation time (RT60, EDT), clarity (C80, C50, D50) and room modes
- **Wiki**: what every result means and how it is computed, with the maths and physics behind it, one tap away from each tool

<p>
  <img src="docs/screenshots/home.png" width="200" alt="Welcome page with the tools">
  <img src="docs/screenshots/results-portrait.png" width="200" alt="Results: fundamental and THD">
  <img src="docs/screenshots/live.png" width="200" alt="Live spectrum with waterfall">
  <img src="docs/screenshots/bpm.png" width="200" alt="BPM counter">
  <img src="docs/screenshots/compare.png" width="200" alt="Comparing before and after EQ">
  <img src="docs/screenshots/eq.png" width="200" alt="EQ suggestion">
  <img src="docs/screenshots/measure.png" width="200" alt="Measure page">
  <img src="docs/screenshots/settings.png" width="200" alt="Settings page">
</p>
<p>
  <img src="docs/screenshots/tool-align.png" width="200" alt="Sub/top alignment">
  <img src="docs/screenshots/tool-stepped.png" width="200" alt="Stepped measurement">
  <img src="docs/screenshots/tool-feedback.png" width="200" alt="Feedback finder">
  <img src="docs/screenshots/tool-spl.png" width="200" alt="Sound level meter">
  <img src="docs/screenshots/tool-transfer.png" width="200" alt="Live transfer function">
  <img src="docs/screenshots/tool-rta.png" width="200" alt="1/3-octave bars">
  <img src="docs/screenshots/tool-mixer.png" width="200" alt="Send EQ to the mixer">
</p>
<p>
  <img src="docs/screenshots/results-landscape.png" width="790" alt="Results in landscape with harmonics and rub &amp; buzz">
</p>

Dark mode (Settings → Appearance: System, Light or Dark). Every screenshot also exists as `*-dark.png` in [docs/screenshots](docs/screenshots).

<p>
  <img src="docs/screenshots/home-dark.png" width="200" alt="Welcome page, dark">
  <img src="docs/screenshots/results-portrait-dark.png" width="200" alt="Results, dark">
  <img src="docs/screenshots/eq-dark.png" width="200" alt="EQ suggestion, dark">
  <img src="docs/screenshots/live-dark.png" width="200" alt="Live spectrum, dark">
  <img src="docs/screenshots/tool-align-dark.png" width="200" alt="Sub/top alignment, dark">
  <img src="docs/screenshots/tool-spl-dark.png" width="200" alt="Sound level meter, dark">
</p>

<sub>Screenshots show a simulated loudspeaker (bass roll-off, rising bass distortion, a rattle around 120 Hz). They are rendered by the screenshot tests and updated by CI.</sub>

## Using it

The app opens on a welcome page with one tile per tool, grouped into **Tune the PA** and **Live**. Back always returns there. The gear on the welcome page holds the global settings (devices, mic calibration, appearance); the gear inside a tool holds that tool's own settings.

**Dark mode and colours**: under Settings → Appearance choose *System* (follows the phone), *Light* or *Dark*. A curve has the same colour in every tool and in both themes: the measured response or spectrum is always blue, THD red, the target grey and dashed, an EQ magenta, the result with EQ green, peak hold orange. Red, amber and green labels are reserved for states (over a limit, close to it, fine). The settings page shows the key; [docs/COLORS.md](docs/COLORS.md) lists all colours. *Colours from the wallpaper* (Android 12+) only changes buttons and backgrounds.

1. Connect the phone to the PA's Bluetooth receiver. The app picks the Bluetooth output automatically; choose another output, a USB measurement mic or one stereo channel under **Settings** (gear on the welcome page).
2. Turn the PA **down** first. Place the phone where you want to measure (on axis, ~1 m from the speaker is a good start).
3. Press **Start measurement** on the **Measure** page. The sweep plays, the analysis runs on the phone, and the **Results** page opens.
4. Raise the level until the impulse-response signal-to-noise ratio is comfortably above 40 dB, without input clipping (the app warns about both).

### Results

- All curves share one dB axis: distortion and rub & buzz are drawn at their absolute level (fundamental + relative level), like in a spectrum. Tap the chips below the chart to show or hide curves; by default only the fundamental and THD are shown.
- Tap or drag on the chart for a cursor. The chips then show the values at the cursor: the fundamental in dB, distortion in dB and % relative to the fundamental, rub & buzz in dB relative to the fundamental.
- Pinch horizontally to zoom the frequency axis, vertically to zoom the level axis; drag with two fingers to pan; double-tap to reset.
- Turn the phone sideways to view curves: the system bars hide, the navigation moves to a slim side rail and the curve list to a side panel you can hide.
- The wrench button is where the **analysis settings** live: smoothing (a slider from none to 1/3 octave), IR window, number of harmonics and rub & buzz start order. By default they also apply to new measurements. The raw recording is kept with every measurement, so it is evaluated again without measuring again (sweep settings are part of the recording and stay fixed).
- **Compare**: tick saved measurements in the list and choose **Compare** to draw their fundamental (and THD, when shown) on top of the open measurement, e.g. before/after EQ, left/right or two venues. The chips show each one's level at the cursor and the difference to the open measurement; tap a chip to remove it. **Align levels** shifts them to the open measurement's level at 200 Hz – 2 kHz.
- **Average several positions**: measure 3–5 spots in the audience area and save each, then tick them in the list of saved measurements and choose **Average**. The positions are aligned in level at 200 Hz – 2 kHz and power-averaged (like REW's RMS average): dips from room reflections at one spot are filled by the others, while resonances of the speaker stay. The average is saved as a new measurement, so the EQ page can use it.
- **Save** keeps the measurement on the phone, together with its recording; the list button opens saved measurements (open, rename, delete) and imports CSV files. **Share** sends the measurement as CSV (readable by spreadsheets) plus the recording as 32-bit float WAV (e.g. for Audacity or REW). Import both files together to get a fully re-analysable copy, for example on another phone.

### Live spectrum

The **Live** page is a real-time spectrum analyzer (like Spectroid):

- The blue curve is the current spectrum, the orange one the peak hold (*Hold* keeps the maximum until you reset it, *Falling* lets it drop by 12 dB/s; tap the chip to switch). The yellow marker shows the strongest peak with frequency, note name and level, handy for hum, feedback or ringing resonances.
- Below, the waterfall shows the last 15 seconds (newest at the top), coloured with the chart's level range (see the colour bar). Zoom, pan and the cursor work on both together; pinch vertically on the spectrum to change the level range and thus the colours.
- Choose the source: **Microphone** (the input from Settings, with its calibration) or **Phone audio**: what the phone itself plays, e.g. music from a streaming app, captured digitally before it goes to the Bluetooth PA. Android 10 or newer is needed; Android asks for permission each time (the dialog talks about recording or casting the screen, only the audio is used) and shows a notification while capturing. Apps that block capture stay silent. The capture stops when you leave the page.
- The wrench opens the analyzer settings: microphone processing (Android's audio source, as in Spectroid: *Unprocessed* shows what the microphone really picks up, *Default* or *Microphone* often filter the deep bass and adjust the gain; compare apps only with the same source), sample rate, FFT size, decimations (each one halves the sample rate for the lower octaves: twice the resolution there, e.g. 2.9 Hz per point below 4.8 kHz with the defaults), window, update interval, averaging and peak hold.
- Levels are dBFS for tones: a full-scale sine reads 0 dB. In landscape the spectrum gets the whole screen.

### BPM counter

Switch the **Live** page from **Spectrum** to **BPM**:

- **Listen** detects the tempo from the microphone or from **Phone audio** (what other apps play, Android 10+). After about 3 seconds the tempo appears; it updates twice a second and settles over the next few seconds. The circle flashes on every detected beat, the graph shows the hits the app hears, the level meter shows the filtered signal and the noise gate (the line across it).
- **Tap** the circle along with the music. The big number is the average since your first tap, **Recent** the last five taps, **Peak** the highest average of the session. Taps count when your finger touches the screen. Pause for more than 3 seconds and the next tap starts a new session; the finished one is shown as "Previous". The microphone is off while tapping.
- **Filters** (wrench): presets (*Kick & bass*, the default, works for most pop and dance music; *Hi-hats* for music without strong bass; *Full range* for acoustic music), high-pass and low-pass, the tempo range (narrow it if you get half or double the tempo, e.g. 120-240 for drum & bass) and a noise gate. The settings are remembered.

How it works: the signal runs through the selected 4th-order Butterworth high/low pass. Every 5 ms the loudness is measured; sudden rises in loudness, like a drum hit, form an onset envelope. The autocorrelation of the last 8 seconds of that envelope shows which beat period repeats best; a mild preference for tempos around 120 BPM resolves half/double tempo. The display shows the median of the last five confident estimates. Ported from the Flutter app [BPM Counter](https://github.com/KaiFra/bpm-counter) (`TempoDetector`, `TapTracker` in `:dsp`).

### Sub/top alignment

Connect sub and tops so that one plays the **left** and the other the **right** Bluetooth channel (gear: which side is the sub). Put the phone where both should add up, e.g. at the mixing desk, and press **Start**. The app plays a sweep on the sub, then on the top, in one stream (so the Bluetooth latency is the same for both), finds the crossover and suggests the **delay** (in ms and metres, on the sub or the top) and the **polarity** that give the most level around the crossover. The chart shows sub, top, their sum now and the sum with the suggestion. Set the crossover by hand if the automatic one is wrong.

### Max level test

Plays short sweeps at rising levels (start, step and number of steps in the gear) and compares each with the first: when the response **compresses** (loses level) or the **THD** rises above the limit, the test stops and shows the last clean step. Start well below the PA's limit and keep ears protected.

### Feedback finder

Open the microphone on stage, raise the gain slowly. Frequencies that ring (a narrow peak that stays) are listed with note name and a **notch** (frequency, depth, Q) to set; a frequency that rings again gets a deeper notch. Remove an entry with a tap, clear all to start over. Prominence, hold time and minimum level are in the gear.

### Sound level meter

Shows **LAF/LAS**, **LAeq** (1 min, since start), **LCpeak** and the moving **LAeq 30 min** with the DIN 15905-5 limits (99 dB(A) LAeq 30 min, 135 dB(C) LCpeak; warning 3 dB below). Full and half hours start a new 30-minute block; the block table and the log (CSV, one line per second) can be shared. **Calibrate first**: with a calibrator or a reference meter, enter the level it shows (gear). Without calibration the levels are only estimates.

### Transfer function

Plays music from another app on the phone, captures it (Phone audio, Android 10+) and compares it with the microphone: magnitude, phase and coherence, live. The Bluetooth delay is found automatically after a few seconds (or again with **Find delay** after moving the mic). Points with low coherence (noise, reflections) are greyed out. Good for checking the EQ during the event, without sweeps.

### RTA bars

On the Live spectrum, tap the **FFT** label in the corner to switch to **1/3 octave** or **octave** bars (energy per band, IEC 61260 frequencies), e.g. for pink-noise measurements.

### Send EQ to the mixer, PDF report

On the **EQ** tab, **Send to mixer** writes the suggested EQ to a Behringer **X32/M32** or **X Air** (XR12/16/18) over Wi-Fi (OSC, UDP port 10023 / 10024): enter the mixer's IP address, pick the channel, bus or main, test the connection, send. The phone must be in the mixer's network. **PDF report** creates a report with the response, distortion, EQ and measurement settings to share.

See [docs/ALGORITHMS.md](docs/ALGORITHMS.md) for how these tools measure.

### Room map

Open the **Room map** tile on the welcome page, walk through the audience area and press **Measure here** at 5-10 spots. The phone's position comes from the camera (Google Play Services for AR) or from a tap on the map. Each spot gets its level, reverberation time and clarity per octave band; the map interpolates between the spots and shows where it is too loud or too quiet, where the room is reverberant, and where the low-frequency modes build up or cancel.

<p>
  <img src="docs/screenshots/room-level.png" width="200" alt="Room map: level relative to the average">
  <img src="docs/screenshots/room-rt60-dark.png" width="200" alt="Room map: reverberation time">
  <img src="docs/screenshots/room-mode.png" width="200" alt="Room map: a room mode">
</p>

See [docs/ROOM.md](docs/ROOM.md) for how to measure, what the quantities mean and how they are computed (ISO 3382-1: Schroeder integration, Lundeby noise truncation, octave bands).

### Wiki

The book icon on the welcome page opens a wiki that explains every result of the app: what it means, what good values are, and how it is measured and computed, with formulas. The **?** in a tool's top bar and next to settings and results opens the matching article directly; links inside an article lead to the basics (decibels, FFT, impulse response) and back works through the visited articles. A search finds articles by any word in them.

<p>
  <img src="docs/screenshots/wiki.png" width="200" alt="Wiki: contents">
  <img src="docs/screenshots/wiki-article.png" width="200" alt="Wiki: harmonic distortion with formulas">
  <img src="docs/screenshots/wiki-sweep-dark.png" width="200" alt="Wiki: the sweep article in dark mode">
</p>

The articles are Markdown files with LaTeX formulas in [app/src/main/assets/wiki](app/src/main/assets/wiki/index.md), so they can also be read on GitHub. The app renders them itself (offline, no web view): a small Markdown reader and a TeX-like formula layout. Tests check that every topic the app links to has an article, that all links resolve and that every formula parses.

### Microphone calibration

With a USB measurement microphone (e.g. miniDSP UMIK-1/UMIK-2), load its calibration file under **Settings → Microphone** (for a UMIK: the 90° file when the mic points up, the 0° file when it points at the speaker). Text files with frequency and dB per line are read (tab, space, comma or semicolon separated; phase columns and comment lines are ignored). The calibration is applied to new measurements and when analysing again: the fundamental is corrected by the mic's deviation, each harmonic by the difference between its excitation frequency and the frequency where it is heard. The measurement details show which calibration was used, and it is stored in the CSV.

Bluetooth latency doesn't matter: the app finds the sweep in the recording itself and reports the measured delay.

### EQ suggestions

The **EQ** page turns the current measurement into filter settings for a mixer or speaker processor:

- Pick a **target**: a preset (flat, gentle tilt, live with more bass) or your own **tilt** (dB per octave around 1 kHz) and **bass boost** (level and frequency). Then set the number of **bands** your mixer has, the **filter types** it offers (bell, low shelf, high shelf, high-pass), the **range** to correct and the maximum **boost** (0–12 dB) and **cut** (1–24 dB), with a slider or by typing the value. Changes apply immediately.
- The app suggests bells and shelves with frequency, gain and Q (plus bandwidth in octaves, for mixers that use it), rounded to values you can dial in, and shows the measured response, the EQ, and the expected result.
- Where the speaker rolls off in the bass it suggests a **high-pass** (24 dB/oct Linkwitz-Riley) and never boosts there; boosts are limited (+3 dB by default) because filling dips costs headroom and room cancellations can't be filled anyway. Peaks are cut first.
- **Copy** or **Share** gives a text version with an Equalizer APO / REW section.

How it works: the response is smoothed to 1/6 octave and aligned with the target in the mid band (median, so a single resonance doesn't shift it). Filters are added one at a time where they help most and then optimized together within the limits (the combined EQ, not only each band, must respect them). The number of bands is a maximum: a band is only added if it clearly improves the result, more allowed bands never give a worse result, and a low shelf only boosts together with the high-pass (no extra excursion below the speaker's range), there is at most one low and one high shelf, and never a boost and a cut on top of each other.

The suggestion is only as good as the measurement: measure where the audience is, apply the filters, and measure again.

See [CHANGELOG.md](CHANGELOG.md) for what changed in each version.

## Settings

Devices, Bluetooth channel, mic calibration and appearance (theme) are global (gear on the welcome page). The sweep settings belong to the frequency response tool (gear in its top bar).

| Setting | Default | Notes |
| --- | --- | --- |
| Start / end frequency | 20 Hz – 20 kHz | End frequency at most 0.475 × sample rate |
| Duration | 5 s | 1–15 s. Rounded slightly so all harmonics stay phase-synchronous |
| Level | −20 dBFS | Digital level of the sweep; the PA volume sets the acoustic level |
| Sample rate | 48 kHz | 44.1 / 48 / 96 kHz (96 kHz only if the phone's mic supports it) |
| Averages | 1 | Up to 8 sweeps in one stream, aligned and averaged (+3 dB SNR per doubling) |
| Silence before / after | 0.5 s / 1.5 s | Before: noise estimate. After: must cover the room's reverberation |
| IR window¹ | 300 ms | Gating. Short windows (≈10 ms) remove reflections but lose bass resolution |
| Harmonics up to¹ | 5 | THD sums H2 up to this order (max 10) |
| R&B from order¹ | 10 | Rub & buzz counts everything above this multiple of the sweep frequency |
| Smoothing¹ | 1/12 octave | None, 1/24, 1/12, 1/6, 1/3 octave |
| Bluetooth channel | Both | Play the sweep on left, right or both channels |

¹ Analysis settings: set with the wrench on the Results page.

## How it works

- **Sweep**: synchronized exponential sweep (Novak et al.). Because f₁·L is an integer, the impulse response of harmonic *k* appears exactly L·ln(k) before the linear one.
- **Deconvolution**: regularized spectral division by the played sweep. The low band edge uses a causal Butterworth high-pass so no pre-ringing gets cut by the window.
- **Harmonics**: each harmonic impulse response is windowed out and transformed; |H_k(k·f)| / |H₁(f)| is the k-th harmonic distortion at excitation frequency f.
- **Room acoustics**: octave-band filtering of the impulse response, noise floor detection and truncation after Lundeby, Schroeder backward integration, line fits for EDT, T20 and T30 (ISO 3382-1); clarity from early and late energy; inverse distance weighting for the maps. Details in [docs/ROOM.md](docs/ROOM.md).
- **Sub/top alignment**: delay and polarity for sub and tops from one stereo sweep sequence
- **Max level test**: sweeps at rising levels until the PA compresses or distorts
- **Feedback finder**: ring out monitors, with notch filters to set
- **Sound level meter**: LAeq, LCpeak and a 30-minute log after DIN 15905-5
- **Transfer function**: what the phone plays against what the mic hears, live with music
- **RTA bars**: the live spectrum in 1/3-octave or octave bands
- **Send EQ to the mixer** (Behringer X32 / X Air over Wi-Fi) and a **PDF report**
- **Rub & buzz**: a tracking high-pass. The recording is cut into ~85 ms frames; per frame everything above order × instantaneous sweep frequency is compared with the fundamental (RMS and peak), and the same measure applied to the silence before the sweep gives the noise floor.

The [wiki](app/src/main/assets/wiki/index.md) explains each of these step by step, with the formulas.

All signal processing lives in the pure-Kotlin `:dsp` module and is tested on the JVM against simulated systems (linear, low-pass, quadratic/cubic nonlinearity with known harmonic levels, a frequency-limited rattle, latency jitter between averages, rooms with known reverberation time per band).

## Limitations

- Phone microphones are not calibrated and usually roll off in the deep bass; compare measurements made with the same phone and position, or use a USB measurement mic with its calibration file. The app records with Android's *unprocessed* source when the phone supports it (no AGC/noise suppression); otherwise it falls back to *voice recognition*.
- Levels are relative (dB re digital full scale), except in the sound level meter after calibration. A phone microphone is no class 1 meter: use the SPL readings as a guide, not as evidence.
- Room map camera tracking needs a phone supported by Google Play Services for AR and a lit room with some visual detail; otherwise place the points by tapping.
- Background noise counts as rub & buzz; check the noise-floor curve before blaming the speaker.

## Building

Requires JDK 17 and the Android SDK (compileSdk 36).

```
./gradlew :dsp:test :app:testDebugUnitTest   # unit tests (also renders docs/screenshots)
./gradlew :app:lintRelease :app:assembleRelease
```

The app targets arm64-v8a only (`abiFilters`): the only native code is ARCore's client library (for the room map's camera tracking), which is kept to arm64, and CI checks that.

The room map uses [ARCore](https://developers.google.com/ar) (`com.google.ar:core`) as an optional dependency: the manifest marks it optional, so the app installs and runs on phones without it. Its use is subject to the [Google APIs Terms of Service](https://developers.google.com/terms) and the [ARCore Additional Terms of Service](https://developers.google.com/ar/develop/terms).

## CI

`.github/workflows/ci.yml` runs on every branch push and has two jobs. Work happens on branches (e.g. `release/0.2.0`) that are merged into `main` via pull request.

- **Tests**: unit tests (DSP and app), lint, and the screenshot tests. Changed screenshots are committed to `docs/screenshots` on the branch that was pushed.
- **Release build** (after the tests pass): checks the signing secrets, builds the signed arm64 release APK, verifies signature and ABI, and uploads the APK unzipped as a workflow artifact. On the run page, the artifact link (also in the run summary) downloads the `.apk` directly (needs a GitHub login).
- **Nightly**: every push to `main` also replaces the `nightly` pre-release, so the newest main build is always at a fixed URL that works without login, e.g. on the phone: https://github.com/KaiFra/pa-analyzer/releases/download/nightly/PA-Analyzer-nightly-arm64.apk

Release signing uses these repository secrets; the build job stops with a specific error if one is missing or wrong (bad base64, wrong keystore password, unknown alias, wrong key password):

| Secret | Content |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias |
| `ANDROID_KEY_PASSWORD` | Optional: only if the key has its own password (older JKS keystores). Otherwise the keystore password is used. |

Pushing a tag like `v0.1.0` also publishes a GitHub release with the signed APK; the tag becomes the version name.
