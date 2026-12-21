# Room map

The room map shows how speakers cover a room. Walk through the listening area, measure at several spots, and the app draws heatmaps of the level, the reverberation time and the clarity on a floor plan, plus the level of single [room modes](room-modes.md).

## Positions

- **Camera**: ARCore follows the phone with the camera and the motion sensors; the camera position is projected onto the floor. Like any visual odometry it drifts a few percent of the walked distance, so align again on a known point after long walks.
- **Tap on map**: you tap where you stand (1 square = 1 m).

## What each map shows

| Quantity | Meaning |
| --- | --- |
| Level | Relative to the power average of all spots, in dB. **Overall** is 125 Hz to 8 kHz with equal weight per octave, like pink noise. |
| RT60, EDT | [Reverberation time](reverberation.md) in seconds |
| C80, C50, D50 | [Clarity and definition](clarity.md) |
| Mode | Level at one [room mode](room-modes.md) frequency: standing waves as loud and quiet zones |

Differences in level of more than ±3 dB across the listening area are worth fixing with speaker placement, aiming, delay speakers or more boxes.

## Octave bands

Band levels and decays are taken from octave-band filtered impulse responses: zero-phase filters with the magnitude of a 3rd-order Butterworth band-pass (the IEC 61260 class 1 shape), applied in the frequency domain. A band level is the mean $|H|^2$ over the band.

## Interpolation

Between the measured points the map is interpolated by **inverse distance weighting** (Shepard):

$$
v(\mathbf{x}) = \frac{\sum_i w_i\, v_i}{\sum_i w_i} \qquad w_i = \frac{1}{d(\mathbf{x}, \mathbf{x}_i)^2}
$$

It passes through every measured value and never leaves their range: no invented hot spots. Far from all points the map fades out, fully opaque up to half the reach and transparent at the reach, which is 1.5 times the median distance between neighbouring points (at least 2 m), because nobody measured there.

## Good to know

- 5 to 10 spots spread over the listening area are a good start; more spots give a finer map.
- Levels are relative to the average and need no calibrated microphone; reverberation and clarity are ratios within one measurement and don't either.
- Reverberation needs dynamic range: raise the volume or use a longer sweep in noisy rooms.

## See also

- [Room modes](room-modes.md)
- [Reverberation time](reverberation.md)
- [Clarity and definition](clarity.md)
