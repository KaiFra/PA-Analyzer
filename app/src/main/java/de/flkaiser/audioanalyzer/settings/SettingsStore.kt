package de.flkaiser.audioanalyzer.settings

import android.content.Context
import androidx.core.content.edit
import de.flkaiser.audioanalyzer.dsp.EqSettings
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.live.LiveSource
import de.flkaiser.audioanalyzer.ui.BpmMethod
import de.flkaiser.audioanalyzer.ui.LiveMode

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val values = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        return SettingsCodec.decode(values)
    }

    fun save(settings: AppSettings) {
        prefs.edit {
            for ((k, v) in SettingsCodec.encode(settings)) putString(k, v)
        }
    }

    fun loadEq(): EqSettings = EqSettingsCodec.decode(stringValues())

    fun saveEq(settings: EqSettings) = prefs.edit {
        for ((k, v) in EqSettingsCodec.encode(settings)) putString(k, v)
    }

    fun loadLiveSettings(): LiveSettings = LiveSettingsCodec.decodeSettings(stringValues())

    fun loadLiveSource(): LiveSource = LiveSettingsCodec.decodeSource(stringValues())

    fun saveLive(settings: LiveSettings, source: LiveSource) = prefs.edit {
        for ((k, v) in LiveSettingsCodec.encode(settings, source)) putString(k, v)
    }

    fun loadAudio(): AudioSettings = AudioSettingsCodec.decode(stringValues())

    fun saveAudio(audio: AudioSettings) = prefs.edit {
        for ((k, v) in AudioSettingsCodec.encode(audio)) putString(k, v)
    }

    fun loadTempoSettings(): TempoSettings = TempoSettingsCodec.decodeSettings(stringValues())

    fun loadLiveMode(): LiveMode = TempoSettingsCodec.decodeMode(stringValues())

    fun loadBpmMethod(): BpmMethod = TempoSettingsCodec.decodeMethod(stringValues())

    fun saveTempo(settings: TempoSettings, mode: LiveMode, method: BpmMethod) = prefs.edit {
        for ((k, v) in TempoSettingsCodec.encode(settings, mode, method)) putString(k, v)
    }

    fun loadAppearance(): Appearance = AppearanceCodec.decode(stringValues())

    fun saveAppearance(appearance: Appearance) = prefs.edit {
        for ((k, v) in AppearanceCodec.encode(appearance)) putString(k, v)
    }

    private fun stringValues(): Map<String, String> = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    /** Ids of the curves shown in the results chart, or null if never changed. */
    fun loadCurves(): Set<String>? = prefs.getStringSet(KEY_CURVES, null)?.toSet()

    fun saveCurves(ids: Set<String>) = prefs.edit { putStringSet(KEY_CURVES, ids) }

    private companion object {
        const val KEY_CURVES = "visibleCurves"
    }
}
