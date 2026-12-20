package de.flkaiser.paanalyzer.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.flkaiser.paanalyzer.tools.ToolDevices
import de.flkaiser.paanalyzer.tools.align.AlignScreen
import de.flkaiser.paanalyzer.tools.align.AlignSettingsContent
import de.flkaiser.paanalyzer.tools.align.AlignViewModel
import de.flkaiser.paanalyzer.tools.feedback.FeedbackScreen
import de.flkaiser.paanalyzer.tools.feedback.FeedbackSettingsContent
import de.flkaiser.paanalyzer.tools.feedback.FeedbackViewModel
import de.flkaiser.paanalyzer.tools.maxlevel.MaxLevelScreen
import de.flkaiser.paanalyzer.tools.maxlevel.MaxLevelSettingsContent
import de.flkaiser.paanalyzer.tools.maxlevel.MaxLevelViewModel
import de.flkaiser.paanalyzer.tools.spl.SplScreen
import de.flkaiser.paanalyzer.tools.spl.SplSettingsContent
import de.flkaiser.paanalyzer.tools.spl.SplViewModel
import de.flkaiser.paanalyzer.tools.transfer.TransferScreen
import de.flkaiser.paanalyzer.tools.transfer.TransferSettingsContent
import de.flkaiser.paanalyzer.tools.transfer.TransferViewModel

/** The pages of the tools that keep their own ViewModel, and their titles. */
internal val TOOL_PAGES = mapOf(
    Page.SPL to "Sound level meter",
    Page.ALIGN to "Sub/top alignment",
    Page.FEEDBACK to "Feedback finder",
    Page.MAX_LEVEL to "Max level test",
    Page.TRANSFER to "Transfer function",
)

/**
 * Shows one of the [TOOL_PAGES], or its settings when [showSettings] is set.
 * Devices chosen in the global settings are handed to the tool.
 */
@Composable
fun ToolPage(page: Page, state: UiState, showSettings: Boolean) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasMicPermission(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (!granted && !showSettings) {
        PermissionPrompt { permission.launch(Manifest.permission.RECORD_AUDIO) }
        return
    }
    val devices = ToolDevices(state.selectedOutput, state.selectedInput)
    when (page) {
        Page.SPL -> {
            val vm: SplViewModel = viewModel()
            SideEffect { vm.devices = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            if (showSettings) {
                SplSettingsContent(s, vm)
            } else {
                Visible(vm::setVisible)
                SplScreen(s, vm)
            }
        }
        Page.ALIGN -> {
            val vm: AlignViewModel = viewModel()
            SideEffect { vm.devices = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            if (showSettings) AlignSettingsContent(s.settings, vm::updateSettings) else AlignScreen(s, vm)
        }
        Page.FEEDBACK -> {
            val vm: FeedbackViewModel = viewModel()
            SideEffect { vm.devices = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            if (showSettings) {
                FeedbackSettingsContent(s.settings, vm::updateSettings)
            } else {
                Visible(vm::setVisible)
                FeedbackScreen(s, vm)
            }
        }
        Page.MAX_LEVEL -> {
            val vm: MaxLevelViewModel = viewModel()
            SideEffect { vm.devices = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            if (showSettings) MaxLevelSettingsContent(s.settings, vm::updateSettings) else MaxLevelScreen(s, vm)
        }
        Page.TRANSFER -> {
            val vm: TransferViewModel = viewModel()
            SideEffect { vm.devices = devices }
            val s by vm.state.collectAsStateWithLifecycle()
            if (showSettings) {
                TransferSettingsContent(s.settings, vm::updateSettings)
            } else {
                Visible(vm::setVisible)
                TransferScreen(s, vm)
            }
        }
        else -> Unit
    }
}

/** Runs the microphone only while the tool is on screen and the app in the foreground. */
@Composable
private fun Visible(setVisible: (Boolean) -> Unit) {
    LifecycleStartEffect(Unit) {
        setVisible(true)
        onStopOrDispose { setVisible(false) }
    }
}
