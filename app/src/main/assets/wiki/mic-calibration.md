# Microphone calibration

Every microphone has its own frequency response. A measurement microphone (UMIK-1, UMIK-2, EMM-6 and others) comes with a calibration file that lists its deviation from flat. Loading it in the settings removes the microphone from the result, so the curve shows the speaker, not the mic.

## The file

Text with one point per line: frequency in Hz and deviation in dB, optionally phase. Comment lines start with `*`, `#`, `"` or `;`. A header like `"Sens Factor =-1.378dB, SERNO: 7000001"` is read for its sensitivity (shown, but levels stay relative). For a UMIK use the **90°** file when the microphone points up (at the ceiling, for measurements in a room) and the **0°** file when it points at the speaker.

## Correcting the fundamental

With $C(f)$ the microphone's deviation (interpolated between the file's points on a logarithmic axis, held constant outside):

$$
L_\text{corrected}(f) = L_\text{measured}(f) - C(f)
$$

## Correcting distortion

A harmonic excited at $f$ is heard at $kf$, so the microphone colours it with $C(kf)$, while the fundamental it is compared with is coloured with $C(f)$:

$$
d_{k,\text{corrected}}(f) = d_k(f) + C(f) - C(kf) \quad\text{(in dB)}
$$

THD is then summed again from the corrected harmonics. Rub and buzz is broadband and stays as measured.

## Phone microphones

Phone microphones have no calibration file. They usually fall off below 100 to 200 Hz, have a presence rise above a few kilohertz and vary between phone models. They also run through Android's [processing](mic-processing.md) unless the phone offers the unprocessed source. For comparisons (before and after EQ, left and right) this doesn't matter, as long as the same phone and position are used.

## Analysing again

The calibration is stored with each measurement and in its CSV file. Analysing a recording again uses the same one, whatever is loaded in the settings by then; the analysis dialog offers the loaded one, or none, as another choice. That way a measurement taken with the wrong file, or without one, can still be corrected.

Measurements saved by versions before 0.5.0 only know the name of their file. The dialog then asks for the correction to use: load the file with that name in the settings first to keep the result as it was.

## See also

- [Frequency response](frequency-response.md)
- [Microphone processing](mic-processing.md)
