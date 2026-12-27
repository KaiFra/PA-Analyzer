# Roadmap

Ideas for later versions, roughly in order of value.

## Done
- Average several positions, compare and overlay, microphone calibration (0.3.0).
- Live spectrum analyzer with waterfall, microphone or phone audio (0.4.0).
- BPM counter, listen or tap (0.5.0).
- Sub/top alignment, max level test, feedback finder, sound level meter (DIN 15905-5), live transfer function, RTA bars, EQ to X32/X Air/WING, PDF report (0.5.0).
- Multitone distortion with clock-offset correction for Bluetooth and network outputs (0.5.0).
- Measurement databases with objects, measurements of every tool and comparisons across tools (0.5.0, see docs/DATABASE.md).
- Stepped measurements: sweep or multitone at rising levels or repeated, stopping at compression, distortion or output limits (0.5.0).
- Room map: level, RT60, EDT, C80/C50/D50 and room modes as heatmaps over several positions, with camera tracking (see docs/wiki/room-map.md).

## Next
- **Room analysis** - a waterfall (cumulative spectral decay) for the low frequencies of one point, next to the room map's mode list.
- More mixers for *Send to mixer* (e.g. Allen & Heath, Yamaha) and sending feedback notches.
- Sound level meter: keep logging with the screen off (foreground service).
