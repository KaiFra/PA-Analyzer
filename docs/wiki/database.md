# Measurement databases

Every measuring tool saves into the open **database**: one file per venue, tour or speaker, with objects (what you measured: a speaker, a position, a room) and their measurements of any type. What the comparison computes is explained in the in-app article [Measurement databases](../../app/src/main/assets/wiki/database.md); the file format is in [DATABASE.md](../DATABASE.md).

<p>
  <img src="../screenshots/database.png" width="200" alt="Database page with objects and measurements">
  <img src="../screenshots/database-record.png" width="200" alt="One saved measurement">
  <img src="../screenshots/database-compare-dark.png" width="200" alt="A frequency response compared with a transfer function">
</p>

## Saving

- **Save** in a tool asks for a name and the object. *New measurements go to* at the top of the database page sets the object it suggests; the dialog can also pick another object or create one.
- Tools that save: frequency response (with its recording), room map (automatically after each point), sub/top alignment, stepped measurement (the whole series with every step), multitone distortion (with its recording), transfer function, feedback finder and the sound level log.
- Versions up to 0.4.1 are a separate app on the phone (another ID), and their measurements stay there. To move them, share each as CSV and WAV in the old app, then choose all the files at once under Frequency response, **Results**, *Saved measurements*, **Import CSV**. Load the microphone calibration again in the settings.

## The database page

Open it with the database card on the welcome page.

- **Switch** opens another database or creates a new one; the menu renames, shares or deletes the open one. **Open database file** takes in a shared `.aadb` file.
- *A database can't be opened* appears for a file that is too damaged to open, or comes from a newer version of the app. It is kept: **Share file** sends it to a computer to save what is left, **Delete** removes it. A database with a smaller damage opens, but says so when saving or opening a measurement fails.
- The chips filter by type. The menu of an object renames or deletes it, ticks all its measurements or makes it the object for new measurements.
- Tap a measurement to see its curves, results, setup and notes. Frequency responses and room maps also have **Open in tool**. The share button exports the measurement as CSV.
- Long-press or tick measurements to **Compare**, **Move** to another object or **Delete** them.

## Comparing

Up to 7 measurements, also from different tools: curves of the same kind (level, distortion, phase, coherence, reverberation time ...) share one chart. Each measurement keeps one colour; the chips switch curves on and off and show their values at the cursor. **Align levels at 200 Hz-2 kHz** shifts the level curves to the first measurement's level. Below the chart, the results and the settings that differ are listed side by side.
