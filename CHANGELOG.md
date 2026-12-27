# Changelog

All notable changes to Audio Analyzer. Versions follow [Semantic Versioning](https://semver.org); releases are the `v*` tags on GitHub, each with the signed arm64 APK. Versions 0.2.0 to 0.4.1 were merged without a tag; their numbers link to the pull request.

## [0.5.0] - unreleased

**This version installs as a new app next to 0.4.1 and older**, because its ID changed (`de.flkaiser.audioanalyzer`). Measurements, settings and the microphone calibration stay in the old app. To move measurements, open them in the old app and share each as CSV and WAV into a folder; then choose all the files at once in the new app under Frequency response, **Results**, *Saved measurements*, **Import CSV**. Load the calibration file again under Settings, **Microphone**. After that the old app can be uninstalled.

### Added
- **Measurement databases**, after the way Klippel dB-Lab organises measurements: a database is one file with objects (a speaker, a position, a venue) and their measurements of every tool, each with its setup, results, raw data and notes. Frequency response, sub/top alignment, stepped measurement, multitone distortion, transfer function, feedback finder and sound level meter save into it with **Save** (name and object); the room map saves by itself. The database page (tile on the welcome page) lists objects and measurements, filters by type, moves, renames and deletes; databases can be created, switched, renamed, shared as a file and opened from a file. A measurement opens on its own page with its curves, results, setup and notes, frequency responses and room maps also in their tool. **Compare** overlays any measurements, also of different tools (a sweep's response next to a transfer function), with level alignment and a table of results and settings that differ. A file that can't be opened is kept and listed, to share or delete it. File format in [docs/DATABASE.md](docs/DATABASE.md), wiki article *Measurement databases*.
- **Sub/top alignment**: one sweep on each stereo channel, suggested delay and polarity around the crossover, chart of the sum before and after.
- **Stepped measurement**: a sweep or a multitone stepped in level from a start to a stop level, or repeated at one level with pauses (thermal compression). Stops by itself before the next louder step once a limit is reached: compression, THD (average or worst frequency), multitone distortion, output level in dB SPL, or a clipping microphone; Stop ends it at any time. Finer steps near a limit. Shows where each limit was reached, the response and distortion of every step in one chart, and a table per step. A series is saved as one measurement in the database, with the curves of every step.
  - Limits are a list: **Add limit** for any result of the measurement, also compression per range (below 200 Hz, 200 Hz-2 kHz, above 2 kHz), THD at the worst frequency, H2 to H5, **rub & buzz** (RMS and peak) and multitone distortion at the worst tone. Rub & buzz of every step in its own chart.
  - A step that failed or was clearly disturbed (dropout of a network speaker, a door) is measured again up to three times before it can stop the series; the steps so far are kept, and **Continue** goes on from there. Any step can be measured again from the table; changed limits re-evaluate the series.
  - Background noise doesn't reach a distortion limit: THD, harmonics, rub & buzz and multitone distortion only count where they are clearly above what the noise alone would read. Neither noise in the bass nor talking before the sweep hides a real limit. A microphone that delivers only silence ends the series at once.
  - Leaving the tool or the app stops the series at once, with **Continue** to go on later. The settings and the audio path are locked while it runs; another output, channel or microphone needs a new series. A finished series keeps the settings it was measured with, and one that broke off is saved as *Ended early* with the reason.
  - The sweep and multitone signal are set in the stepped measurement's own settings, no longer in the multitone tool.
- **Feedback finder**: detects ringing frequencies and suggests notch filters.
- **Sound level meter** with A/C weighting, Fast/Slow, LAeq, LCpeak, 30-minute blocks and CSV log after DIN 15905-5. Every microphone has its own level calibration, also used by the stepped measurement; the settings show the level while calibrating. The log runs while the page is open, and times without levels are listed as gaps.
- **Live transfer function**: phone audio against microphone with automatic delay, magnitude, phase and coherence.
- **1/3-octave and octave bars** in the live spectrum.
- **Send EQ to the mixer** (X32/M32, X Air, WING) over OSC, and a **PDF report** of a measurement, from the EQ tab. The settings are read back from the mixer, and any it did not take over are listed. The WING support follows the published protocol and has not been tried on a real mixer yet.
- **Licences** of the libraries in the app: Settings, *About*, and [in the wiki](app/src/main/assets/wiki/licences.md).
- docs/ALGORITHMS.md describes the methods, docs/TESTING.md what to check on a phone before a release.
- **User guide** in [docs/wiki](docs/wiki/README.md): one page per tool with screenshots; the README is now a short overview.
- **Dark mode**: Settings → Appearance → *System*, *Light* or *Dark*; status and navigation bar follow. *Colours from the wallpaper* (Android 12+) can be switched off.
- **Distortion in dB** relative to the fundamental in every tool (readouts, charts, tables, database, limits); Settings → Appearance → *Distortion in* switches to %.
- **BPM counter** as its own tool: *Listen* detects the tempo from the microphone or the phone's audio (onset envelope and autocorrelation, beat flash, envelope graph, level meter with noise gate), *Tap* counts the tempo you tap (average, recent, peak, previous session). Filter presets, high/low pass, tempo range and noise gate are remembered.
- **Room map**: measure at several spots in a room and see level, reverberation time (RT60 from T30/T20, EDT), clarity (C80, C50) and definition (D50) as a heatmap on a floor plan, overall or per octave band (63 Hz-8 kHz). The position comes from camera tracking (Google Play Services for AR, optional) or from a tap on the map; a saved room is aligned again by standing on measured points, and the app asks for it before a camera point could land in the wrong place.
- Room modes: low-frequency peaks of the averaged response are listed, and the map shows the level at a mode's frequency (standing waves).
- Rooms are saved automatically and can be shared as CSV. See [docs/wiki/room-map.md](docs/wiki/room-map.md).
- **Network output (UPnP/DLNA)**: besides Bluetooth, the sweep can play on an AV receiver, network streamer, smart speaker or TV on the Wi-Fi. Settings → Audio → *Search* finds media renderers (SSDP); the app serves the test signal as a WAV file and starts it on the renderer. Its start-up latency is taken out automatically. See the wiki article *Network output*.
- **Multitone distortion**: a sparse multitone (log-spaced tones on odd FFT bins, 3 to 24 per octave, crest factor 10, 12 or 14 dB) plays after a silent noise measurement; the periods are averaged synchronously and split into the fundamental (the excited lines, a transfer function) and the distortion between the tones (harmonics and intermodulation of all orders), summed between the neighbouring tones like IEC 60268-21 / Klippel MTD. Shows fundamental, distortion and noise floor, relative distortion and the spectrum between the tones, plus total distortion and the noise limit. The clock offset of Bluetooth and network outputs is measured (cross-correlation, then the phase drift of every tone) and removed by resampling, so leakage doesn't read as distortion; dropouts and non-repeating distortion (lossy codecs) are flagged. Save to the database (with the recording) or share as CSV; wiki article *Multitone distortion*.
- **Wiki**: an explanation of every result, like the settings pages: what it means, typical values, and the maths and physics behind it (with formulas, from decibels and the FFT to THD, EQ filters, DIN 15905-5, RT60 and room modes). Opens from the book icon on the welcome page, the **?** in each tool's top bar and the **?** next to settings and results; with search and links between articles. The articles live in [app/src/main/assets/wiki](app/src/main/assets/wiki/index.md) and are readable on GitHub too.

### Changed
- **Audio settings are global**: output (Bluetooth or a network renderer), output channel, input, sample rate and microphone processing are set once in Settings → Audio and used by every tool (frequency response, sub/top alignment, stepped measurement, room map, live spectrum, BPM counter, sound level meter, feedback finder, transfer function). Each tool's settings show the current audio path with a *Change* button. The chosen output and input, including a network renderer, are remembered across restarts. The sample rate is no longer part of the sweep or the analyzer settings.
- **Spectrum, BPM counter and room map have a settings page like the other tools**, instead of a dialog, with the audio path and *Change* on top. Changes apply at once, without *Apply*; spectrum and BPM counter have *Reset to defaults*. The choice between microphone and phone audio is there, too, no longer above the chart. A note says when part of the audio path is not used (phone audio, tapping). Zoom, cursor, bars and taps stay while the settings are open, and the camera tracking of the room map runs on behind them.
- The display stays on while a tool measures or listens. When it turned off, the listening tools stopped.
- Back from the global settings or the wiki returns to the tool's settings they were opened from.
- Tools that play a sweep (frequency response, sub/top alignment, stepped measurement) offer **Copy settings from last run** to take over the sweep another tool played last.
- **One colour per curve in the whole app**, in light and dark: measured response and spectrum blue, THD red, target grey dashed, EQ magenta, with EQ green, peak hold orange, peak marker yellow, harmonics and compared measurements in fixed orders. Each colour has a light and a dark step with at least 3:1 contrast. States (limit exceeded, close, fine) use their own red, amber and green. Legends show the line style. Key in Settings → Appearance, list in docs/COLORS.md. The PDF report uses the same colours.
- The chart cursor is neutral grey instead of the theme colour, so it doesn't look like a curve.
- **One colour system for the whole app**: buttons, links, tabs, chips and the welcome page tiles use the blue of the measured curve instead of Material's default purple; all tool tiles look the same. Cards, readouts, wiki lists and the BPM circle share one background, and every chart sits on the page background. Errors use the same red as "over the limit"; status banners and highlighted rows use matching red, amber and green backgrounds. *Colours from the wallpaper* is now off by default (switch it on again under Settings → Appearance). See docs/COLORS.md.
- The room map shows levels with the waterfall's colour scale (inferno) and times and clarity with viridis; the position dot is neutral instead of blue.
- **Welcome page instead of the bottom bar**: the app opens on one tile per tool, grouped into *Measure and tune* (Frequency response) and *Live* (Spectrum, BPM counter). Back returns there. Each tool has a top bar with back, title and a gear for its own settings; Sweep, Results and EQ are tabs of the frequency response tool.
- **Settings split**: the gear on the welcome page holds only global settings (devices, Bluetooth channel, mic calibration, about). Sweep settings moved to the frequency response tool; analyzer settings and tempo filters open from the gear of Spectrum and BPM counter.
- **For speakers of every kind**, from a bookshelf speaker to a sound system on stage: texts, wiki and examples talk about speakers and listening areas. The EQ preset *Live / bass boost* is now *Bass boost*.
- **Cable and USB outputs** count as speaker outputs: no warning when the sweep plays through the headphone jack, a USB audio interface or HDMI, and when no Bluetooth output is connected the app picks one of them automatically. The warning now only appears for the phone's own speaker.

### Fixed
- Analysing a saved recording again uses the microphone calibration it was measured with, not the one loaded now. The calibration is stored with the measurement and in its CSV; the analysis dialog offers the loaded one as another choice, and asks when an older measurement only knows the name of its file. A new analysis never lands in another measurement or database opened meanwhile.
- **Import CSV** takes every chosen file, each with the WAV of the same name, and says what it left out. Before, it took the first CSV and the first WAV, even if they didn't belong together.
- Settings pages, the EQ tab and other pages with number fields end above the keyboard, so the lower fields can be scrolled into view.
- Phone audio: Android 13 and later ask for the notification permission, so the notice that the capture runs is shown.
- *About* no longer says that the app has no internet access. It uses the local network for network speakers and mixers, nothing else.
- Room map: *Restart tracking* no longer crashes the app; the camera session is closed only between frames and starts again right away.
- BPM counter, tap mode: the readouts now update on every tap, not only after switching to Listen and back.

### Not tested with real hardware
- Sending EQ to a mixer has only been tried with simulated mixers.
- The sound level meter has not been compared with a reference meter or calibrator.

## [0.4.1] - 2026-10-22

### Added
- Live analyzer: choose the microphone source (processing) like in Spectroid - Automatic, Unprocessed, Voice recognition, Voice performance, Microphone, Camcorder, Default - in the analyzer settings. Only sources the phone offers are listed; measurements keep using the automatic choice.

## [0.4.0] - 2026-10-20

### Added
- **Live** page: a real-time spectrum analyzer like Spectroid. Spectrum with peak hold (hold or falling) and a marker on the strongest peak (frequency, note name, level), a waterfall of the last 15 seconds that zooms and pans together with the spectrum, a colour scale, input level and clipping warning, cursor readout. Works in portrait and in landscape (full screen).
- Live analyzer settings behind the wrench: sample rate, FFT size, decimations (finer resolution for the lower octaves), window (Hann, Blackman-Harris, flat top), update interval, averaging, peak hold.
- Live source **Phone audio** (Android 10+): analyses what the phone plays, e.g. music from another app, captured digitally. Android asks for permission each time; a notification is shown while capturing.
- The microphone calibration also applies to the live spectrum.

## [0.3.1] - 2026-10-17

### Changed
- Analysis settings (smoothing, IR window, harmonics, rub & buzz order) are only set with the wrench on the Results page; the Settings page no longer has them. "Also use for new measurements" is on by default.
- Smoothing is a slider from none to 1/3 octave.

## [0.3.0] - 2026-10-17

### Added
- Average several positions: tick saved measurements and choose **Average**. Levels are aligned at 200 Hz - 2 kHz and power-averaged over the common frequency range (fundamental, distortion, rub & buzz); the average is saved as a new measurement for the EQ page.
- Compare measurements: tick saved measurements and choose **Compare** to draw their fundamental and THD on top of the open one, with level and difference at the cursor and optional level alignment.
- Microphone calibration: load a measurement mic's calibration file (e.g. UMIK-1) in Settings; it corrects fundamental and harmonics of new measurements and re-analyses and is stored with the measurement.
- EQ: adjustable target curve: tilt (−2 to +1 dB per octave around 1 kHz) and bass boost (0-12 dB, 40-300 Hz); flat, gentle tilt and live remain as presets.

### Changed
- EQ: a bass boost in the target is not mistaken for a roll-off of the speaker, and a low shelf may boost when the target asks for more bass.
- About: removed the website link.

## [0.2.1] - 2026-10-16

### Added
- EQ: maximum boost (0-12 dB) and cut (1-24 dB) are set with a slider in 0.5 dB steps or typed into a field, instead of three fixed choices.
- EQ: choose the filter types your mixer offers (bell, low shelf, high shelf, high-pass); only enabled types are suggested.
- This changelog.

### Changed
- EQ: the number of bands is a maximum. A band is only added when it clearly improves the result, and the EQ page says how many bands are used and why.
- EQ: allowing more bands never gives a worse suggestion than allowing fewer.
- EQ: bells are placed at the largest correctable deviations; at most one low and one high shelf, as on most mixers.
- EQ: no boost and cut less than 1/3 octave apart (they used to partly cancel each other).
- EQ: a low shelf only boosts when the high-pass is used, so the boost doesn't reach below the speaker's range.

## [0.2.0] - 2026-10-16

Merged to `main`, not released as a tag; its changes ship with 0.2.1.

### Added
- EQ page: parametric EQ suggestions (bells, shelves, 24 dB/oct high-pass) for a mixer or speaker processor, with target curves (flat, tilt, live), number of bands, correction range and boost/cut limits. Shows measured response, EQ and expected result; copy or share as text with an Equalizer APO / REW section.
- About section in Settings (version, build, links).
- CI: attach the APK to a release that already exists for the tag; manual run to release an existing tag.

## [0.1.0] - 2026-10-16

First release.

### Added
- Measurement with a synchronized exponential sine sweep played over Bluetooth (or another output) and recorded with the phone or a USB microphone; adjustable range, duration, level, sample rate, averages and silence.
- Results in one chart: fundamental, THD, harmonics H2…H10, rub & buzz (RMS, peak, noise floor), with curves that can be switched on and off (fundamental and THD by default), cursor, pinch zoom per axis and pan.
- Landscape layout for viewing curves: hidden system bars, side navigation rail and collapsible curve panel.
- Output, input and Bluetooth channel selection in Settings; dedicated Results page.
- Save, rename, delete and reopen measurements; share and import as CSV plus a 32-bit float WAV of the recording.
- Analysis settings (smoothing, IR window, harmonics, rub & buzz order) can be changed after a measurement; the recording is evaluated again.
- CI: unit tests, lint and screenshot tests in one job, signed arm64 release build in another; signing secrets are checked with readable errors (`ANDROID_KEY_PASSWORD` optional); screenshots committed to the branch; tags publish a GitHub release.

### Fixed
- No THD spikes near the end of the sweep: harmonics are only evaluated where the sweep has not started to fade out.

[0.4.1]: https://github.com/KaiFra/PA-Analyzer/pull/6
[0.4.0]: https://github.com/KaiFra/PA-Analyzer/pull/5
[0.3.1]: https://github.com/KaiFra/PA-Analyzer/pull/4
[0.3.0]: https://github.com/KaiFra/PA-Analyzer/pull/3
[0.2.1]: https://github.com/KaiFra/PA-Analyzer/pull/2
[0.2.0]: https://github.com/KaiFra/PA-Analyzer/pull/1
[0.1.0]: https://github.com/KaiFra/PA-Analyzer/releases/tag/v0.1.0
