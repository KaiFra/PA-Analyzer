# Measurement databases

Every tool saves its results into the open **measurement database**: one SQLite file (extension
`.aadb`) with objects (what was measured: a speaker, a position, a venue) and their measurements of
any type. The user can create, switch, share and open databases on the database page; the welcome
page shows the open one. How it looks and how comparing works is explained in the in-app wiki
article [Measurement databases](../app/src/main/assets/wiki/database.md).

<p>
  <img src="screenshots/database.png" width="260" alt="Database page">
  <img src="screenshots/database-record.png" width="260" alt="One measurement">
  <img src="screenshots/database-compare.png" width="260" alt="Comparing measurements of two tools">
</p>

## Model

The model lives in the pure Kotlin module, in [`MeasurementRecord.kt`](../dsp/src/main/kotlin/de/flkaiser/paanalyzer/dsp/MeasurementRecord.kt):

| Class | What it is |
| --- | --- |
| `MeasurementRecord` | One measurement: `type`, `name`, `createdAtMillis`, `setup`, `values`, `curves`, `attachments`, `notes` |
| `MeasurementType` | Stored `id` and shown `label`: `frequency_response`, `multitone`, `room_map`, `alignment`, `max_level`, `transfer_function`, `feedback`, `sound_level` |
| `ResultCurve` | `y` over `x` with a stable `key` (`fundamental`, `thd`, `h2`), a `label`, a `Quantity`, a colour `role`, `primary` (shown by default when comparing) and `step` (run number in a series, 0 otherwise) |
| `Quantity` | What the values mean and which axes they have, e.g. `level` (dB over frequency), `distortion` (dB re fundamental), `phase`, `coherence`, `reverberation`, `compression` (dB over drive level), `sound_level` (dB over time). Curves of the same quantity can be overlaid, also across types |
| `ResultValue` | A single result (`delay` 2.35 ms) or a text (`polarity` Invert) |
| `SetupEntry` | A setting as label and text |
| `Attachment` | Raw data: `data.csv` (the tool's own file format, enough to open the measurement in the tool again) and `recording.wav` |

[`Records.kt`](../dsp/src/main/kotlin/de/flkaiser/paanalyzer/dsp/Records.kt) turns each tool's result into a
record (`FrequencyResponseRecords`, `RoomRecords`, `AlignmentRecords`, `TransferRecords`,
`FeedbackRecords`, `SoundLevelRecords`, `MaxLevelRecords`), and back for the types that open in their tool.
[`RecordComparison.kt`](../dsp/src/main/kotlin/de/flkaiser/paanalyzer/dsp/RecordComparison.kt) picks the
quantities and curves to compare, the level alignment and the result table.

### Adding a measurement type

1. Add a `MeasurementType` (and `Quantity` values if the existing ones don't fit) and an object
   `XyzRecords` with `from(result, ...)`: stable curve keys, one or more `primary` curves, values with
   units, the setup, and the tool's file as `Attachment.DATA` if it should open in the tool again.
2. In the tool's ViewModel, build the record and call `saveToolRecord(context, record, target)`
   ([`data/ToolRecords.kt`](../app/src/main/java/de/flkaiser/paanalyzer/data/ToolRecords.kt)); on the
   screen, `SaveToDatabaseButton(database, ...)` asks for name and object.
3. Optional: give the type an icon in `typeIcon` and, to open it in its tool, add it to
   `OPENS_IN_TOOL` and to `openInTool` in `PaAnalyzerApp`.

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

Quantity label, unit and axis are stored with every curve, so a file written by a newer version with
quantities this version doesn't know still shows correctly.

## Where the files are

`files/measurement-databases/db-<time>.aadb` in the app's private storage; the open one is remembered
in the preferences `databases`. On the first start of a version with databases, the measurements
(`files/measurements/*.csv` and `*.wav`) and room surveys (`files/rooms/*.csv`) of earlier versions
are copied into a new database *My measurements*, object *Earlier measurements*. The old files stay
in place. Android backup is off for the app, so a database is kept by sharing its file.
