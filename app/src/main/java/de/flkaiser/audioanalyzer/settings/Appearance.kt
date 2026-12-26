package de.flkaiser.audioanalyzer.settings

import de.flkaiser.audioanalyzer.dsp.DistortionUnit

/** Light or dark theme, or whatever the system uses. */
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    ;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

/**
 * How the app looks. [dynamicColor] takes the colours of buttons and backgrounds from the
 * wallpaper (Android 12+) instead of the app's own blue; chart and state colours never change
 * with it. Off by default, so the app looks the same on every phone. [distortion] is the unit of
 * every distortion value in every tool: dB re fundamental (default) or percent.
 */
data class Appearance(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val distortion: DistortionUnit = DistortionUnit.DB,
)

/** Converts [Appearance] to and from string key/value pairs for persistence. */
object AppearanceCodec {
    private const val THEME = "appearance.theme"

    // A new key: the old "appearance.dynamicColor" was saved as on by default in earlier versions, so
    // it says nothing about whether someone chose the wallpaper colours. It is ignored.
    private const val WALLPAPER_COLORS = "appearance.wallpaperColors"

    private const val DISTORTION = "appearance.distortionUnit"

    fun encode(appearance: Appearance): Map<String, String> = mapOf(
        THEME to appearance.theme.name,
        WALLPAPER_COLORS to appearance.dynamicColor.toString(),
        DISTORTION to appearance.distortion.name,
    )

    /** Missing or unreadable values fall back to the defaults. */
    fun decode(values: Map<String, String>): Appearance = Appearance(
        theme = ThemeMode.entries.firstOrNull { it.name == values[THEME] } ?: ThemeMode.SYSTEM,
        dynamicColor = values[WALLPAPER_COLORS]?.toBooleanStrictOrNull() ?: false,
        distortion = DistortionUnit.entries.firstOrNull { it.name == values[DISTORTION] } ?: DistortionUnit.DB,
    )
}
