# EQ suggestions

The **EQ** tab of the frequency response tool turns the current measurement into filter settings for a mixer or speaker processor.

<p>
  <img src="../screenshots/eq.png" width="200" alt="EQ suggestion">
  <img src="../screenshots/tool-mixer.png" width="200" alt="Send EQ to the mixer">
</p>

- Pick a **target**: a preset (flat, gentle tilt, live with more bass) or your own **tilt** (dB per octave around 1 kHz) and **bass boost** (level and frequency). Then set the number of **bands** your mixer has, the **filter types** it offers (bell, low shelf, high shelf, high-pass), the **range** to correct and the maximum **boost** (0-12 dB) and **cut** (1-24 dB), with a slider or by typing the value. Changes apply immediately.
- The app suggests bells and shelves with frequency, gain and Q (plus bandwidth in octaves, for mixers that use it), rounded to values you can dial in, and shows the measured response, the EQ and the expected result.
- Where the speaker rolls off in the bass it suggests a **high-pass** (24 dB/oct Linkwitz-Riley) and never boosts there. Boosts are limited (+3 dB by default) because filling dips costs headroom and room cancellations can't be filled anyway. Peaks are cut first.
- **Copy** or **Share** gives a text version with an Equalizer APO / REW section.

The suggestion is only as good as the measurement: measure where the audience is (an [average of several positions](frequency-response.md#compare-and-average) is best), apply the filters, and measure again. How the filters are found: [EQ suggestion](../../app/src/main/assets/wiki/eq-suggestion.md), [Target curve](../../app/src/main/assets/wiki/eq-target.md), [Parametric filters](../../app/src/main/assets/wiki/eq-filters.md).

## Send to the mixer

**Send to mixer** writes the suggested EQ to a Behringer **X32/M32** or **X Air** (XR12/16/18) over Wi-Fi (OSC, UDP port 10023 / 10024): enter the mixer's IP address, pick the channel, bus or main, test the connection, send. The phone must be in the mixer's network.

## PDF report

**PDF report** creates a report with the response, distortion, EQ and measurement settings to share. Example: [report-example.pdf](../screenshots/report-example.pdf).
