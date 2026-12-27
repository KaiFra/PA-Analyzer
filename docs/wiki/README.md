# Audio Analyzer wiki

How to use the app, tool by tool. What a result means and how it is computed is explained in the [in-app wiki articles](../../app/src/main/assets/wiki/index.md), the same pages the **?** buttons in the app open.

## Using the app

- [Getting started](getting-started.md) - install, first measurement, audio settings, microphone calibration, dark mode, limitations
- [Frequency response](frequency-response.md) - results, compare, average positions, save and share, sweep settings
- [EQ suggestions](eq.md) - filters for your mixer, send to an X32, X Air or WING, PDF report
- [Live spectrum and BPM counter](live.md) - real-time analyzer, waterfall, RTA bars, tempo
- [Tuning tools](tuning-tools.md) - sub/top alignment, stepped measurement, multitone distortion, feedback finder, transfer function
- [Sound level meter](sound-level-meter.md) - LAeq, LCpeak and the DIN 15905-5 log
- [Room map](room-map.md) - level, reverberation time, clarity and room modes as heatmaps
- [Measurement databases](database.md) - save from every measuring tool, open, compare across tools, share the file

## Reference

- [In-app wiki articles](../../app/src/main/assets/wiki/index.md) - every result with the maths and physics behind it
- [How the tools measure](../ALGORITHMS.md) - methods of the tuning tools and the sound level meter
- [Colours](../COLORS.md) - the app colours and every curve colour in light and dark
- [Database format](../DATABASE.md) - the record model, the SQLite file and how to add a measurement type
- [Development](development.md) - building, tests, CI, release signing
- [Roadmap](../ROADMAP.md) and [changelog](../../CHANGELOG.md)

<sub>Screenshots show a simulated loudspeaker (bass roll-off, rising bass distortion, a rattle around 120 Hz) and are rendered by the screenshot tests. Every screenshot also exists in dark mode as `*-dark.png` in [docs/screenshots](../screenshots).</sub>
