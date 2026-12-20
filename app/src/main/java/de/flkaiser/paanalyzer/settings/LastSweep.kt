package de.flkaiser.paanalyzer.settings

import android.content.Context
import androidx.core.content.edit
import de.flkaiser.paanalyzer.dsp.MaxLevelSettings
import de.flkaiser.paanalyzer.dsp.SweepSettings
import de.flkaiser.paanalyzer.tools.align.AlignSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * The sweep that a tool played last. Sweep settings belong to each tool, but a tool that plays a
 * sweep offers "Copy settings from last run" to take over the signal of another tool's last run.
 */
data class LastSweep(
    /** Title of the tool that played it, e.g. "Frequency response". */
    val tool: String,
    val startHz: Double,
    val endHz: Double,
    val durationSec: Double,
    val levelDbfs: Double,
) {
    /** "20 Hz to 20 kHz, 5 s, -12 dBFS" */
    val summary: String get() = "${hz(startHz)} to ${hz(endHz)}, ${num(durationSec)} s, ${num(levelDbfs)} dBFS"

    /** True when [form] already has this signal (as numbers: "20000" equals "20000.0"). */
    fun matches(form: SettingsForm): Boolean {
        fun same(text: String, v: Double) = text.trim().replace(',', '.').toDoubleOrNull() == v
        return same(form.startHz, startHz) && same(form.endHz, endHz) && same(form.durationSec, durationSec) && same(form.levelDbfs, levelDbfs)
    }

    /** The frequency response tool's sweep with this signal; the rest of the form stays. */
    fun applyTo(form: SettingsForm): SettingsForm = form.copy(
        startHz = SettingsForm.format(startHz),
        endHz = SettingsForm.format(endHz),
        durationSec = SettingsForm.format(durationSec),
        levelDbfs = SettingsForm.format(levelDbfs),
    )

    /** Sub/top alignment always sweeps the full range; it takes over length and level. */
    fun applyTo(settings: AlignSettings): AlignSettings = settings.copy(
        sweepSec = durationSec.coerceIn(AlignSettings.SWEEP_SEC_RANGE),
        levelDbfs = levelDbfs.coerceIn(AlignSettings.LEVEL_RANGE),
    )

    /** The max level test sets the levels itself; it takes over the frequency range and length. */
    fun applyTo(settings: MaxLevelSettings): MaxLevelSettings {
        val copied = settings.copy(
            startHz = startHz.coerceIn(MaxLevelSettings.START_HZ_RANGE),
            endHz = endHz.coerceIn(MaxLevelSettings.END_HZ_RANGE),
            sweepSec = durationSec.coerceIn(MaxLevelSettings.SWEEP_SEC_RANGE),
        )
        return if (copied.validate().isEmpty()) copied else settings
    }

    companion object {
        fun of(tool: String, sweep: SweepSettings) = LastSweep(tool, sweep.startHz, sweep.endHz, sweep.durationSec, sweep.levelDbfs)

        private fun num(v: Double): String = String.format(Locale.US, "%.1f", v).removeSuffix(".0")
        private fun hz(v: Double): String = if (v >= 1000) "${num(v / 1000)} kHz" else "${num(v)} Hz"
    }
}

/** Stores the [LastSweep] as key/value pairs ("lastSweep." keys). */
object LastSweepCodec {
    fun encode(s: LastSweep): Map<String, String> = mapOf(
        "lastSweep.tool" to s.tool,
        "lastSweep.startHz" to s.startHz.toString(),
        "lastSweep.endHz" to s.endHz.toString(),
        "lastSweep.durationSec" to s.durationSec.toString(),
        "lastSweep.levelDbfs" to s.levelDbfs.toString(),
    )

    /** Null when nothing was stored yet or a value is unreadable. */
    fun decode(values: Map<String, String>): LastSweep? {
        val tool = values["lastSweep.tool"]?.takeIf { it.isNotBlank() } ?: return null
        fun d(key: String) = values["lastSweep.$key"]?.toDoubleOrNull()?.takeIf { it.isFinite() }
        return LastSweep(tool, d("startHz") ?: return null, d("endHz") ?: return null, d("durationSec") ?: return null, d("levelDbfs") ?: return null)
    }
}

/** The last sweep of any tool, shared by all of them and kept across restarts. */
class LastSweepStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("lastSweep", Context.MODE_PRIVATE)
    private val _last = MutableStateFlow(LastSweepCodec.decode(prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()))
    val last: StateFlow<LastSweep?> = _last.asStateFlow()

    fun record(sweep: LastSweep) {
        _last.value = sweep
        prefs.edit { for ((k, v) in LastSweepCodec.encode(sweep)) putString(k, v) }
    }

    companion object {
        @Volatile private var instance: LastSweepStore? = null

        fun get(context: Context): LastSweepStore =
            instance ?: synchronized(this) { instance ?: LastSweepStore(context.applicationContext).also { instance = it } }
    }
}
