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
import de.flkaiser.audioanalyzer.mixer.MixerEqPlan
import de.flkaiser.audioanalyzer.mixer.MixerModel
import de.flkaiser.audioanalyzer.mixer.MixerSendResult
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
    /** Of the bus or channel. */
    val number: Int = 1,
    /** Of the main mix, on mixers with several. */
    val main: Int = 1,
    val includeHighPass: Boolean = true,
) {
    val target: MixerTarget
        get() = when (targetKind) {
            CHANNEL -> MixerTarget.Channel(number)
            BUS -> MixerTarget.Bus(number)
            else -> if (model.mains > 1) MixerTarget.Main(main) else MixerTarget.Main()
        }

    /** Whether the target has a number to enter: all but the main mix of a mixer with only one. */
    val numbered: Boolean get() = targetKind != MAIN || model.mains > 1

    val targetNumber: Int get() = if (targetKind == MAIN) main else number

    fun withTargetNumber(n: Int) = if (targetKind == MAIN) copy(main = n) else copy(number = n)

    fun save(context: Context) = ToolPrefs(context).edit {
        put("mixer.model", model.name)
        put("mixer.host", host)
        put("mixer.target", targetKind)
        put("mixer.number", number)
        put("mixer.main", main)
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
                number = p.int("mixer.number", 1).coerceAtLeast(1),
                main = p.int("mixer.main", 1).coerceAtLeast(1),
                includeHighPass = p.bool("mixer.hpf", true),
            )
        }
    }
}

/**
 * Dialog that writes EQ filters to a Behringer X32, X Air or WING mixer over Wi-Fi (OSC) and
 * checks that they arrived. The phone must be in the mixer's network.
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

    /** Runs [block] with the connection as it is now; the dialog stays editable meanwhile. */
    fun run(block: suspend (OscClient, MixerConnection) -> Pair<String, Boolean>) {
        val connection = c
        busy = true
        status = null
        connection.save(context)
        scope.launch {
            status = withContext(Dispatchers.IO) {
                runCatching { OscClient(connection.host.trim(), connection.model.port).use { block(it, connection) } }
                    .getOrElse { ("Could not reach ${connection.host}: ${it.message ?: it.javaClass.simpleName}") to false }
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChips(null, MixerModel.entries, c.model, {
                    when (it) {
                        MixerModel.X32 -> "X32 / M32"
                        MixerModel.X_AIR -> "X Air"
                        MixerModel.WING -> "WING"
                    }
                }) { c = c.copy(model = it) }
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
                        MixerConnection.MAIN -> if (c.model.mains > 1) "Main" else "Main LR"
                        MixerConnection.BUS -> "Bus"
                        else -> "Channel"
                    }
                }) { c = c.copy(targetKind = it) }
                if (c.numbered) {
                    // The text on its own, so the field can be empty while typing.
                    var number by remember(c.targetKind) { mutableStateOf(c.targetNumber.toString()) }
                    OutlinedTextField(
                        value = number,
                        onValueChange = { v ->
                            number = v
                            c = c.withTargetNumber(v.trim().toIntOrNull() ?: 0)
                        },
                        label = {
                            Text(
                                when (c.targetKind) {
                                    MixerConnection.MAIN -> "Main number"
                                    MixerConnection.BUS -> "Bus number"
                                    else -> "Channel number"
                                },
                            )
                        },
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
                        "${p.bandsUsed} of ${c.model.bands(c.target)} EQ bands on ${c.model.label(c.target)}; the other bands are set flat.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    for (n in p.notes) Text(n, style = MaterialTheme.typography.bodySmall, color = ChartTheme.palette.status(Status.WARNING))
                }
                Text(
                    "The phone must be in the mixer's network. This overwrites the EQ of the target" +
                        if (c.model == MixerModel.WING) " and sets it to the WING's standard EQ." else ".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (busy) Text("Waiting for the mixer...", style = MaterialTheme.typography.bodySmall)
                status?.let { (text, ok) -> Text(text, color = ChartTheme.palette.status(if (ok) Status.GOOD else Status.CRITICAL), style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && plan != null && c.host.isNotBlank(), onClick = {
                val p = plan ?: return@TextButton
                run { client, to -> sendReport(MixerEq.send(client, to.model, p), p, to) }
            }) { Text("Send") }
        },
        dismissButton = {
            Row {
                TextButton(enabled = !busy && c.host.isNotBlank(), onClick = {
                    run { client, to ->
                        MixerEq.identify(client, to.model)?.let { "Connected: $it" to true } ?: (noAnswer(to) to false)
                    }
                }) { Text("Test") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

private fun noAnswer(c: MixerConnection) = "No answer from ${c.host.trim()}:${c.model.port}."

/** What to say after sending, and whether it worked. */
internal fun sendReport(result: MixerSendResult?, plan: MixerEqPlan, c: MixerConnection): Pair<String, Boolean> {
    val target = c.model.label(c.target)
    return when {
        result == null -> "${noAnswer(c)} Nothing was sent." to false
        result.missing.isEmpty() -> "$target of ${result.mixer} confirmed all ${plan.all.size} settings." to true
        else -> {
            val prefix = c.model.prefix(c.target) + "/"
            val names = result.missing.take(4).joinToString { it.address.removePrefix(prefix) } + if (result.missing.size > 4) ", ..." else ""
            "$target of ${result.mixer} did not confirm ${result.missing.size} of ${plan.all.size} settings: $names. Check the EQ on the mixer." to false
        }
    }
}
