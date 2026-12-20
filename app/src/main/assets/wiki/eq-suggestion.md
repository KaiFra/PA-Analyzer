# EQ suggestion

The EQ page turns a measurement into parametric EQ settings for a mixer or speaker processor: bells, shelves and a high-pass, with frequency, gain and Q rounded to values you can dial in. It corrects broad deviations from a [target curve](eq-target.md) and deliberately leaves alone what EQ can't fix.

## What you see

- **Measured**: the response, smoothed to 1/6 octave and shifted onto the target in the mid band.
- **EQ**: the combined response of all suggested filters.
- **Result**: measured plus EQ, what to expect after applying it.
- The filter list, and the RMS deviation from the target before and after.

## How the filters are found

**1. Prepare.** The response is power-smoothed to 1/6 octave: narrower details are reflections that change with position. It is aligned with the target by the **median** difference between 200 Hz and 2 kHz, so a single resonance doesn't shift the reference.

**2. Find the usable range.** Moving down from the mid band, the low **roll-off** is where the response falls 6 dB below the target's tilt. Below it the speaker can't play; boosting would only cost excursion and headroom. The app suggests a 24 dB/octave Linkwitz-Riley **high-pass** at 0.9 times the roll-off and corrects only from half an octave above it. Boosts are allowed only half an octave inside the -3 dB points. The same applies at the top.

**3. Add filters one at a time.** Candidates are bells at the three largest deviations (at least 1/3 octave apart, width from where the deviation falls to half) and a low and a high shelf. The candidate that lowers the error most is added, if it improves it by at least 3 %. The error weighs dips less than peaks:

$$
E = \frac{1}{N} \sum_{f} w(e_f)\, e_f^2 \qquad e_f = L_\text{meas}(f) + L_\text{EQ}(f) - L_\text{target}(f)
$$

$$
w(e) = \begin{cases} 1 & e > 0 \text{ (too loud)} \\ 0.35 & e \le 0 \text{ (too quiet)} \end{cases}
$$

plus a penalty wherever the **combined** EQ exceeds the boost or cut limit, so several bands at one spot can't add up beyond it.

**4. Optimize together.** After every added band, all frequencies (log), gains and Qs (log) are refined by a pattern search: try a step up and down for each parameter, keep what helps, halve the steps when nothing does. Q stays between 0.4 and 8.

**5. Clean up and round.** A boost and a cut less than 1/3 octave apart work against each other: the weaker is removed. Bands that hardly matter are dropped. Values are rounded to what mixers offer, and the prediction is computed again with the rounded values. Allowing more bands never gives a worse result than allowing fewer.

## Why boosts are limited

- **Headroom**: +6 dB of boost needs four times the amplifier power at that frequency, and the limiter starts earlier.
- **Cancellations can't be filled**: a dip from a reflection or a [room mode](room-modes.md) is a cancellation of two waves. Boosting raises both by the same amount; the dip stays, only the rest of the room gets louder.
- **Excursion**: below the speaker's range a boost moves the cone further without making sound.

So by default boosts are limited to +3 dB and cuts to -12 dB, and the error counts dips at only 35 %.

> The suggestion is only as good as the measurement. Measure where the audience is, preferably [several positions averaged](position-average.md), apply the filters, and measure again to [compare](compare.md).

## See also

- [Target curve](eq-target.md)
- [Parametric filters](eq-filters.md)
- [Frequency response](frequency-response.md)
