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

The suggestion is only as good as the measurement: measure where people listen (an [average of several positions](frequency-response.md#compare-and-average) is best), apply the filters, and measure again. How the filters are found: [EQ suggestion](../../app/src/main/assets/wiki/eq-suggestion.md), [Target curve](../../app/src/main/assets/wiki/eq-target.md), [Parametric filters](../../app/src/main/assets/wiki/eq-filters.md).

## Send to the mixer

**Send to mixer** writes the suggested EQ to a Behringer **X32/M32**, **X Air** (XR12/16/18) or **WING** (full size, Compact, Rack) over Wi-Fi (OSC, UDP port 10023 / 10024 / 2223): enter the mixer's IP address, pick the channel, bus or main, test the connection, send. The phone must be in the mixer's network. The app reads every setting back and says which ones the mixer did not confirm. A low cut that is already on in a channel stays on when the high-pass is not sent. On the X Air, the bus or main EQ has to be the parametric one, not the graphic EQ.

On the **WING**:

- Channels have 6 bands, buses and the four mains 8. The strip is set to the standard EQ; another EQ model on it is replaced. A shelf only fits into the low or high band.
- The high-pass is the low cut of a channel. On a bus or main it takes the low band, so there is no room for a low shelf at the same time: the dialog says so, switch the high-pass off to send the shelf instead. The WING needs a second band for a cut this steep, so the app leaves band 1 empty.
- *Remote lock* in the WING's setup has to be off, and the firmware should be 3.0.5 or newer.
- The mapping follows the published protocol and has not been tried on a real WING yet.

<img src="../screenshots/tool-mixer-wing.png" width="200" alt="Send EQ to a WING">

## PDF report

**PDF report** creates a report with the response, distortion, EQ and measurement settings to share. Example: [report-example.pdf](../screenshots/report-example.pdf).
