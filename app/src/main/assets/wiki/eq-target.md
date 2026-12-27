# Target curve

The target is the response the EQ aims for. Flat is neutral, but most speakers sound better in a room with slightly less treble than bass, and dance music often wants a bass lift.

## Formula

The target level relative to the mid band is a tilt around 1 kHz plus a bass shelf:

$$
T(f) = s \log_2 \frac{f}{1\,\text{kHz}} + \frac{B}{1 + (f / f_B)^2}
$$

- $s$: **tilt** in dB per octave (-2 to +1). Negative values give less treble and more bass.
- $B$: **bass boost** in dB (0 to 12), full well below $f_B$, half of it at $f_B$.
- $f_B$: **bass boost frequency** (40 to 300 Hz, default 100 Hz).

## Presets

| Preset | Tilt | Bass boost | Good for |
| --- | --- | --- | --- |
| Flat | 0 | 0 | Monitors, speech, neutral reference |
| Gentle tilt | -0.7 dB/oct | 0 | Music in a room, usually sounds natural |
| Bass boost | 0 | +6 dB below 100 Hz | Dance and pop at high level |

A tilt of -0.7 dB per octave makes 10 kHz about 2.3 dB quieter and 100 Hz 2.3 dB louder than 1 kHz.

## Why rooms want a tilt

At the listener, the direct sound of the speaker mixes with the reverberant sound of the room. Speakers radiate the bass in all directions but the treble mostly forward, and air and furnishings absorb more treble. So the total sound power in the room falls towards high frequencies even if the on-axis response is flat. Tuning the measured response in the room to flat therefore sounds bright and harsh; a gentle downward slope sounds balanced. Many published targets for rooms fall by 0.5 to 1 dB per octave.

The bass boost isn't treated as a roll-off of the speaker: the [EQ suggestion](eq-suggestion.md) measures roll-off against the tilt only, so it won't put a high-pass where you asked for more bass.

## See also

- [EQ suggestion](eq-suggestion.md)
- [Parametric filters](eq-filters.md)
