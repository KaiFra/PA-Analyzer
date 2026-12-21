package de.flkaiser.audioanalyzer.tools.mixer

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.HighPassSuggestion
import de.flkaiser.audioanalyzer.mixer.MixerEq
import de.flkaiser.audioanalyzer.mixer.MixerModel
import de.flkaiser.audioanalyzer.mixer.MixerTarget
import de.flkaiser.audioanalyzer.mixer.OscClient
import de.flkaiser.audioanalyzer.tools.ChoiceChips
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import de.flkaiser.audioanalyzer.ui.ChartTheme
import de.flkaiser.audioanalyzer.ui.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where EQ goes: remembered between uses. */
data class MixerConnection(
    val model: MixerModel = MixerModel.X_AIR,
    val host: String = "192.168.1.1",
    val targetKind: String = MAIN,
    val number: Int = 1,
    val includeHighPass: Boolean = true,
) {
    val target: MixerTarget
        get() = when (targetKind) {
            CHANNEL -> MixerTarget.Channel(number)
            BUS -> MixerTarget.Bus(number)
            else -> MixerTarget.Main
        }

    fun save(context: Context) = ToolPrefs(context).edit {
        put("mixer.model", model.name)
        put("mixer.host", host)
        put("mixer.target", targetKind)
        put("mixer.number", number)
        put("mixer.hpf", includeHighPass)
    }

    companion object {
        const val MAIN = "main"
        const val BUS = "bus"
        const val CHANNEL = "channel"

        fun load(context: Context): MixerConnection {
            val p = ToolPrefs(context)
            return MixerConnection(
                model = MixerModel.entries.firstOrNull { it.name == p.string("mixer.model", "") } ?: MixerModel.X_AIR,
                host = p.string("mixer.host", "192.168.1.1"),
                targetKind = p.string("mixer.target", MAIN),
                number = p.int("mixer.number", 1),
                includeHighPass = p.bool("mixer.hpf", true),
            )
        }
    }
}

/**
 * Dialog that writes EQ filters to a Behringer X32 / X Air mixer over Wi-Fi (OSC). The phone must
 * be in the mixer's network.
 */
@Composable
fun MixerSendDialog(filters: List<EqFilter>, highPass: HighPassSuggestion?, onDismiss: () -> Unit, title: String = "Send EQ to mixer") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var c by remember { mutableStateOf(MixerConnection.load(context)) }
    var status by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val targetError = c.model.validate(c.target)
    val plan = remember(c, filters, highPass) {
        if (targetError != null) null else runCatching { MixerEq.plan(c.model, c.target, filters, highPass.takeIf { c.includeHighPass }) }.getOrNull()
    }

    fun run(block: suspend (OscClient) -> Pair<String, Boolean>) {
        busy = true
        status = null
        c.save(context)
        scope.launch {
            status = withContext(Dispatchers.IO) {
                runCatching { OscClient(c.host.trim(), c.model.port).use { block(it) } }
                    .getOrElse { ("Could not reach ${c.host}: ${it.message ?: it.javaClass.simpleName}") to false }
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChips(null, MixerModel.entries, c.model, { if (it == MixerModel.X32) "X32 / M32" else "X Air" }) { c = c.copy(model = it) }
                OutlinedTextField(
                    value = c.host,
                    onValueChange = { c = c.copy(host = it) },
                    label = { Text("Mixer IP address") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                ChoiceChips("Target", listOf(MixerConnection.MAIN, MixerConnection.BUS, MixerConnection.CHANNEL), c.targetKind, {
                    when (it) {
                        MixerConnection.MAIN -> "Main LR"
                        MixerConnection.BUS -> "Bus"
                        else -> "Channel"
                    }
                }) { c = c.copy(targetKind = it) }
                if (c.targetKind != MixerConnection.MAIN) {
                    OutlinedTextField(
                        value = c.number.toString(),
                        onValueChange = { v -> v.toIntOrNull()?.let { c = c.copy(number = it) } },
                        label = { Text(if (c.targetKind == MixerConnection.BUS) "Bus number" else "Channel number") },
                        singleLine = true,
                        isError = targetError != null,
                        supportingText = targetError?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (highPass != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = c.includeHighPass, onCheckedChange = { c = c.copy(includeHighPass = it) })
                        Text("Include high-pass (%.0f Hz)".format(highPass.frequencyHz), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                plan?.let { p ->
                    Text(
                        "${p.bandsUsed} of ${c.model.bands(c.target)} EQ bands on ${c.target.label}; the other bands are set flat.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    for (n in p.notes) Text(n, style = MaterialTheme.typography.bodySmall, color = ChartTheme.palette.status(Status.WARNING))
                }
                Text(
                    "The phone must be in the mixer's Wi-Fi. This overwrites the EQ of the target.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                status?.let { (text, ok) -> Text(text, color = ChartTheme.palette.status(if (ok) Status.GOOD else Status.CRITICAL), style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && plan != null && c.host.isNotBlank(), onClick = {
                val p = plan ?: return@TextButton
                run { client ->
                    client.sendAll(p.messages)
                    "Sent ${p.messages.size} settings to ${c.target.label}." to true
                }
            }) { Text("Send") }
        },
        dismissButton = {
            Row {
                TextButton(enabled = !busy && c.host.isNotBlank(), onClick = {
                    run { client ->
                        MixerEq.identify(client, c.model)?.let { "Connected: $it" to true } ?: ("No answer from ${c.host}:${c.model.port}." to false)
                    }
                }) { Text("Test") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}
