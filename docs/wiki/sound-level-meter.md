# Sound level meter

<p>
  <img src="../screenshots/tool-spl.png" width="200" alt="Sound level meter">
  <img src="../screenshots/tool-spl-settings.png" width="200" alt="Sound level meter settings">
</p>

Shows **LAF/LAS**, **LAeq** (1 min, since start), **LCpeak** and the moving **LAeq 30 min** with the DIN 15905-5 limits (99 dB(A) LAeq 30 min, 135 dB(C) LCpeak; warning 3 dB below). Full and half hours start a new 30-minute block; the block table and the log (CSV, one line per second) can be shared.

**Calibrate first**: with a calibrator or a reference meter, enter the level it shows (gear). Without calibration the levels are only estimates. A phone microphone is no class 1 meter: use the readings as a guide, not as evidence.

More: [Sound level meter](../../app/src/main/assets/wiki/sound-level.md), [Frequency weighting](../../app/src/main/assets/wiki/frequency-weighting.md), [DIN 15905-5](../../app/src/main/assets/wiki/din-15905.md).
