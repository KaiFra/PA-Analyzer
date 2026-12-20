# Microphone processing

Android doesn't hand apps the raw microphone signal by default. Depending on the **audio source** an app asks for, the phone may apply automatic gain control, noise suppression, echo cancellation and a high-pass against wind and handling noise. Good for phone calls, bad for measurements.

## The sources

| Source | Typical processing |
| --- | --- |
| Unprocessed | None: what the microphone really picks up, including rumble below 50 Hz. Not offered by every phone. |
| Voice recognition | Usually no gain control; some phones filter the deep bass. |
| Voice performance | Low latency for live singing, little processing (Android 10+). |
| Microphone | The standard source; may filter the bass and adjust the gain. |
| Camcorder | Tuned for video, often with gain control. |
| Default | Whatever the phone uses by default. |

**Automatic** (the default) picks *Unprocessed* where the phone offers it, otherwise *Voice recognition*. The choice is made once in Settings → Audio and applies to every tool that records from the microphone (see [Audio settings](audio-setup.md)).

## What processing does to results

- **Automatic gain control** changes the gain while you measure: levels drift, a sweep's loud bass can lower the gain for the treble that follows, and the noise floor rises in pauses.
- **Noise suppression** removes steady sounds, including the steady tone of a sweep or a [feedback](feedback.md) tone it mistakes for noise.
- **High-pass filters** make the bass look weaker than it is, typically below 100 to 200 Hz.

Compare apps and phones only with the same source. If the bass of every measurement falls off steeply, try *Unprocessed* or a USB measurement microphone with its [calibration](mic-calibration.md).

## See also

- [Microphone calibration](mic-calibration.md)
- [Live spectrum](live-spectrum.md)
