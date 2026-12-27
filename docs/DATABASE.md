# Measurement databases

Every measuring tool saves its results into the open **measurement database**: one SQLite file (extension
`.aadb`) with objects (what was measured: a speaker, a position, a venue) and their measurements of
any type. The user can create, switch, share and open databases on the database page; the welcome
page shows the open one. How to use it: [wiki/database.md](wiki/database.md); how comparing works:
the in-app article [Measurement databases](../app/src/main/assets/wiki/database.md).

## Model

The model lives in the pure Kotlin module, in [`MeasurementRecord.kt`](../dsp/src/main/kotlin/de/flkaiser/audioanalyzer/dsp/MeasurementRecord.kt):

| Class | What it is |
| --- | --- |
| `MeasurementRecord` | One measurement: `type`, `name`, `createdAtMillis`, `setup`, `values`, `curves`, `attachments`, `notes` |
| `MeasurementType` | Stored `id` and shown `label`: `frequency_response`, `multitone`, `room_map`, `alignment`, `stepped`, `transfer_function`, `feedback`, `sound_level` |
| `ResultCurve` | `y` over `x` with a stable `key` (`fundamental`, `thd`, `h2`), a `label`, a `Quantity`, a colour `role`, `primary` (shown by default when comparing) and `step` (run number in a series, 0 otherwise) |
| `Quantity` | What the values mean and which axes they have, e.g. `level` (dB over frequency), `distortion` (dB re fundamental), `phase`, `coherence`, `reverberation`, `compression` (dB over drive level), `sound_level` (dB over time). Curves of the same quantity can be overlaid, also across types |
| `ResultValue` | A single result (`delay` 2.35 ms) or a text (`polarity` Invert) |
| `SetupEntry` | A setting as label and text |
| `Attachment` | Raw data: `data.csv` (the tool's own file format, enough to open the measurement in the tool again) and `recording.wav` |

[`Records.kt`](../dsp/src/main/kotlin/de/flkaiser/audioanalyzer/dsp/Records.kt) turns each tool's result into a
record (`FrequencyResponseRecords`, `RoomRecords`, `AlignmentRecords`, `TransferRecords`,
`FeedbackRecords`, `SoundLevelRecords`), and back for the types that open in their tool. Stepped series are
built by [`SteppedRecords`](../dsp/src/main/kotlin/de/flkaiser/audioanalyzer/dsp/SteppedRecords.kt).
[`RecordComparison.kt`](../dsp/src/main/kotlin/de/flkaiser/audioanalyzer/dsp/RecordComparison.kt) picks the
quantities and curves to compare, the level alignment and the result table.

### Adding a measurement type

1. Add a `MeasurementType` (and `Quantity` values if the existing ones don't fit) and an object
   `XyzRecords` with `from(result, ...)`: stable curve keys, one or more `primary` curves, values with
   units, the setup, and the tool's file as `Attachment.DATA` if it should open in the tool again.
2. In the tool's ViewModel, build the record and call `saveToolRecord(context, record, target)`
   ([`data/ToolRecords.kt`](../app/src/main/java/de/flkaiser/audioanalyzer/data/ToolRecords.kt)); on the
   screen, `SaveToDatabaseButton(database, ...)` asks for name and object.
3. Optional: give the type an icon in `typeIcon` and, to open it in its tool, add it to
   `OPENS_IN_TOOL` and to `openInTool` in `AudioAnalyzerApp`.

The database page, the record page and the comparison work for any type without further changes.

## File format

`MeasurementDatabase` writes the file with Android's SQLite. `PRAGMA application_id` is `0x41414442`
("AADB") and `PRAGMA user_version` the schema version (1); other files are refused when opened.

| Table | Columns |
| --- | --- |
| `info` | `key`, `value`: `name` and `created` of the database |
| `objects` | `id`, `name`, `notes`, `created` |
| `measurements` | `id`, `object_id`, `type`, `name`, `notes`, `created` (milliseconds since 1970) |
| `setup` | `measurement_id`, `position`, `label`, `value` |
| `result_values` | `measurement_id`, `position`, `key`, `label`, `value` (NULL: not measured), `unit`, `text`, `decimals` |
| `curves` | `measurement_id`, `position`, `key`, `label`, `quantity`, `quantity_label`, `unit`, `axis`, `role`, `is_primary`, `step`, `x`, `y` (little-endian 64-bit floats, NaN for gaps) |
| `attachments` | `measurement_id`, `name`, `chunk`, `data` (pieces of at most 512 kB, joined in `chunk` order) |

The file is opened without a write-ahead log, so it is complete after every change and can be copied.
Files taken in from outside are read completely (`PRAGMA quick_check`) before they are opened. The app's
own files are only read as far as the lists need, so a damaged recording shows when it is opened. A
file that can't be opened stays where it is: Android's default would delete it, the app lists it in
`DatabasesState.unreadable`.

`data.csv` of a frequency response holds the microphone calibration's name (`# calibration=`) and its
points (`# calibration_curve=hz:db;...`), so the recording can be analysed again with the same
correction. Versions before 0.5.0 wrote only the name.

Quantity label, unit and axis are stored with every curve, so a file written by a newer version with
quantities this version doesn't know still shows correctly.

## Where the files are

`files/measurement-databases/db-<time>.aadb` in the app's private storage; the open one is remembered
in the preferences `databases`. On the first start, measurements (`files/measurements/*.csv` and
`*.wav`) and room surveys (`files/rooms/*.csv`) of 0.5.0 builds from before the databases are copied
into *My measurements*, object *Earlier measurements*. Versions up to 0.4.1 had another application
ID (`de.flkaiser.paanalyzer`): Android installs 0.5.0 next to them, and their files can only be moved
by sharing and importing CSV and WAV. Android backup is off for the app, so a database is kept by sharing its file.
