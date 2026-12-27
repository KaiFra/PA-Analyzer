# Phone checklist before a release

The unit tests simulate speaker, room and microphone. What only a phone shows is listed here. Use the nightly build of `main`. About an hour with a Bluetooth speaker, a USB microphone and a network speaker or AV receiver; skip what you don't have, and name it in the changelog under *Not tested with real hardware*.

Turn the speaker down before the first sweep.

## Basics

- [ ] Install over the previous nightly: databases, settings and calibration are still there.
- [ ] Frequency response over Bluetooth: the sweep plays completely, a curve appears, **Save** puts it into the database.
- [ ] The same over a cable or USB output, if there is one.
- [ ] Network output: Settings, Audio, **Search** finds the device, the sweep plays on it, the result has no warning about a cut-off recording.
- [ ] Turn the phone in Results and Spectrum: chart and settings stay.
- [ ] Dark mode, and the largest font size in Android's settings: nothing important is cut off on the welcome page, in Results and in the stepped measurement.

## Keyboard

- [ ] Frequency response settings, portrait and landscape: tap **Averages** and **Silence after**. Both stay visible above the keyboard.
- [ ] The same for the reference level in the sound level meter's settings and the boost and cut fields in the EQ tab.

## Sound level meter

- [ ] Calibrate in the settings: the level shown moves, **Calibrate** is enabled only once it has settled.
- [ ] Plug in the USB microphone and choose it under Settings, **Audio**, *Input*: the meter says that this microphone is not calibrated and takes a calibration of its own. Unplug it while the meter runs: the phone's microphone takes over, with its own calibration. Plug it in again: it is back.
- [ ] Leave the meter for a minute and come back: the time is listed as a gap, also in the shared CSV.
- [ ] The display stays on while the meter runs, longer than Android's display timeout.

## Stepped measurement

- [ ] Start a series at a low level, wait until the second step plays, then press Back: the sound stops at once. Open the tool again: **Continue at** goes on with the interrupted step.
- [ ] The same with the home button and with the power button.
- [ ] Open the settings while it runs: they are locked, the series goes on.
- [ ] Clap loudly during a step: the step is played again and the series doesn't stop.
- [ ] Turn the Bluetooth speaker off during a series: it ends with a reason and doesn't go on over the phone's speaker.
- [ ] A series with a low THD limit stops at a plausible step and names the limit.

## Room map

- [ ] Measure three points with the camera, a few metres apart: they land where you stood.
- [ ] Close the app completely, open the room map again, stand somewhere else and press **Measure here**: the app asks to align first. Align with two points; the next point lands in the right place.
- [ ] Open the camera app, switch back to the room map: the tracking comes back, or **Restart tracking** in the settings brings it back.
- [ ] Settings, **Level**: move the slider, then tap **As Measure**: it shows the level of the frequency response tool again.
- [ ] Delete the open room: the app asks, then an empty new room is open.

## Databases

- [ ] Share the database file and open it on the same phone again with **Open database file**: all measurements are in it.
- [ ] Share two measurements as CSV and WAV into one folder, then import all four files at once: both arrive, both can be analysed again.
- [ ] Load a calibration file, measure, remove the calibration, then change the smoothing of the saved measurement: the curve keeps its shape.
- [ ] Version 0.4.1 or older next to the new one: share a measurement there, import it here.

## Live tools

- [ ] Spectrum settings, **Source**, **Phone audio**: Android asks for notifications once, then for the capture; the notification shows while it runs.
- [ ] Transfer function with music over Bluetooth: the delay is found, the coherence is high where the music has energy.
- [ ] BPM counter with music from the microphone, and tapping.
- [ ] Feedback finder with a whistle or a sine tone: it finds the frequency.

## Mixer

- [ ] Only with a mixer: send an EQ to a free channel and compare every band with the app.
