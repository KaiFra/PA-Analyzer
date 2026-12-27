# Sound level meter

<p>
  <img src="../screenshots/tool-spl.png" width="200" alt="Sound level meter">
  <img src="../screenshots/tool-spl-settings.png" width="200" alt="Sound level meter settings">
</p>

Shows **LAF/LAS**, **LCF/LCS**, **LAeq** since start, **LCpeak** and the moving **LAeq 30 min** with the DIN 15905-5 limits (99 dB(A) LAeq 30 min, 135 dB(C) LCpeak; warning 3 dB below). Full and half hours start a new 30-minute block; the block table and the log (CSV, one line per second) can be shared.

The log runs only while this page is open and the app is in the foreground; the display stays on. In the settings, on another page or in another app it pauses. Pauses are listed under **Not logged** and in the shared log, and a note says how much of the last 30 minutes is missing. The log is kept until you tap **Clear** or the app is closed; **Save** puts it into the database.

**Calibrate first**: open the settings (gear), put a calibrator on the microphone or hold the phone next to a reference meter, enter the level it shows, and tap **Calibrate** once the level on the page is steady. Every microphone and microphone processing has its own calibration, so a USB microphone doesn't use that of the built-in one. What the microphone has logged before is corrected too. Without calibration the levels are only estimates. A phone microphone is no class 1 meter: use the readings as a guide, not as evidence.

More: [Sound level meter](../../app/src/main/assets/wiki/sound-level.md), [Frequency weighting](../../app/src/main/assets/wiki/frequency-weighting.md), [DIN 15905-5](../../app/src/main/assets/wiki/din-15905.md).
