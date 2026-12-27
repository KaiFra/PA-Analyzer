package de.flkaiser.audioanalyzer.tools

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.ui.InfoButton
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import java.io.File
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Small key-value store for the tools' settings (one preferences file shared by all tools). */
class ToolPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("tools", Context.MODE_PRIVATE)

    fun double(key: String, default: Double): Double = prefs.getString(key, null)?.toDoubleOrNull() ?: default
    fun int(key: String, default: Int): Int = prefs.getInt(key, default)
    fun bool(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)
    fun string(key: String, default: String): String = prefs.getString(key, null) ?: default
    fun has(key: String): Boolean = prefs.contains(key)

    fun edit(block: Editor.() -> Unit) {
        val e = prefs.edit()
        Editor(e).block()
        e.apply()
    }

    class Editor(private val e: android.content.SharedPreferences.Editor) {
        fun put(key: String, value: Double) = e.putString(key, value.toString())
        fun put(key: String, value: Int) = e.putInt(key, value)
        fun put(key: String, value: Boolean) = e.putBoolean(key, value)
        fun put(key: String, value: String) = e.putString(key, value)
        fun remove(key: String) = e.remove(key)
    }
}

/** Shares a file from the app's cache through the share sheet. */
fun shareFile(context: Context, name: String, mime: String, bytes: ByteArray, title: String) {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, name).apply { writeBytes(bytes) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, title))
}

/** Shares a file that is already in the app's cache (e.g. a copy of the database) through the share sheet. */
fun shareExistingFile(context: Context, file: File, mime: String, title: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, title))
}

/**
 * Keeps the display on while [on]. When it turns off, Android stops the page and with it the microphone
 * of a listening tool, and some phones throttle the audio of a measurement. Several callers may ask for
 * it at once (a series that runs on behind another page); the display stays on until the last one is done.
 */
@Composable
fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        if (on) view.requestScreenOn(1)
        onDispose { if (on) view.requestScreenOn(-1) }
    }
}

private val screenOnRequests = WeakHashMap<View, Int>()

private fun View.requestScreenOn(change: Int) {
    val requests = (screenOnRequests[this] ?: 0) + change
    screenOnRequests[this] = requests
    keepScreenOn = requests > 0
}

/** False while the settings of a tool can be read but not changed, because a measurement is using them. */
val LocalSettingsEnabled = compositionLocalOf { true }

/** Digits of equal width, so readouts that change often don't jitter. */
val TabularNumbers = TextStyle(fontFeatureSettings = "tnum")

/** A labelled value in a rounded card, e.g. "LAeq 30 min  97.3 dB(A)". Same card colour as every other card. */
@Composable
fun ReadoutCard(label: String, value: String, modifier: Modifier = Modifier, unit: String = "", accent: Color? = null, big: Boolean = false) {
    Card(modifier = modifier, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Row(verticalAlignment = Alignment.Bottom) {
                val style = (if (big) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineSmall).merge(TabularNumbers)
                // Shrinks a value that doesn't fit the card (narrow phones, large font) instead of cutting it off.
                BasicText(
                    value,
                    style = style.copy(fontWeight = FontWeight.Medium, color = accent ?: MaterialTheme.colorScheme.onSurface),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = style.fontSize, stepSize = 1.sp),
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (unit.isNotEmpty()) {
                    Text(
                        " $unit",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = if (big) 10.dp else 4.dp),
                    )
                }
            }
        }
    }
}

/** A heading inside a settings page. */
@Composable
fun SettingsHeading(text: String, help: WikiTopic? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = if (help == null) 12.dp else 4.dp, bottom = if (help == null) 4.dp else 0.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (help != null) InfoButton(help)
    }
}

/** Slider with its label and the value shown on the right. */
@Composable
fun LabeledSlider(
    label: String,
    value: Double,
    range: ClosedFloatingPointRange<Double>,
    format: (Double) -> String,
    onChange: (Double) -> Unit,
    step: Double = 0.0,
    description: String? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(format(value), style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers), fontWeight = FontWeight.Medium)
        }
        val steps = if (step > 0) ((range.endInclusive - range.start) / step).roundToInt() - 1 else 0
        Slider(
            value = value.toFloat(),
            onValueChange = { v -> onChange(if (step > 0) (range.start + ((v - range.start) / step).roundToInt() * step) else v.toDouble()) },
            valueRange = range.start.toFloat()..range.endInclusive.toFloat(),
            steps = steps.coerceAtLeast(0),
            enabled = LocalSettingsEnabled.current,
        )
        if (description != null) {
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Chips to pick one of a few options; they wrap when the row is full. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(label: String?, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (label != null) Text(label, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (o in options) FilterChip(selected = o == selected, enabled = LocalSettingsEnabled.current, onClick = { onSelect(o) }, label = { Text(text(o)) })
        }
    }
}

/** Where a playing tool sends its signal (global settings), with a warning when it is the phone's own speaker. */
@Composable
fun OutputLine(audio: AudioSetup) {
    Text(
        "Plays on ${audio.output?.label ?: "the phone's default output"}, ${AudioSetup.formatRate(audio.sampleRate)}. Change it in Settings.",
        style = MaterialTheme.typography.bodySmall,
        color = if (audio.externalOutput) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
    )
}

/** Formats a level, "-" when there is none. */
fun formatDb(v: Double, decimals: Int = 1): String = if (v.isFinite()) "%.${decimals}f".format(v) else "-"

/** Formats a frequency for labels: 63 Hz, 1.25 kHz. */
fun formatHz(hz: Double): String = when {
    !hz.isFinite() -> "-"
    hz >= 10_000 -> "%.1f kHz".format(hz / 1000)
    hz >= 1_000 -> "%.2f kHz".format(hz / 1000)
    hz >= 100 -> "%.0f Hz".format(hz)
    else -> "%.1f Hz".format(hz)
}
