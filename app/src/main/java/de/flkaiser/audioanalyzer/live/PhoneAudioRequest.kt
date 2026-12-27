package de.flkaiser.audioanalyzer.live

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Asks for the phone's audio (see [PlaybackCapture]). From Android 13 on, the notification of the
 * running capture needs a permission of its own, which is asked for first; the capture works without it.
 */
@Composable
fun rememberPhoneAudioRequest(onAllowed: (resultCode: Int, data: Intent) -> Unit, onDeclined: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) onAllowed(result.resultCode, data) else onDeclined()
    }
    val ask = { runCatching { consent.launch(PlaybackCapture.consentIntent(context)) }.onFailure { onDeclined() } }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ask() }
    return {
        val asked = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (asked) ask() else notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
