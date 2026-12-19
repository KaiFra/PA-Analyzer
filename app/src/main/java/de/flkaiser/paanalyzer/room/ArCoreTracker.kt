package de.flkaiser.paanalyzer.room

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import de.flkaiser.paanalyzer.dsp.FloorPosition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.hypot

/**
 * Follows the phone through the room with ARCore (visual-inertial odometry: camera plus motion
 * sensors). Only the camera position is used, projected onto the floor: x to the right and
 * y backwards as seen from where tracking started, so the room ahead lies at negative y and
 * is drawn at the top of the map.
 *
 * The session lives as long as the room page's ViewModel, so the coordinates stay the same
 * when the user switches pages in between. Pausing keeps ARCore's map of the room; on resume
 * it relocalizes.
 */
class ArCoreTracker(context: Context) {

    private val appContext = context.applicationContext
    private val _status = MutableStateFlow<TrackingStatus>(TrackingStatus.Off)
    val status: StateFlow<TrackingStatus> = _status.asStateFlow()

    /** Only touched on the main thread (create, resume, pause, close) and the GL thread (update). */
    @Volatile
    private var session: Session? = null
    private var installRequested = false
    private var lastPosition: FloorPosition? = null

    /**
     * True when the phone supports ARCore (installed or installable), or the check is still
     * running (then starting the session tells). Quick, no camera access.
     */
    fun isSupported(): Boolean = runCatching {
        val availability = ArCoreApk.getInstance().checkAvailability(appContext)
        availability.isSupported || availability.isTransient
    }.getOrDefault(false)

    /**
     * Creates (once) and resumes the session; asks the Play Store to install or update ARCore
     * if needed (then the activity pauses and this is called again when it returns).
     * Requires the camera permission.
     */
    fun resume(activity: Activity) {
        try {
            if (session == null) {
                val install = ArCoreApk.getInstance().requestInstall(activity, !installRequested)
                if (install == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    installRequested = true
                    _status.value = TrackingStatus.NeedsInstall
                    return
                }
                session = Session(appContext).also { s ->
                    val config = Config(s).apply {
                        // Only the camera's own pose is needed: no planes, light or depth.
                        planeFindingMode = Config.PlaneFindingMode.DISABLED
                        lightEstimationMode = Config.LightEstimationMode.DISABLED
                        updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                        focusMode = Config.FocusMode.AUTO
                    }
                    s.configure(config)
                }
            }
            _status.value = TrackingStatus.Starting
            session?.resume()
        } catch (e: UnavailableUserDeclinedInstallationException) {
            fail("ARCore was not installed. Place the points by tapping on the map.")
        } catch (e: UnavailableDeviceNotCompatibleException) {
            fail("This phone doesn't support ARCore. Place the points by tapping on the map.")
        } catch (e: UnavailableException) {
            fail("ARCore is not available (${e.javaClass.simpleName}). Place the points by tapping on the map.")
        } catch (e: CameraNotAvailableException) {
            fail("The camera is in use by another app.")
        } catch (e: SecurityException) {
            fail("The camera permission is needed for camera tracking.")
        } catch (e: RuntimeException) {
            Log.w(TAG, "ARCore start failed", e)
            fail("Camera tracking could not start: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun pause() {
        session?.pause()
        if (_status.value !is TrackingStatus.Unavailable) _status.value = TrackingStatus.Off
    }

    fun close() {
        session?.close()
        session = null
        _status.value = TrackingStatus.Off
    }

    /** Forgets the tracking origin: the next resume starts a new coordinate system. */
    fun reset() {
        close()
        lastPosition = null
    }

    /** The session for the camera preview renderer, if running. */
    internal fun activeSession(): Session? = session

    /** Called by the renderer for every camera frame (GL thread). */
    internal fun onFrame(frame: Frame) {
        val camera = frame.camera
        when (camera.trackingState) {
            TrackingState.TRACKING -> {
                val pose = camera.pose
                val p = FloorPosition(pose.tx().toDouble(), pose.tz().toDouble())
                // The camera looks along its -Z axis.
                val z = pose.zAxis
                val hx = -z[0].toDouble()
                val hy = -z[2].toDouble()
                val length = hypot(hx, hy)
                lastPosition = p
                _status.value = if (length < 1e-3) {
                    TrackingStatus.Tracking(p, 0.0, -1.0)
                } else {
                    TrackingStatus.Tracking(p, hx / length, hy / length)
                }
            }
            TrackingState.PAUSED -> _status.value = TrackingStatus.Lost(reason(camera.trackingFailureReason), lastPosition)
            TrackingState.STOPPED -> Unit
        }
    }

    private fun fail(message: String) {
        session?.close()
        session = null
        _status.value = TrackingStatus.Unavailable(message)
    }

    private fun reason(r: TrackingFailureReason?): String = when (r) {
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark for camera tracking. Turn on more light."
        TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too fast. Walk slowly."
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point the camera at something with more detail than a plain wall."
        TrackingFailureReason.CAMERA_UNAVAILABLE -> "The camera is in use by another app."
        else -> "Finding the position. Move the phone slowly and point the camera into the room."
    }

    private companion object {
        const val TAG = "ArCoreTracker"
    }
}
