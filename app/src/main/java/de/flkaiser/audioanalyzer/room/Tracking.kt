package de.flkaiser.audioanalyzer.room

import android.app.Activity
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import kotlinx.coroutines.flow.StateFlow

/** Where the phone's position on the floor plan comes from. */
enum class PositionSource(val label: String) {
    /** ARCore follows the camera's movement; the position updates while walking. */
    CAMERA("Camera"),

    /** The user taps the spot on the floor plan. */
    MANUAL("Tap on map"),
}

/** Follows the phone through the room; implemented by [ArCoreTracker]. */
interface PositionTracker {
    val status: StateFlow<TrackingStatus>

    /** Counts the coordinate systems: each new one starts where the phone is then, and doesn't fit positions of the one before. */
    val origin: StateFlow<Int>

    fun isSupported(): Boolean

    /** Starts or goes on (the page is visible and the camera permitted), until [pause]. */
    fun resume(activity: Activity)
    fun pause()

    /** Starts a new coordinate system: right away between [resume] and [pause], also after a failure; otherwise on the next [resume]. */
    fun reset()
    fun close()
}

/** State of the camera tracking. Positions are in tracking coordinates (metres, y = forward at the start). */
sealed interface TrackingStatus {
    /** Camera tracking is not running (manual placement or page not visible). */
    data object Off : TrackingStatus

    /** ARCore needs to be installed or updated from the Play Store first. */
    data object NeedsInstall : TrackingStatus

    /** Waiting for the camera and the first tracked frames. */
    data object Starting : TrackingStatus

    /**
     * The phone is tracked at [position], facing [headingX]/[headingY] (unit vector on the floor).
     */
    data class Tracking(val position: FloorPosition, val headingX: Double, val headingY: Double) : TrackingStatus

    /** Tracking was lost for a moment ([reason] tells the user what to do); [last] is the last known position. */
    data class Lost(val reason: String, val last: FloorPosition?) : TrackingStatus

    /** Camera tracking can't be used on this phone (or failed); the user places points by hand. */
    data class Unavailable(val reason: String) : TrackingStatus
}

/** The phone's position now, if it is known. */
val TrackingStatus.position: FloorPosition?
    get() = when (this) {
        is TrackingStatus.Tracking -> position
        else -> null
    }
