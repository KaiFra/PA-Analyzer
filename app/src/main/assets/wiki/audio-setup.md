# Audio settings

Output, input, sample rate and microphone processing are set once in **Settings → Audio** and used by every tool. A sweep, an alignment, a [stepped measurement](stepped.md), a room map point, the live spectrum, the sound level meter, the feedback finder and the transfer function all play and record through the same path, so results from different tools fit together.

## What is global

| Setting | Used by |
| --- | --- |
| Output | Every tool that plays a test signal: frequency response, sub/top alignment, stepped measurement, room map. Bluetooth, a cable or USB output, or a [network renderer](network-output.md). The phone's own speaker gets a warning: it would measure the phone, not your speaker. |
| Output channel | The same tools; the alignment always plays one sweep on each side. |
| Input | Every tool that records. A USB measurement microphone that is connected when the app starts is chosen on its own, unless another input was chosen before; plugged in later, choose it here once. |
| Sample rate | Every tool: 44.1, 48 or 96 kHz. 48 kHz suits almost every device. |
| Microphone processing | Every tool that records from the microphone (see [Microphone processing](mic-processing.md)). |
| Calibration | Every result from the microphone (see [Microphone calibration](mic-calibration.md)). |

The settings page of each tool shows the current audio path at the top, with **Change** leading to the global settings. Back returns to the tool's settings. A note below says when part of the path is not used: phone audio (live spectrum, BPM counter) takes only the sample rate, and tapping a tempo uses no audio at all.

## Remembered devices

The app remembers the chosen output and input by type and name, a network renderer by its unique device name (UDN). Android gives a device a new number when it reconnects, so the number alone would be forgotten. After a restart the app picks the same device again as soon as it is connected or, for a network renderer, as soon as the search finds it. Until then it falls back to a Bluetooth output, never to the network on its own.

The transfer function is the exception for the output: it compares what the phone plays with what the microphone hears, so the music goes wherever the music app sends it.

## Sample rate

The sample rate $f_s$ sets the highest frequency that can be played and recorded, $f_s / 2$, and the frequency resolution of an FFT of $N$ samples:

$$
\Delta f = \frac{f_s}{N}
$$

A higher rate does not improve a measurement up to 20 kHz; 96 kHz only makes sense with an output and a microphone that support it. Some network renderers play only 44.1 or 48 kHz.

## Sweep signal: per tool

The sweep itself (range, length, level) belongs to each tool, because the tools need different signals: the stepped measurement sets the levels itself, the alignment always sweeps the full range. The tools that play a sweep remember the last one played by any tool. When it differs from their own, their settings show **Copy settings from last run**:

| Tool | Takes over |
| --- | --- |
| Frequency response | Start and end frequency, length, level |
| Sub/top alignment | Length and level |
| Stepped measurement | Start and end frequency, length |

The room map uses the sweep of the frequency response tool, with its own length and level if set.

## See also

- [Exponential sine sweep](sweep.md)
- [Network output (UPnP/DLNA)](network-output.md)
- [Microphone processing](mic-processing.md)
