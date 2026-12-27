# Getting started

## Install

Open [Audio-Analyzer-nightly-arm64.apk](https://github.com/KaiFra/PA-Analyzer/releases/download/nightly/Audio-Analyzer-nightly-arm64.apk) on the phone and install it (Android 8 or newer, 64-bit ARM). It is the newest signed build of `main`, replaced on every change, and needs no GitHub login. Android asks once to allow installs from the browser. Updates install over the previous version and keep measurements and settings. Only versions up to 0.4.1 are a separate app: how to [move their measurements](database.md#saving).

## The welcome page

<p>
  <img src="../screenshots/home.png" width="200" alt="Welcome page with the tools">
  <img src="../screenshots/settings.png" width="200" alt="Global settings">
</p>

The app opens on a welcome page with one tile per tool, grouped into **Measure and tune** and **Live**. Back always returns there. The gear on the welcome page holds the global settings (audio devices, microphone calibration, appearance); the gear inside a tool holds that tool's own settings. The book icon opens the in-app wiki, and the **?** in each tool's top bar opens the article for that tool.

## First measurement

1. Connect the phone to the speaker or its amplifier: over Bluetooth, with a cable (headphone jack or USB audio interface) or over the network. The app picks a Bluetooth output automatically, otherwise a cable or USB output; another output (for example a [network renderer](../../app/src/main/assets/wiki/network-output.md)), a USB measurement microphone or one stereo channel are chosen under **Settings → Audio**. A cable avoids the lossy Bluetooth codec.
2. Turn the volume **down** first. Place the phone where you want to measure (on axis, about 1 m from the speaker is a good start).
3. Open **Frequency response** and press **Start measurement**. The sweep plays, the analysis runs on the phone, and the results open.
4. Raise the level until the impulse-response signal-to-noise ratio is comfortably above 40 dB, without input clipping (the app warns about both).

Bluetooth latency doesn't matter: the app finds the sweep in the recording itself and reports the measured delay. Continue with [Frequency response](frequency-response.md).

## Audio settings

Output, output channel, input, sample rate and microphone processing are set once in **Settings → Audio** and used by every tool, so results from different tools fit together. Each tool's settings show the current audio path with a **Change** button. The chosen devices are remembered, including a network renderer. Details: [Audio settings](../../app/src/main/assets/wiki/audio-setup.md).

## Microphone calibration

With a USB measurement microphone (for example miniDSP UMIK-1/UMIK-2), load its calibration file under **Settings → Microphone** (for a UMIK: the 90° file when the mic points up, the 0° file when it points at the speaker). Text files with frequency and dB per line are read (tab, space, comma or semicolon separated; phase columns and comment lines are ignored).

The calibration applies to new measurements and to the live spectrum. It is stored with every measurement and in its CSV, so analysing again uses the same one unless you choose another in the analysis dialog. The measurement details show which calibration was used. How it is applied: [Microphone calibration](../../app/src/main/assets/wiki/mic-calibration.md).

## Dark mode and colours

<p>
  <img src="../screenshots/appearance.png" width="200" alt="Appearance settings with the colour key">
  <img src="../screenshots/results-portrait-dark.png" width="200" alt="Results in dark mode">
  <img src="../screenshots/live-dark.png" width="200" alt="Live spectrum in dark mode">
</p>

Under **Settings → Appearance** choose *System* (follows the phone), *Light* or *Dark*. The app has one accent colour, the blue of the measured curve, for buttons, tabs and the tool tiles. A curve has the same colour in every tool and in both themes: the measured response or spectrum is always blue, THD red, the target grey and dashed, an EQ magenta, the result with EQ green, peak hold orange. Red, amber and green labels are reserved for states (over a limit, close to it, fine). The settings page shows the key; [COLORS.md](../COLORS.md) lists all colours. *Colours from the wallpaper* (Android 12+, off by default) only changes buttons and backgrounds. **Distortion in** shows THD, harmonics, rub & buzz and multitone distortion in every tool in dB relative to the fundamental (default) or in %.

## Limitations

- Phone microphones are not calibrated and usually roll off in the deep bass. Compare measurements made with the same phone and position, or use a USB measurement mic with its calibration file. The app records with Android's *unprocessed* source when the phone supports it (no AGC or noise suppression); otherwise it falls back to *voice recognition*.
- Levels are relative (dB re digital full scale), except in the sound level meter after calibration. A phone microphone is no class 1 meter: use the SPL readings as a guide, not as evidence.
- Background noise counts as rub & buzz; check the noise-floor curve before blaming the speaker.
- Room map camera tracking needs a phone supported by Google Play Services for AR and a lit room with some visual detail; otherwise place the points by tapping.
