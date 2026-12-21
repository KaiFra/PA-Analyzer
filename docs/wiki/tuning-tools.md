# Tuning tools

Tools for setting up a PA before and during an event. Each has its own settings behind the gear in its top bar; the audio path (output, channel, input) comes from **Settings → Audio**. How they measure: [ALGORITHMS.md](../ALGORITHMS.md).

<p>
  <img src="../screenshots/tool-align.png" width="200" alt="Sub/top alignment">
  <img src="../screenshots/tool-maxlevel.png" width="200" alt="Max level test">
  <img src="../screenshots/tool-multitone.png" width="200" alt="Multitone distortion">
  <img src="../screenshots/tool-feedback.png" width="200" alt="Feedback finder">
  <img src="../screenshots/tool-transfer.png" width="200" alt="Live transfer function">
</p>

## Sub/top alignment

Connect sub and tops so that one plays the **left** and the other the **right** channel (gear: which side is the sub). Put the phone where both should add up, for example at the mixing desk, and press **Start**. The app plays a sweep on the sub, then on the top, in one stream (so the output latency is the same for both), finds the crossover and suggests the **delay** (in ms and metres, on the sub or the top) and the **polarity** that give the most level around the crossover. The chart shows sub, top, their sum now and the sum with the suggestion. Set the crossover by hand if the automatic one is wrong.

More: [Sub/top time alignment](../../app/src/main/assets/wiki/time-alignment.md).

## Max level test

Plays short sweeps at rising levels (start, step, number of steps and sweep length in the gear) and compares each with the first: when the response **compresses** (loses level) or the **THD** rises above the limit, the test stops and shows the last clean step. Start well below the PA's limit and keep ears protected.

More: [Maximum level test](../../app/src/main/assets/wiki/max-level.md).

## Multitone distortion

After a short silence for the noise floor, plays many tones at once, like music, and shows what comes back between the tones: the **fundamental** response, the **distortion** (harmonics and intermodulation, summed between neighbouring tones) and the **noise floor**, as levels, relative to the fundamental or as a spectrum. **Total distortion** sums everything over the whole range; **Noise limit** is what the noise alone would read. Level, crest factor, frequency range, tones per octave, period and averages are in the gear. Bluetooth and network outputs run on their own clock: the app measures the offset (shown in ppm) and removes it before the analysis. Bluetooth codecs add their own noise between the tones, so use a cable or a network output (lossless WAV) for low distortion values. **Save** puts the result with its recording into the open [database](database.md), where it can be compared with other multitone measurements (same tones per octave, range and crest factor) or with frequency responses.

More: [Multitone distortion](../../app/src/main/assets/wiki/multitone.md).

## Feedback finder

Open the microphone on stage, raise the gain slowly. Frequencies that ring (a narrow peak that stays) are listed with note name and a **notch** (frequency, depth, Q) to set; a frequency that rings again gets a deeper notch. Remove an entry with a tap, clear all to start over. Prominence, hold time and minimum level are in the gear.

More: [Feedback](../../app/src/main/assets/wiki/feedback.md).

## Transfer function

Plays music from another app on the phone, captures it (phone audio, Android 10+) and compares it with the microphone: magnitude, phase and coherence, live. The output delay is found automatically after a few seconds (or again with **Find delay** after moving the mic). Points with low coherence (noise, reflections) are greyed out. Good for checking the EQ during the event, without sweeps.

More: [Transfer function](../../app/src/main/assets/wiki/transfer-function.md).
