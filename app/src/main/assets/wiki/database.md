# Measurement databases

A database keeps measurements of every measuring tool in one file: frequency responses, room maps, sub/top alignments, stepped measurements (series at rising levels, with the response of every step), transfer functions, feedback frequencies and sound level logs. It works like a project folder for a venue, a tour or a speaker: you can have several, switch between them, share one as a file and open it on another phone.

## Objects and measurements

Inside a database, measurements are grouped by **object**: what you measured. An object can be a speaker ("Top left", "Sub array"), a measuring position ("FOH", "Balcony") or a whole room. Every measurement belongs to one object and keeps

- its **setup**: the settings it was taken with (sweep range and level, analysis, microphone calibration),
- its **results**: curves and single values such as delay, RT60 or the highest clean level,
- its **raw data** where a tool needs it to open the measurement again, for the [sweep](sweep.md) the recording, so it can be [analysed again](ir-window.md) with other settings,
- your **notes**.

The line *New measurements go to* at the top of the database page names the object that the Save buttons of the tools suggest. The save dialog can also put a measurement into another object or a new one.

## Looking at a measurement

Tap a measurement to see its curves, results and setup. Frequency responses and room maps also open in their tool again (*Open in tool*), with all of the tool's views.

## Comparing

Tick two or more measurements and tap **Compare**. They don't have to come from the same tool: curves of the same kind share both axes and are drawn in one chart. A sweep's frequency response and a transfer function are both levels over frequency, the THD of a sweep and of another sweep both distortion relative to the fundamental.

Each measurement keeps one colour, the first the measured blue and the others the colours of compared measurements; its first curve is solid, further ones dashed and dotted. The chips switch curves on and off and show their values at the cursor.

**Align levels** shifts the level curves of every measurement to the first one's level between 200 Hz and 2 kHz, as in [comparing measurements](compare.md):

$$
\Delta L_i = \operatorname{median}_{200\,\text{Hz} \dots 2\,\text{kHz}} L_1(f) - \operatorname{median}_{200\,\text{Hz} \dots 2\,\text{kHz}} L_i(f)
$$

It is switched on by default when the measurements come from different tools, because their references differ: a sweep shows dB relative to digital full scale, a transfer function the ratio of microphone to the sent signal around 0 dB.

Below the chart, a table puts the results of all measurements side by side and highlights the rows that differ; a second table shows the settings that differ.

## The database file

A database is a single SQLite file (extension `.aadb`). **Share file** in the database menu sends it to another phone, a computer or a cloud folder; *Open database file* takes one in. On a computer, any SQLite tool (for example DB Browser for SQLite) can open it: the tables `objects` and `measurements` list what was measured, `result_values` and `setup` hold the numbers and settings as text, `curves` the curves as lists of 64-bit numbers and `attachments` the raw data such as recordings.

A database file is never deleted by itself. If it is too damaged to open, or was written by a newer version of the app, the database page shows *A database can't be opened*, and another database, or a new one, is open instead. **Share file** sends the file to a computer, where SQLite's `.recover` command can often save most of it; **Delete** removes it from the phone. If only a part is damaged, the database still opens, but saving, or opening the measurements in that part, says that it is damaged: share the file and go on in a new database. A copy shared to a safe place now and then is still the best protection.

## Measurements from version 0.4.1 and older

Those versions are a separate app on the phone, and their measurements stay there. To move them, share each one as CSV and WAV in the old app. Then open *Frequency response*, *Results*, *Saved measurements* here, tap **Import CSV** and choose all the files at once: every CSV takes the WAV of the same name. Load the microphone calibration again in the settings.

## See also

- [Comparing measurements](compare.md)
- [Averaging positions](position-average.md)
- [Reading the results](results.md)
