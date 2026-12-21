# Frequency response

The **Fundamental** curve: how loud the whole chain plays each frequency, from the phone's output (Bluetooth, cable or network) through amplifier, speaker and room to the microphone. A flat curve means all frequencies arrive equally loud.

## What it is

The magnitude of the [transfer function](impulse-response.md) in dB:

$$
L(f) = 20 \log_{10} |H_1(f)| \;\;\text{dB re full scale}
$$

$H_1$ is the linear (first order) part of the response, free of [harmonic distortion](harmonic-distortion.md) because the [sweep](sweep.md) separates it in time. The level is relative: 0 dB means a full-scale sine at the output came back as a full-scale sine at the input. Only differences matter, so compare curves measured with the same phone and settings, or use a [calibrated microphone](mic-calibration.md).

## Reading it

- **Low roll-off**: below the speaker's lowest frequency the level falls, typically 12 dB per octave for closed boxes and 24 dB per octave for bass reflex boxes. The [EQ suggestion](eq-suggestion.md) finds it and proposes a high-pass instead of boosting.
- **Broad tilts and humps** over an octave or more: the speaker's tonal balance, a good target for EQ.
- **Narrow dips**: usually reflections or [room modes](room-modes.md). They change from position to position and can't be filled with EQ.
- **Narrow peaks** in the bass: room modes or speaker resonances. Peaks can be cut.
- **High roll-off**: tweeter, Bluetooth codec or the phone microphone.

## What shapes it

| Cause | Typical effect |
| --- | --- |
| Speaker | Bass roll-off, crossover region, treble balance |
| Room | Modes below about 200 Hz, comb filters from reflections above |
| Position | Off axis the treble falls; near walls the bass rises |
| Phone microphone | Falls below 100 Hz and is uneven above 10 kHz |
| Bluetooth | Usually flat, up to 15 to 20 kHz depending on the codec |

## Smoothing and window

The curve is shown with the [smoothing](smoothing.md) and [IR window](ir-window.md) of the analysis settings (wrench). 1/12 octave smoothing and 300 ms are the defaults.

## See also

- [Reading the results](results.md)
- [EQ suggestion](eq-suggestion.md)
- [Comparing measurements](compare.md)
