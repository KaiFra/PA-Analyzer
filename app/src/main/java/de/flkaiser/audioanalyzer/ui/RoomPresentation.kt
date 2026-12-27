package de.flkaiser.audioanalyzer.ui

import de.flkaiser.audioanalyzer.dsp.BandSelection
import de.flkaiser.audioanalyzer.dsp.FloorBounds
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import de.flkaiser.audioanalyzer.dsp.HeatSample
import de.flkaiser.audioanalyzer.dsp.Heatmap
import de.flkaiser.audioanalyzer.dsp.HeatmapGrid
import de.flkaiser.audioanalyzer.dsp.RoomAcoustics
import de.flkaiser.audioanalyzer.dsp.RoomQuantity
import de.flkaiser.audioanalyzer.dsp.RoomSurvey
import de.flkaiser.audioanalyzer.room.TrackingStatus
import java.util.Locale

/** Everything the floor plan shows for one quantity and band, computed off the drawing code. */
class RoomMap(
    val bounds: FloorBounds,
    val grid: HeatmapGrid?,
    val range: ClosedFloatingPointRange<Double>?,
    val points: List<PlanPoint>,
)

/** Pure helpers for the room page (unit-tested). */
object RoomPresentation {

    /** Value with unit, e.g. "+1.5 dB", "0.82 s", "54 %"; "–" when not measurable. */
    fun format(quantity: RoomQuantity, value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "–"
        return when (quantity) {
            RoomQuantity.LEVEL, RoomQuantity.C80, RoomQuantity.C50 -> String.format(Locale.US, "%+.1f dB", value)
            RoomQuantity.RT60, RoomQuantity.EDT -> String.format(Locale.US, "%.2f s", value)
            RoomQuantity.D50 -> String.format(Locale.US, "%.0f %%", value)
        }
    }

    /** Smallest colour range, so tiny differences don't look dramatic. */
    fun minSpan(quantity: RoomQuantity): Double = when (quantity) {
        RoomQuantity.LEVEL -> 6.0
        RoomQuantity.RT60, RoomQuantity.EDT -> 0.3
        RoomQuantity.C80, RoomQuantity.C50 -> 4.0
        RoomQuantity.D50 -> 20.0
    }

    /** Band choices: overall, the octave bands any point has, and the survey's room modes for the level. */
    fun bandOptions(survey: RoomSurvey, quantity: RoomQuantity): List<BandSelection> {
        val octaves = RoomAcoustics.OCTAVE_BANDS.filter { band -> survey.points.any { band in it.analysis.bands } }
        val modes = if (quantity == RoomQuantity.LEVEL) survey.modes().map { BandSelection.Tone(it.frequencyHz) } else emptyList()
        return listOf(BandSelection.Overall) + octaves.map { BandSelection.Octave(it) } + modes
    }

    /** The plan for [survey]: bounds around points, speaker and the phone, the interpolated values and the points. */
    fun map(survey: RoomSurvey, quantity: RoomQuantity, band: BandSelection, phone: FloorPosition?): RoomMap {
        val positions = survey.points.map { it.position } + listOfNotNull(survey.speaker, phone)
        val bounds = FloorBounds.around(positions)
        val values = quantity.values(survey.points, band)
        val samples = survey.points.zip(values).map { (p, v) -> HeatSample(p.position, v) }
        val range = Heatmap.range(values, minSpan(quantity))
        // About 80 cells across, at least 5 cm each, so drawing stays quick.
        val cell = maxOf(0.05, maxOf(bounds.width, bounds.height) / 80.0)
        val grid = if (samples.any { !it.value.isNaN() }) Heatmap.interpolate(samples, bounds, cell) else null
        val points = survey.points.zip(values).map { (p, v) -> PlanPoint(p.id, p.label, p.position, v, format(quantity, v)) }
        return RoomMap(bounds, grid, range, points)
    }

    /** What to do before the camera positions fit the plan again (see [RoomUiState.needsAlignment]); null if they do. */
    fun alignText(state: RoomUiState): String? = when {
        !state.needsAlignment -> null
        state.survey.points.isEmpty() -> "Stand at the speaker and press Speaker here to align the map."
        state.alignedAt.isEmpty() -> "Stand on a measured point, tap it and choose \"I'm standing here\" to align the map."
        state.alignsAtSpeaker -> "Stand at the speaker and press Speaker here, so the map isn't turned."
        else -> "Stand on a second point a few metres away, tap it and choose \"I'm standing here\", so the map isn't turned."
    }

    /** One line about the camera tracking for the status row. */
    fun trackingText(status: TrackingStatus): String = when (status) {
        TrackingStatus.Off -> "Camera tracking is off."
        TrackingStatus.NeedsInstall -> "Install Google Play Services for AR to use the camera."
        TrackingStatus.Starting -> "Starting camera tracking. Point the camera into the room and move slowly."
        is TrackingStatus.Tracking -> String.format(Locale.US, "Tracking: x %.1f m, y %.1f m", status.position.x, status.position.y)
        is TrackingStatus.Lost -> status.reason
        is TrackingStatus.Unavailable -> status.reason
    }
}
