package de.flkaiser.audioanalyzer.room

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
import de.flkaiser.audioanalyzer.dsp.FloorPosition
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

    /**
     * Created, resumed, paused and closed on the main thread, updated on the GL thread. The guard
     * keeps close() from running while a frame is being updated (a native crash).
     */
    private val session = SessionGuard<Session>()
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
            if (session.peek() == null) {
                val install = ArCoreApk.getInstance().requestInstall(activity, !installRequested)
                if (install == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    installRequested = true
                    _status.value = TrackingStatus.NeedsInstall
                    return
                }
            }
            start()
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

    /** Creates the session if there is none and resumes it. */
    private fun start() {
        if (session.peek() == null) {
            val s = Session(appContext)
            s.configure(
                Config(s).apply {
                    // Only the camera's own pose is needed: no planes, light or depth.
                    planeFindingMode = Config.PlaneFindingMode.DISABLED
                    lightEstimationMode = Config.LightEstimationMode.DISABLED
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    focusMode = Config.FocusMode.AUTO
                },
            )
            session.set(s)
        }
        _status.value = TrackingStatus.Starting
        session.peek()?.resume()
    }

    fun pause() {
        session.peek()?.pause()
        if (_status.value !is TrackingStatus.Unavailable) _status.value = TrackingStatus.Off
    }

    fun close() {
        closeSession()
        _status.value = TrackingStatus.Off
    }

    /**
     * Forgets the tracking origin: a new session starts a new coordinate system. A running
     * session is replaced right away, so the preview keeps going; a paused one on the next resume.
     */
    fun reset() {
        val running = session.peek() != null && _status.value.let { it !is TrackingStatus.Off && it !is TrackingStatus.Unavailable && it !is TrackingStatus.NeedsInstall }
        closeSession()
        lastPosition = null
        _status.value = TrackingStatus.Off
        if (!running) return
        try {
            start()
        } catch (e: CameraNotAvailableException) {
            fail("The camera is in use by another app.")
        } catch (e: SecurityException) {
            fail("The camera permission is needed for camera tracking.")
        } catch (e: Exception) {
            Log.w(TAG, "ARCore restart failed", e)
            fail("Camera tracking could not restart: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Pauses and closes the session once no frame is being updated. */
    private fun closeSession() = session.take { s ->
        runCatching { s.pause() }
        s.close()
    }

    /** Runs [block] with the session for the camera preview renderer, if there is one (GL thread). */
    internal fun <R> withSession(block: (Session) -> R): R? = session.use(block)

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
        closeSession()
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
