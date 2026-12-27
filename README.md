# Audio Analyzer

Android app that turns a phone into a measurement tool for loudspeakers and rooms, from a bookshelf speaker to a sound system on stage. It plays test signals over Bluetooth, a cable or Wi-Fi, records with the phone's microphone or a USB measurement mic, and analyses everything on the phone.

<p>
  <img src="docs/screenshots/home.png" width="200" alt="Welcome page with the tools">
  <img src="docs/screenshots/results-portrait.png" width="200" alt="Results: frequency response and THD">
  <img src="docs/screenshots/live.png" width="200" alt="Live spectrum with waterfall">
</p>

## Tools

**Measure and tune**

- **Frequency response** with THD, harmonics and rub & buzz, from an exponential sweep
- **EQ suggestions** for your mixer, sent straight to an X32, X Air or WING, and a PDF report
- **Sub/top alignment**, **stepped measurements** (maximum level, compression and distortion, stopping at your limits), **multitone distortion** and **feedback finder**
- **Room map**: level, reverberation time, clarity and room modes as heatmaps

**Live**

- **Spectrum** analyzer with waterfall and RTA bars
- **BPM counter**: detects the tempo from the microphone or the phone's audio, or count it by tapping
- **Sound level meter** with the DIN 15905-5 log
- **Transfer function** with music instead of sweeps

Every measuring tool saves into measurement databases, where measurements of all tools can be opened and compared. Every result is explained in a built-in wiki, one tap away from each tool.

## Download

Newest build for Android 8 or newer (arm64), no login needed: [Audio-Analyzer-nightly-arm64.apk](https://github.com/KaiFra/PA-Analyzer/releases/download/nightly/Audio-Analyzer-nightly-arm64.apk)

## Documentation

- [Wiki](docs/wiki/README.md): how to use each tool, with screenshots
- [In-app wiki articles](app/src/main/assets/wiki/index.md): what each result means and how it is computed
- [Changelog](CHANGELOG.md) and [roadmap](docs/ROADMAP.md)
- [Development](docs/wiki/development.md): building, tests and CI

## Licence

The project has no licence yet, so the usual copyright applies. The libraries it uses keep [their own licences](app/src/main/assets/wiki/licences.md).
